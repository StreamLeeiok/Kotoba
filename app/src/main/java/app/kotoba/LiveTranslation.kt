package app.kotoba

import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import java.util.concurrent.atomic.AtomicBoolean

// The transcript changes more often than an MT request can finish. Keep one
// request running and coalesce subsequent revisions into the next request.
internal class LiveTranslation(
    private val id:String,
    private val live:MutableStateFlow<Live>,
    private val translate:suspend (String,(String)->Unit)->String,
    private val firstTranslation:()->Unit
) {
    private var turn=0L
    private var sentenceId:Long?=null
    private var worker:Job?=null
    private var signal:Channel<Unit>?=null
    private val measured=AtomicBoolean(false)
    private val history=ArrayDeque<Slice>()

    fun sameSentence(number:Long?,part:Slice):Boolean {
        val prev=live.value.partial ?: return false
        if(sentenceId!=null && number!=null) return sentenceId==number
        return prev.start==part.start || prev.overlaps(part)>0
    }

    private fun Live.advance(part:Slice):Live {
        val edit=revision ?: return copy(partial=part)
        val fixed=replayRevision(edit.raw,partial!!.text,part.text)
            ?: return copy(partial=part,revision=null)
        // Extend the highlighter's baseline too, so newly spoken words don't flash.
        val baseline=replayRevision(partial.text,edit.oldJa,fixed) ?: part.text
        return copy(partial=part.copy(text=fixed),revision=edit.copy(raw=part.text,oldJa=baseline))
    }

    fun update(scope:CoroutineScope,number:Long?,part:Slice) {
        val same=sameSentence(number,part)
        val previous=live.value
        if(!same) {
            cancelWorker()
            turn++
            sentenceId=number
        } else if(number!=null) sentenceId=number
        val next=live.updateAndGet { s ->
            if(s.id!=id) s else if(same) s.advance(part)
            else s.copy(partial=part,zh="",translatedSource=null,turn=turn,revision=null)
        }
        val visible=next.partial ?: return
        if(history.isEmpty() || visible.end-history.last().end>=1000) {
            history.addLast(visible)
            while(history.size>24) history.removeFirst()
        }
        if(same && previous.partial?.text==visible.text && previous.revision?.changed==next.revision?.changed) return
        if(visible.text.length<3 && next.revision==null) return
        enqueue(scope)
    }

    // For very long utterances use an observed streaming boundary, never
    // an estimated character rate, to protect the older part of the sentence.
    fun reviewTail(part:Slice):Slice {
        if(part.end-part.start<=20_000) return part
        val anchor=history.firstOrNull {
            part.end-it.end in 8_000L..20_000L && it.text.length<part.text.length &&
                part.text.startsWith(it.text)
        } ?: return part
        return part.copy(start=anchor.end,text=part.text.drop(anchor.text.length))
    }

    // Stream mutations and the draft-to-Room handoff are serialized by Pipeline.
    fun revise(scope:CoroutineScope,token:Long,before:String,after:String):Boolean {
        val current=live.value
        val part=current.partial ?: return false
        if(token==0L || current.id!=id || current.turn!=token || current.stopping) return false
        val fixed=replayRevision(before,after,part.text) ?: return false
        if(fixed==part.text) return false
        val stamp=System.currentTimeMillis()
        live.update { s ->
            if(s.id!=id || s.turn!=token || s.stopping) s else
                s.copy(partial=part.copy(text=fixed),translatedSource=null,
                    revision=DraftRevision(s.revision?.raw ?: part.text,part.text,s.zh,stamp))
        }
        if(live.value.revision?.changed!=stamp) return false
        enqueue(scope)
        return true
    }

    private fun enqueue(scope:CoroutineScope) {
        if(worker==null) {
            val queue=Channel<Unit>(Channel.CONFLATED)
            signal=queue
            val token=turn
            worker=scope.launch { runPreview(queue,token) }
        }
        signal?.trySend(Unit)
    }

    private suspend fun runPreview(queue:Channel<Unit>,token:Long) {
        var lastRequest:Pair<String,Long?>?=null
        var first=true
        for(ignored in queue) {
            if(first) { delay(100);first=false }
            val current=live.value
            if(current.id!=id || current.turn!=token) return
            val source=current.partial?.text ?: return
            val request=source to current.revision?.changed
            if((source.length<3 && current.revision==null) || request==lastRequest || source==current.translatedSource) continue
            lastRequest=request
            try {
                val started=System.nanoTime()
                val result=withTimeoutOrNull(5000) {
                    val job=coroutineContext.job
                    translate(source) { text ->
                        if(job.isActive) publish(token,source,text,false,current.revision?.changed)
                    }
                }
                if(result!=null) publish(token,source,result,true,current.revision?.changed)
                // Never create a new preview for every single ASR packet.
                delay((450-(System.nanoTime()-started)/1_000_000L).coerceAtLeast(0))
            } catch(e:CancellationException) { throw e }
            catch(_:Exception) {
                // Keep the last visible text. Finalization and backfill can still translate.
                delay(600)
            }
        }
    }

    private fun publish(token:Long,source:String,text:String,complete:Boolean,revision:Long?) {
        if(text.isBlank()) return
        val shown=live.updateAndGet { s ->
            if(s.id!=id || s.turn!=token || s.revision?.changed!=revision || s.partial?.text?.startsWith(source)!=true) s
            // A revised translation may begin differently. Don't replace a
            // readable sentence with a few tokens while its replacement builds.
            else if(!complete && !text.startsWith(s.zh)) s
            else s.copy(zh=text,translatedSource=if(complete) source else null)
        }
        if(shown.id==id && shown.turn==token && shown.zh==text && measured.compareAndSet(false,true)) {
            firstTranslation()
        }
    }

    // Freeze the visible draft while Room commits. Only a complete translation
    // of the exact final source can skip the final translation request.
    fun finish(number:Long?,part:Slice):String {
        val same=sameSentence(number,part)
        cancelWorker()
        val frozen=live.updateAndGet { s ->
            if(s.id!=id) s
            else if(same) s.advance(part).copy(turn=0)
            else s.copy(turn=0,partial=part,zh="",translatedSource=null,revision=null)
        }
        return frozen.zh.takeIf { frozen.id==id && frozen.revision==null && frozen.translatedSource==part.text }.orEmpty()
    }

    fun committed(row:Long,part:Slice) {
        live.update { s ->
            if(s.id!=id) return@update s
            val recent=if(row<=0) s.recent else
                (s.recent+s.caption(part,row)).takeLast(24)
            s.copy(partial=null,zh="",translatedSource=null,turn=0,recent=recent,revision=null)
        }
    }

    private fun cancelWorker() {
        history.clear()
        worker?.cancel()
        signal?.close()
        worker=null
        signal=null
        sentenceId=null
    }

    fun reset() {
        cancelWorker()
        live.update { if(it.id==id) it.copy(partial=null,zh="",translatedSource=null,turn=0,revision=null) else it }
    }
}

internal fun Live.caption(part:Slice,uid:Long=-1L)=Caption(id,part.start,part.end,part.text,zh,
    oldJa=revision?.oldJa.orEmpty(),oldZh=revision?.oldZh.orEmpty(),changed=revision?.changed ?: 0,uid=uid)

// Provisional translations are display-only. A confirmed or corrected Room row
// always wins, and a deleted row cannot reappear after a later insert.
internal fun liveRows(saved:List<Caption>,live:Live):List<Caption> {
    val partial=live.partial
    val handoff=live.recent.associateBy { it.uid }
    val result=ArrayList<Caption>(saved.size+2)
    var largest=0L
    var alreadySaved=false
    for(row in saved) {
        largest=maxOf(largest,row.uid)
        val same=partial!=null && row.start==partial.start && row.ja==partial.text
        if(same) alreadySaved=true
        val preview=if(same) live.zh else handoff[row.uid]?.zh.orEmpty()
        result+=if(row.zh.isBlank() && preview.isNotBlank()) row.copy(zh=preview) else row
    }
    live.recent.filterTo(result) { it.uid>largest }
    if(partial!=null && !alreadySaved) {
        result+=live.caption(partial)
    }
    return result
}
