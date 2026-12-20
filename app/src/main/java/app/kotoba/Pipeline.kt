package app.kotoba

import android.content.Context
import androidx.room.withTransaction
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.File
import java.io.IOException
import kotlin.math.*

class Pipeline(private val app:App,val id:String,auth:Credentials,client:okhttp3.OkHttpClient=Network.http,
               languages:SpeechLanguages=SpeechLanguages()) {
    val dao=app.dao
    val cloud=Cloud(auth,client,languages) { usd,bytes -> dao.usage(id,usd,bytes) }
    val wav=app.sound(id)
    private val translations=Semaphore(3)
    private val started=android.os.SystemClock.elapsedRealtime()
    @Volatile var voiceAt=0L
    fun elapsed() = (android.os.SystemClock.elapsedRealtime()-started)
    fun latency():Long = if(voiceAt>0) max(0,elapsed()-voiceAt) else elapsed()

    suspend fun insert(section:Slice,zh:String="",final:Boolean=false):Long =
        save(Caption(id,section.start,section.end,section.text,zh,final))

    private suspend fun save(row:Caption):Long = app.db.withTransaction {
        val rows=dao.range(id,row.polished,row.start,row.end)
        if(rows.any { sameSpeech(it.slice(),row.slice()) }) return@withTransaction -1L
        dao.put(row)
    }

    private val translating=java.util.concurrent.ConcurrentHashMap.newKeySet<Long>()
    suspend fun fill(c:Caption) {
        if(!translating.add(c.uid)) return
        try {
            translations.withPermit {
                val text=cloud.translate(c.ja,if(c.polished || c.changed>0) PRECISE else QUICK)
                if(dao.translate(c.uid,text)>0 && !c.polished) dao.firstZh(id,latency())
            }
        } finally { translating.remove(c.uid) }
    }
    suspend fun missing(final:Boolean) = coroutineScope {
        val batch=dao.missing(id,final)
        batch.map { async { fill(it) } }.awaitAll()
        batch.size
    }

    // A review can outlive several stream packets, including sentence_end.
    // Hold this lock only across local state changes, never across a cloud call.
    private val speech=Mutex()
    private val drafts=LiveTranslation(id,app.current,cloud::preview) {
        val first=latency()
        app.io.launch { dao.firstZh(id,first) }
    }
    private var reviewingTurn=0L
    private var handoff:Long?=null

    internal suspend fun updateDraft(scope:CoroutineScope,number:Long?,part:Slice)=speech.withLock {
        drafts.update(scope,number,part)
    }
    internal suspend fun resetDraft()=speech.withLock { drafts.reset() }

    internal suspend fun finishDraft(number:Long?,part:Slice):Caption?=speech.withLock {
        val token=if(drafts.sameSentence(number,part)) app.current.value.turn else 0L
        val carried=drafts.finish(number,part)
        val frozen=app.current.value
        val final=frozen.partial ?: part
        val caption=frozen.caption(final,0).copy(zh=carried)
        val uid=save(caption)
        if(token!=0L && token==reviewingTurn && uid>0 && frozen.id==id) handoff=uid
        drafts.committed(uid,final)
        if(uid>0) caption.copy(uid=uid) else null
    }

    private fun active()=app.current.value.let { it.id==id && !it.stopping }
    private fun now()=app.current.value.time

    private data class Snapshot(val rows:List<Caption>,val prefix:String="")
    private data class Replacement(val rows:List<Caption>,val text:String,val from:Long=rows.first().start)

    suspend fun review(w:Window,compress:Boolean) {
        val timer=elapsed()
        val snapshot=speech.withLock {
            val live=app.current.value
            if(live.id!=id || live.stopping) return
            val saved=dao.range(id,false,w.from,w.until)
            val draft=live.partial?.takeIf { live.turn>0 && it.start<w.until && it.end in (w.from+1)..w.until }
            reviewingTurn=if(draft!=null) live.turn else 0L
            handoff=null
            if(draft==null) Snapshot(saved) else {
                val tail=drafts.reviewTail(draft)
                Snapshot(saved+live.caption(tail),draft.text.dropLast(tail.text.length))
            }
        }
        val rows=snapshot.rows
        if(rows.none { w.permits(it.slice(),now()) }) return
        val data=excerpt(wav,w.from,w.until)
        val small=if(compress) compressed(data) else null
        val old=rows.map { it.slice() }
        // Local segmentation reuses word timestamps, with the live timeline
        // as a fallback. Only audio goes to ASR, never the suspected errors.
        val raw=cloud.recognize(small ?: data,w.until-w.from,compressed=small!=null,
            polishDraft=old.map { it.shifted(-w.from) })
        if(!active()) return
        val draft=rows.indexOfFirst { it.uid<0 }
        val plan=planReview(old,raw.map { it.shifted(w.from) },w,now(),draft)
        var n=0
        val pending=mutableListOf<Replacement>()
        for(edit in plan.edits) {
            val originals=rows.subList(edit.first,edit.last+1)
            if(edit.last!=draft) {
                pending+=Replacement(originals,edit.text)
                continue
            }
            val source=originals.single()
            val before=snapshot.prefix+source.ja
            val after=snapshot.prefix+edit.text
            speech.withLock {
                if(!active() || !w.permits(source.slice(),now())) return@withLock
                val uid=handoff
                if(uid==null) {
                    if(drafts.revise(app.io,reviewingTurn,before,after)) n++
                } else {
                    // sentence_end arrived while the excerpt was being processed.
                    val saved=dao.range(id,false,source.start,source.end).singleOrNull { it.uid==uid }
                        ?: return@withLock
                    val fixed=replayRevision(before,after,saved.ja) ?: return@withLock
                    if(saved.ja!=fixed) pending+=Replacement(listOf(saved),fixed,source.start)
                }
            }
        }
        val checked=plan.confirmed.filter { w.permits(old[it],now()) }.map { rows[it].uid }
        if(checked.isNotEmpty() && active()) dao.checked(id,checked)
        // Give independent edits a chance even when one translation fails.
        val results=coroutineScope {
            pending.map { replacement ->
                async {
                    try {
                        Result.success(translations.withPermit { replaceReviewed(replacement,w) })
                    } catch(e:CancellationException) { throw e }
                    catch(e:Exception) { Result.failure(e) }
                }
            }.awaitAll()
        }
        if(active()) dao.review(id,elapsed()-timer,n+results.count { it.getOrNull()==true })
        results.firstNotNullOfOrNull { it.exceptionOrNull() }?.let { throw it }
    }

    private suspend fun replaceReviewed(replacement:Replacement,w:Window):Boolean {
        val (group,text,from)=replacement
        val start=group.first().start
        val end=group.last().end
        // A committed draft may extend past w.until. replayRevision preserved
        // that new tail. Only the reviewed prefix was allowed to change.
        fun eligible()=active() && from>=maxOf(w.from,now()-EDIT_MS)
        if(!eligible()) return false
        val zh=cloud.translate(text,PRECISE)
        return app.db.withTransaction {
            val current=dao.range(id,false,start,end)
            if(!eligible() || current.map { it.uid }!=group.map { it.uid }) return@withTransaction false
            dao.erase(current)
            dao.put(Caption(id,start,end,text,zh,checked=start==from && end<=w.until,
                oldJa=current.joinToString(""){it.ja},oldZh=current.joinToString(""){it.zh},
                changed=System.currentTimeMillis()))
            true
        }
    }
    private fun compressed(data:ByteArray):ByteArray? {
        val src=File.createTempFile("sample",".wav",app.cacheDir)
        val dest=File.createTempFile("audio",".m4a",app.cacheDir)
        return try {
            src.writeBytes(data)
            encodeM4a(src,dest,48000)
            dest.readBytes().takeIf { it.size>100 }
        } catch(_:Exception) { null } finally { src.delete();dest.delete() }
    }

    suspend fun recover():Boolean {
        val g=dao.gap(id) ?: return false
        val end=partEnd(wav,g.start,g.end)
        val parts=cloud.recognize(excerpt(wav,g.start,end),end-g.start)
        app.db.withTransaction {
            for(part in parts) insert(part.shifted(g.start))
            dao.removeGap(g)
            if(end<g.end) dao.addGap(Gap(id,end-OVERLAP,g.end))
        }
        return true
    }

    // After stop, the full recording is already being processed. Reuse its timed
    // sentences for uncovered intervals, without overwriting the live captions.
    suspend fun restoreCoveredGaps() = app.db.withTransaction {
        val note=dao.get(id) ?: return@withTransaction
        if (note.progress < note.duration || note.duration <= 0) return@withTransaction
        if (dao.gap(id)==null) return@withTransaction
        val polished=dao.range(id,true,0,note.duration)
        if (polished.isEmpty() || polished.any { it.zh.isBlank() }) return@withTransaction
        while (true) {
            val gap=dao.gap(id) ?: break
            for (c in polished) {
                val covered=min(c.end,gap.end)-max(c.start,gap.start)
                if (covered>0 && covered*2>=c.end-c.start) insert(c.slice(),c.zh)
            }
            dao.removeGap(gap)
        }
    }

    suspend fun polish(note:Note) {
        if(note.progress>=note.duration) return
        val start=max(0,note.progress-OVERLAP)
        val end=partEnd(wav,start,note.duration)
        val context=dao.previous(id).asReversed().joinToString(""){it.ja}
        val draft=dao.range(id,false,start,end).map { it.slice().shifted(-start) }
        val chunks=cloud.recognize(excerpt(wav,start,end),end-start,context,polishDraft=draft)
            .map { it.shifted(start) }
        app.db.withTransaction {
            // A late cloud response must never recreate subtitles for a deleted recording.
            if(dao.get(id)==null) return@withTransaction
            // Save recognition first. A failed translation resumes without re-uploading audio.
            val tail=dao.range(id,true,start,end)
            for(part in chunks) {
                val hit=tail.lastOrNull { sameSpeech(it.slice(),part) }
                if(hit!=null) {
                    val joined=joinAtSeam(hit.slice(),part)
                    if(joined!=null) {
                        dao.erase(listOf(hit))
                        insert(joined,final=true)
                    }
                } else insert(part,final=true)
            }
            dao.progress(id,end)
        }
    }
}

fun joinAtSeam(a:Slice,b:Slice):Slice? {
    if(b.end<=a.end || a.overlaps(b)<=0) return null
    val left=a.text.trimEnd('。','、',' ','！','？')
    val right=b.text
    val shared=(min(left.length,right.length) downTo 1).firstOrNull { left.endsWith(right.take(it)) } ?: 0
    val text=when {
        shared>0 -> left+right.drop(shared)
        b.start<=a.start+350 -> right
        else -> return null
    }
    return Slice(min(a.start,b.start),b.end,text)
}

class PolishWorker(ctx:Context,params:WorkerParameters):CoroutineWorker(ctx,params) {
    private val app=ctx as App
    override suspend fun doWork():Result = withContext(Dispatchers.IO) {
        val id=inputData.getString("id") ?: return@withContext Result.failure()
        val dao=app.dao
        val note=dao.get(id) ?: return@withContext Result.success()
        if(note.stage=="done" || note.stage=="recording" || note.duration==0L) return@withContext Result.success()
        val auth=app.vault.load()
        if(auth==null || auth.owner!=note.owner) {
            dao.stage(id,"failed","请用原密钥配置继续精校")
            return@withContext Result.failure()
        }
        val pipe=Pipeline(app,id,auth,languages=note.languages)
        var action="精校"
        try {
            dao.stage(id,"polishing")
            val start=pipe.elapsed()
            while(true) {
                ensureActive()
                if(pipe.elapsed()-start>350000) {
                    dao.stage(id,"waiting","已保存进度，稍后继续")
                    return@withContext Result.retry()
                }
                action="精校翻译"
                if(pipe.missing(true)>0) continue
                val latest=dao.get(id) ?: return@withContext Result.success()
                if(latest.progress>=latest.duration) break
                action="精校转写"
                pipe.polish(latest)
            }
            val complete=dao.range(id,true,0,note.duration)
            val live=dao.range(id,false,0,note.duration)
            if(complete.isEmpty() || live.any { l -> complete.none { it.start<l.end+400 && it.end>l.start-400 } }) {
                dao.progress(id,0)
                dao.stage(id,"failed","精校内容有缺失，保留实时版")
                return@withContext Result.failure()
            }
            action="补齐实时字幕"
            pipe.restoreCoveredGaps()
            // Keep a failure of the draft translator from blocking a valid final version.
            try {
                while(pipe.missing(false)>0) ensureActive()
            } catch(e:CancellationException) { throw e }
            catch(e:Exception) {
                dao.warn(id,"实时版有译文待补 · "+readable(e))
            }
            dao.stage(id,"done")
            Result.success()
        } catch(e:CancellationException) { throw e }
        catch(e:Exception) {
            val retry=runAttemptCount<5 && (if(e is ApiFault) e.transient else e is IOException)
            dao.stage(id,if(retry) "waiting" else "failed",action+" · "+readable(e))
            if(retry) Result.retry() else Result.failure()
        }
    }
}
