package app.kotoba

import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.update
import okhttp3.*
import okio.ByteString.Companion.toByteString
import org.json.JSONObject
import java.io.IOException
import java.io.RandomAccessFile
import java.util.UUID
import kotlin.math.*

private sealed class Incoming {
    class Packet(val data:String):Incoming()
    class Closed(val code:Int):Incoming()
}

class Streaming(private val app:App,private val pipe:Pipeline) {
    private val id=pipe.id
    private var through=0L
    @Volatile var blocked=false
    fun state(msg:String) {
        app.current.update { if(it.id==id && !it.stopping) it.copy(status=msg) else it }
    }
    private suspend fun gap(end:Long) {
        if(end>through) pipe.dao.addGap(Gap(id,through,end))
        through=max(end,through)
    }
    suspend fun stream() = supervisorScope {
        var backoff=1000L
        try {
            while(isActive && !app.current.value.stopping && !blocked) {
                val begin=pipe.elapsed()
                try { connection(this) }
                catch(e:CancellationException) { throw e }
                catch(e:Exception) {
                    blocked=e is ApiFault && e.denied
                    state(if(blocked) "密钥或模型权限异常 · 录音已保留" else "本地录音中 · 等待重连")
                } finally {
                    withContext(NonCancellable) { pipe.resetDraft() }
                }
                if(app.current.value.stopping || blocked) break
                if(pipe.elapsed()-begin>15000) backoff=1000L
                delay(backoff);backoff=min(15000,backoff*2)
            }
            if(blocked) while(isActive && !app.current.value.stopping) delay(200)
        } finally {
            withContext(NonCancellable) {
                val last=app.current.value.time
                if(last-through>=150) gap(last)
            }
        }
    }
    private suspend fun connection(parent:CoroutineScope) = coroutineScope {
        val taskId=UUID.randomUUID().toString().replace("-","")
        val inbox=Channel<Incoming>(128)
        val ws=pipe.cloud.open(object:WebSocketListener() {
            override fun onOpen(webSocket:WebSocket,response:Response) {
                webSocket.send(task("run-task",taskId,pipe.cloud.languages))
            }
            override fun onMessage(webSocket:WebSocket,text:String) {
                if(!inbox.trySend(Incoming.Packet(text)).isSuccess) {
                    webSocket.cancel();inbox.close()
                }
            }
            override fun onFailure(webSocket:WebSocket,t:Throwable,response:Response?) {
                inbox.trySend(Incoming.Closed(response?.code?:0));inbox.close()
            }
            override fun onClosed(webSocket:WebSocket,code:Int,reason:String) { inbox.close() }
            override fun onClosing(webSocket:WebSocket,code:Int,reason:String) { webSocket.close(1000,null);inbox.close() }
        })
        var base=-1L
        var sent=0L
        var usd=0.0
        var finishAt=0L
        var bytes=0L
        val started=pipe.elapsed()
        try {
            RandomAccessFile(pipe.wav,"r").use { input ->
                while(isActive) {
                    val live=app.current.value
                    if(base<0 && (pipe.elapsed()-started>12000 || live.stopping)) throw IOException()
                    if(finishAt>0 && pipe.elapsed()-finishAt>2200) throw IOException()
                    if(base>=0 && finishAt==0L) {
                        if(live.time-sent>3000 || ws.queueSize()>RATE*4) throw IOException()
                        while(sent<live.time) {
                            val length=min(100,live.time-sent)
                            val buf=ByteArray((length*BYTES_MS).toInt())
                            input.seek(44+sent*BYTES_MS);input.readFully(buf)
                            if(!ws.send(buf.toByteString())) throw IOException()
                            sent+=length;bytes+=buf.size
                        }
                        if(live.stopping) {
                            ws.send(task("finish-task",taskId))
                            finishAt=pipe.elapsed()
                        }
                    }
                    val packet=withTimeoutOrNull(35) { inbox.receiveCatching() } ?: continue
                    val event=packet.getOrNull() ?: throw IOException()
                    if(event is Incoming.Closed) throw ApiFault(event.code)
                    val obj=JSONObject((event as Incoming.Packet).data)
                    val header=obj.getJSONObject("header")
                    val payload=obj.optJSONObject("payload")
                    payload?.optJSONObject("usage")?.let {
                        usd=max(usd,costUsd(STREAM_MODEL,it.optLong("input_tokens"),it.optLong("output_tokens")))
                    }
                    when(header.optString("event")) {
                        "task-started" -> {
                            base=if(live.time-through>1500) max(through,live.time-300) else through
                            if(base>through) gap(base)
                            sent=base
                            state("实时转写")
                        }
                        "result-generated" -> {
                            val j=payload?.optJSONObject("output")?.optJSONObject("sentence") ?: continue
                            if(base<0 || j.optBoolean("heartbeat")) continue
                            val fragment=sentence(j,sent-base)?.shifted(base) ?: continue
                            val part=fragment.copy(end=min(sent,fragment.end))
                            if(part.end<=part.start) continue
                            pipe.dao.firstJa(id,pipe.latency())
                            val number=j.optLong("sentence_id",-1L).takeIf { it>0 }
                            if(j.optBoolean("sentence_end")) {
                                val row=pipe.finishDraft(number,part)
                                through=max(through,part.end)
                                if(row!=null && row.zh.isBlank()) parent.launch {
                                    try { pipe.fill(row) }
                                    catch(e:CancellationException){throw e}
                                    catch(_:Exception) { state("实时转写 · 译文待补") }
                                }
                            } else {
                                pipe.updateDraft(parent,number,part)
                            }
                        }
                        "task-failed" -> {
                            val code=header.optString("error_code")
                            throw ApiFault(if(code.contains("Auth",true)||code.contains("Access",true)) 403 else 503)
                        }
                        "task-finished" -> {
                            // Acknowledgement covers the submitted audio, including trailing silence.
                            if (finishAt > 0L) through=max(through,sent)
                            break
                        }
                    }
                }
            }
        } finally {
            ws.close(1000,null);inbox.cancel()
            withContext(NonCancellable) { pipe.dao.usage(id,usd,bytes) }
        }
    }
}
