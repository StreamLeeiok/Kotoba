package app.kotoba

import android.annotation.SuppressLint
import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.*
import android.os.*
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.update
import java.io.IOException
import java.io.RandomAccessFile
import java.util.*

const val STOP="app.kotoba.STOP"
const val START="app.kotoba.START"

class RecordingService:Service() {
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
    private val app get()=application as App
    private var job:Job?=null
    @Volatile private var stop=false
    override fun onBind(intent:Intent?)=null

    private fun notification(s:UiText,languages:SpeechLanguages):Notification {
        val m=getSystemService(NotificationManager::class.java)
        m.createNotificationChannel(NotificationChannel("capture",s(R.string.channel),NotificationManager.IMPORTANCE_LOW))
        val open=PendingIntent.getActivity(this,1,Intent(this,MainActivity::class.java),PendingIntent.FLAG_IMMUTABLE)
        val finish=PendingIntent.getService(this,2,Intent(this,RecordingService::class.java).setAction(STOP),PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this,"capture").setSmallIcon(R.drawable.ic_mic)
            .setContentTitle(s(R.string.notification_title)).setContentText(s(R.string.notification_content,s.direction(languages)))
            .setOngoing(true).setUsesChronometer(true).setContentIntent(open)
            .addAction(0,s(R.string.stop_recording),finish).build()
    }
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int {
        if(intent?.action==STOP) {
            stop=true
            if(job==null) stopSelf()
            return START_NOT_STICKY
        }
        if(job?.isActive==true) return START_NOT_STICKY
        val auth=app.credentials.value
        if(auth==null || intent?.action!=START) { stopSelf();return START_NOT_STICKY }
        val s=UiText(app)
        val languages=SpeechLanguages.load(app)
        try {
            ServiceCompat.startForeground(this,231,notification(s,languages),if(Build.VERSION.SDK_INT>=30) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0)
        } catch(_:Exception) {
            app.error.value="请在前台授予麦克风权限后重试";stopSelf();return START_NOT_STICKY
        }
        val id=UUID.randomUUID().toString()
        app.current.value=Live(id,languages=languages)
        val stamp=Date()
        val title=s(R.string.recording_title,s.date(stamp.time))
        job=scope.launch {
            val wake=getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"kotoba:mic")
            try {
                wake.acquire(90*60*1000L)
                app.dao.add(Note(id,title,stamp.time,auth.owner,languages=languages))
                session(Pipeline(app,id,auth,languages=languages))
            } catch(e:Exception) {
                val msg=if(e is IOException) "录音文件写入失败，请检查剩余空间" else "录音中断，请检查麦克风权限与设备"
                app.error.value=msg
                withContext(NonCancellable) { app.dao.warn(id,msg) }
            } finally {
                withContext(NonCancellable) {
                    runCatching {
                        val length=repair(app.sound(id))
                        if(length>0) {
                            // Commit the recording and pending question together, even
                            // when the stop came from the notification on a locked pad.
                            if(app.dao.finishRecording(id,length)>0) app.enqueue(id)
                        } else app.dao.deleteNote(id)
                    }.onFailure { app.error.value="保存中断，下次启动将尝试恢复" }
                    if(wake.isHeld) wake.release()
                    app.current.value=Live()
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
        }
        return START_NOT_STICKY
    }

    @SuppressLint("MissingPermission")
    private fun mic():AudioRecord {
        val size=AudioRecord.getMinBufferSize(RATE,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT)
        val m=AudioRecord(MediaRecorder.AudioSource.MIC,RATE,AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,maxOf(size*3,32000))
        try {
            check(m.state==AudioRecord.STATE_INITIALIZED)
            m.startRecording()
            check(m.recordingState==AudioRecord.RECORDSTATE_RECORDING)
            return m
        } catch(e:Exception) { m.release();throw e }
    }

    private suspend fun session(p:Pipeline) = supervisorScope {
        val id=p.id
        require(p.wav.parentFile!!.usableSpace>24_000_000L)
        RandomAccessFile(p.wav,"rw").use { file ->
            file.write(wavHeader(0))
            var recorder=mic()
            val stream=Streaming(app,p)
            val liveJob=launch { stream.stream() }
            val compress=app.getSharedPreferences("options",MODE_PRIVATE).getBoolean("compress",false)
            val reviewJob=launch {
                var next=EVERY_MS
                while(isActive && !stream.blocked) {
                    val end=app.current.value.time
                    if(end<next) { delay(180);continue }
                    next=(end/EVERY_MS+1)*EVERY_MS
                    app.current.update { it.copy(reviewing=true) }
                    try { p.review(Window(end),compress) }
                    catch(e:CancellationException) { throw e }
                    catch(e:Exception) { stream.state("复核延迟 · "+readable(e)) }
                    finally { app.current.update { it.copy(reviewing=false) } }
                }
            }
            val backfill=launch {
                while(isActive && !stream.blocked) {
                    delay(4000)
                    try {
                        if(p.recover()) stream.state("已补转 · 正在补译")
                        val backlog=p.dao.missing(id,false).filter { it.end<app.current.value.time-3500 }
                        for(c in backlog) p.fill(c)
                        if(backlog.isNotEmpty()) stream.state("实时转写")
                    } catch(e:CancellationException){throw e}
                    catch(_:Exception){delay(5000)}
                }
            }
            var bytes=0L
            var checkpoint=0L
            var silenced=false
            var retries=0
            val data=ByteArray(3200)
            try {
                while(isActive && !stop) {
                    val n=recorder.read(data,0,data.size,AudioRecord.READ_BLOCKING)
                    if(n==AudioRecord.ERROR_DEAD_OBJECT && retries++<2) {
                        recorder.release()
                        p.dao.warn(id,clock(bytes/BYTES_MS)+" 附近麦克风中断，已尝试恢复")
                        recorder=mic();continue
                    }
                    check(n>0)
                    file.write(data,0,n);bytes+=n
                    val level=peak(data,n)
                    if(p.voiceAt==0L && level>550) p.voiceAt=maxOf(1,p.elapsed()-100)
                    val ms=bytes/BYTES_MS
                    app.current.update { it.copy(time=ms,volume=(level/8500f).coerceAtMost(1f)) }
                    if(ms-checkpoint>=1000) {
                        checkpoint=ms
                        file.fd.sync()
                        p.dao.length(id,ms)
                        if(p.wav.parentFile!!.usableSpace<8_000_000L) throw IOException("storage")
                        if(Build.VERSION.SDK_INT>=29) {
                            val muted=recorder.activeRecordingConfiguration?.isClientSilenced==true
                            if(muted && !silenced) {
                                p.dao.warn(id,clock(ms)+" 麦克风被占用，部分声音可能缺失")
                                stream.state("麦克风被占用")
                            }
                            if(!muted && silenced) stream.state("麦克风已恢复")
                            silenced=muted
                        }
                    }
                }
            } finally {
                runCatching { recorder.stop() };recorder.release()
                app.current.update { it.copy(stopping=true,status="保存录音中") }
                withContext(NonCancellable) {
                    reviewJob.cancel();backfill.cancel()
                    withTimeoutOrNull(3500) { liveJob.join() }
                    liveJob.cancelAndJoin()
                    reviewJob.join();backfill.join()
                }
            }
        }
    }
    override fun onDestroy() { stop=true;scope.cancel();super.onDestroy() }
}
