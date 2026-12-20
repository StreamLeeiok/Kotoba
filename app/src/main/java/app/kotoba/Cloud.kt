package app.kotoba

import java.io.IOException
import java.util.Base64
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.*
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

fun json(vararg args:Pair<String,Any>) = JSONObject().apply { args.forEach { put(it.first,it.second) } }
fun arr(vararg values:Any) = JSONArray().apply { values.forEach { put(it) } }
private fun JSONObject.withLanguageHints(languages:SpeechLanguages) = apply {
    if(languages.sources.isNotEmpty()) put("language_hints",JSONArray(languages.sources.map { it.code }))
}

fun task(action:String,id:String,languages:SpeechLanguages=SpeechLanguages()):String {
    val payload=json("input" to JSONObject())
    if(action=="run-task") {
        payload.put("task_group","audio").put("task","asr").put("function","recognition")
            .put("model",STREAM_MODEL).put("parameters",json("format" to "pcm","sample_rate" to RATE,
                "heartbeat" to true).withLanguageHints(languages))
    }
    return json("header" to json("action" to action,"task_id" to id,"streaming" to "duplex"),
        "payload" to payload).toString()
}

fun audioRequest(bytes:ByteArray,prev:String,compressed:Boolean,languages:SpeechLanguages=SpeechLanguages()):JSONObject {
    val kind=if(compressed) "m4a" else "wav"
    val mime=if(compressed) "mp4" else "wav"
    val messages=JSONArray()
    if(prev.isNotBlank()) messages.put(json("role" to "user",
        "content" to arr(json("type" to "input_text","text" to prev.takeLast(390)))))
    val data="data:audio/$mime;base64,"+Base64.getEncoder().encodeToString(bytes)
    messages.put(json("role" to "user","content" to arr(json("type" to "input_audio",
        "input_audio" to json("data" to data)))))
    return json("model" to CLIP_MODEL,"input" to json("messages" to messages),
        "parameters" to json("format" to kind,"sample_rate" to "16000",
            "speaker_diarization_enabled" to false).withLanguageHints(languages))
}

fun translationRequest(text:String,model:String,languages:SpeechLanguages=SpeechLanguages()) = json("model" to model,
    "messages" to arr(json("role" to "user","content" to text)),
    "translation_options" to json("source_lang" to languages.mtSource,"target_lang" to languages.target.mt))

// Persist only a known error identifier, never server messages or request contents.
fun serviceCode(packet:JSONObject):String {
    val code=packet.optJSONObject("error")?.optString("code") ?: packet.optString("code")
    return when(code) {
        "AllocationQuota.FreeTierOnly","InvalidParameter","InvalidParameter.DataInspection",
        "InvalidParameter.Audio","InvalidParameter.AudioFormat","InvalidApiKey","AccessDenied",
        "ModelNotFound","model_not_found","DataInspectionFailed","InvalidParameter.AssociatedRole",
        "ASR_RESPONSE_HAVE_NO_WORDS","NO_VALID_AUDIO_ERROR","NO_INPUT_AUDIO_ERROR",
        "Throttling","Throttling.RateQuota","Arrearage","InvalidInput","InvalidRequest" -> code
        else -> ""
    }
}
class ApiFault(val status:Int,val reason:String=""):IOException() {
    val denied get()=status in listOf(401,403)
    val transient get()=status==429 || status>=500 || status==408
}
fun readable(e:Throwable) = when(e) {
    is ApiFault -> when {
        e.reason=="AllocationQuota.FreeTierOnly" -> "免费额度已用完或过期，本模型已停用"
        e.status==401 || e.status==403 -> "请检查新加坡密钥、工作空间和模型权限"
        e.status==429 -> "百炼限流，稍后重试"
        e.status==400 -> "请求未被接受"
        e.status==404 -> "请检查模型是否可用及工作空间 ID"
        e.status==413 -> "音频分段过大"
        else -> "云服务暂不可用"
    } + "（"+(if(e.status==0) "服务事件" else "HTTP "+e.status)+
        (if(e.reason.isBlank()) "" else " · "+e.reason)+"）"
    is IOException -> "网络或文件读取异常"
    is SecurityException -> "请检查麦克风及文件权限"
    else -> "处理失败，请重试"
}

object Network {
    val http=OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .connectTimeout(10,TimeUnit.SECONDS).readTimeout(150,TimeUnit.SECONDS)
        .writeTimeout(40,TimeUnit.SECONDS).callTimeout(200,TimeUnit.SECONDS)
        .retryOnConnectionFailure(false).build()
    val socket=http.newBuilder().readTimeout(0,TimeUnit.SECONDS).callTimeout(0,TimeUnit.SECONDS)
        .pingInterval(12,TimeUnit.SECONDS).build()
    fun cancel() { http.dispatcher.cancelAll() }
}

fun sentence(j:JSONObject,defaultEnd:Long):Slice? {
    if(j.optBoolean("heartbeat")) return null
    val text=j.optString("text").trim()
    if(text.isBlank()) return null
    val a=j.optLong("begin_time",0L).coerceAtLeast(0)
    return Slice(a,j.optLong("end_time",defaultEnd).coerceAtLeast(a+1),text)
}

class ClipParser(private val duration:Long, private val polishDraft:List<Slice>?=null) {
    private val lines=sortedMapOf<Long,List<Slice>>()
    private var fallback=""
    private var valid=false
    var usd=0.0
    fun ingest(raw:String) {
        val line=raw.removePrefix("data:").trim()
        if(!line.startsWith("{")) return
        val packet=JSONObject(line)
        if(packet.has("code") && !packet.has("output")) throw ApiFault(0,serviceCode(packet))
        val obj=packet.optJSONObject("output") ?: return
        valid=true
        if (obj.has("text")) fallback=obj.optString("text").trim()
        fun add(j:JSONObject) {
            if(!j.optBoolean("sentence_end",true)) return
            val part=sentence(j,duration) ?: return
            if(part.start>=duration) return
            val bounded=part.copy(end=minOf(duration,part.end))
            if(polishDraft==null) {
                lines[part.start]=listOf(bounded)
                return
            }
            val words=buildList {
                val array=j.optJSONArray("words") ?: return@buildList
                for(i in 0 until array.length()) {
                    val word=array.optJSONObject(i) ?: continue
                    val start=word.optLong("begin_time",-1)
                    val end=word.optLong("end_time",-1)
                    val text=word.optString("text")
                    if(word.optBoolean("fixed",true) && start>=0 && end>start && text.isNotBlank())
                        add(Slice(start,end,text))
                }
            }
            lines[part.start]=polishSegments(bounded,words,polishDraft)
        }
        obj.optJSONObject("sentence")?.let(::add)
        obj.optJSONArray("sentences")?.let { a -> for(i in 0 until a.length()) add(a.getJSONObject(i)) }
        packet.optJSONObject("usage")?.let { usd=costUsd(CLIP_MODEL,it.optLong("input_tokens"),it.optLong("output_tokens")) }
    }
    fun finish():List<Slice> {
        if(!valid) throw IOException("invalid result")
        if(lines.isNotEmpty()) return lines.values.flatten()
        if(fallback.isBlank()) return emptyList()
        val whole=Slice(0,duration,fallback)
        return if(polishDraft==null) listOf(whole) else polishSegments(whole,emptyList(),polishDraft)
    }
}

class Cloud(val auth:Credentials,private val client:OkHttpClient=Network.http,
            val languages:SpeechLanguages=SpeechLanguages(),
            private val meter:suspend(Double,Long)->Unit={_,_->}) {
    private val host=auth.host
    private fun req(url:String) = Request.Builder().url(url).header("Authorization","Bearer "+auth.key)
    private suspend fun <T> post(path:String,body:JSONObject,sse:Boolean,parse:(ResponseBody)->T):T =
        suspendCancellableCoroutine { cont ->
            val request=req("https://"+host+path).apply {
                if(sse) header("X-DashScope-SSE","enable")
            }.post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType())).build()
            val call=client.newCall(request)
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object:Callback {
                override fun onFailure(call:Call,e:IOException) { if(cont.isActive) cont.resumeWithException(e) }
                override fun onResponse(call:Call,response:Response) {
                    val r=runCatching { response.use {
                        if(!it.isSuccessful) {
                            val reason=runCatching { serviceCode(JSONObject(it.peekBody(4096L).string())) }.getOrDefault("")
                            throw ApiFault(it.code,reason)
                        }
                        parse(it.body ?: throw IOException())
                    } }
                    if(cont.isActive) cont.resumeWith(r)
                }
            })
        }
    internal suspend fun summarize(source:SummarySource,language:UiLanguage):SummaryText =
        post("/compatible-mode/v1/chat/completions",summaryRequest(source,language),false) {
            val packet=try { JSONObject(it.string()) } catch(_:org.json.JSONException) { throw InvalidSummary() }
            summaryResponse(packet,source)
        }

    suspend fun translate(text:String,model:String):String {
        if(text.isBlank()) return ""
        val response=post("/compatible-mode/v1/chat/completions",translationRequest(text,model,languages),false) { JSONObject(it.string()) }
        val usage=response.optJSONObject("usage")
        if(usage!=null) meter(costUsd(model,usage.optLong("prompt_tokens"),usage.optLong("completion_tokens")),0)
        return response.getJSONArray("choices").getJSONObject(0).getJSONObject("message")
            .getString("content").trim().ifBlank { throw IOException("empty MT") }
    }
    // Only the live draft uses the incremental OpenAI-compatible MT response.
    // Never promote an interrupted stream to a saved translation.
    suspend fun preview(text:String,onText:(String)->Unit):String {
        val request=translationRequest(text,QUICK,languages).put("stream",true)
            .put("stream_options",json("include_usage" to true))
        var usage:JSONObject?=null
        val result=post("/compatible-mode/v1/chat/completions",request,false) { body ->
            val out=StringBuilder()
            var finished=false
            body.charStream().buffered().useLines { lines ->
                for(raw in lines) {
                    val data=raw.trim().removePrefix("data:").trim()
                    if(data=="[DONE]") { finished=true; break }
                    if(!data.startsWith("{")) continue
                    val packet=JSONObject(data)
                    if(packet.has("error")) throw ApiFault(0,serviceCode(packet))
                    packet.optJSONObject("usage")?.let { usage=it }
                    val choice=packet.optJSONArray("choices")?.optJSONObject(0) ?: continue
                    val message=choice.optJSONObject("message")
                    val fragment=(choice.optJSONObject("delta") ?: message)?.opt("content") as? String
                    if(!fragment.isNullOrEmpty()) {
                        out.append(fragment)
                        onText(out.toString().trim())
                    }
                    when(choice.opt("finish_reason") as? String) {
                        "stop" -> finished=true
                        null,"" -> if(message!=null) finished=true
                        else -> throw IOException("Incomplete translation")
                    }
                }
            }
            if(!finished || out.isBlank()) throw IOException("Incomplete translation")
            out.toString().trim()
        }
        usage?.let { meter(costUsd(QUICK,it.optLong("prompt_tokens"),it.optLong("completion_tokens")),0L) }
        return result
    }
    suspend fun recognize(bytes:ByteArray,duration:Long,prev:String="",compressed:Boolean=false,
                          polishDraft:List<Slice>?=null):List<Slice> {
        val parser=ClipParser(duration,polishDraft)
        post("/api/v1/services/aigc/multimodal-generation/generation",audioRequest(bytes,prev,compressed,languages),true) { data ->
            data.charStream().buffered().useLines { lines -> lines.forEach(parser::ingest) }
        }
        val parts=parser.finish()
        meter(parser.usd,(bytes.size.toLong()+2)/3*4)
        return parts
    }
    fun open(listener:WebSocketListener):WebSocket =
        Network.socket.newWebSocket(req("wss://"+host+"/api-ws/v1/inference").build(),listener)
    suspend fun checkKey():String {
        return withTimeout(20000) { translate("こんにちは。",QUICK) }
    }
}
