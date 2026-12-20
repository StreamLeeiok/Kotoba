package app.kotoba

import java.io.IOException
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class LiveTranslationTest {
    private class Call(val source:String,val emit:(String)->Unit) {
        val result=CompletableDeferred<String>()
    }
    private class Fixture {
        val live=MutableStateFlow(Live(id="n"))
        val requests=Channel<Call>(Channel.UNLIMITED)
        var firstCount=0
        val draft=LiveTranslation("n",live,{ source, emit ->
            val call=Call(source,emit)
            requests.send(call)
            call.result.await()
        }) { firstCount++ }
        suspend fun next()=withTimeout(3500) { requests.receive() }
        suspend fun expect(text:String)=withTimeout(3500) { live.first { it.translatedSource==text } }
    }

    @Test fun keepsVisibleTranslationThroughExtensionRewriteAndHandoff()=runBlocking {
        val f=Fixture()
        val a=Slice(200,1200,"次の会議")
        val b=Slice(200,2300,"次の会議は来週")
        val c=Slice(200,3300,"次の会議は来週の金曜日")
        try {
            f.draft.update(this,1,a)
            val first=f.next()
            first.emit("下次")
            assertEquals("下次",f.live.value.zh)
            f.draft.update(this,1,b)
            f.draft.update(this,1,c)
            assertEquals("下次",f.live.value.zh)
            first.emit("下次会议")
            first.result.complete("下次会议")
            f.expect(a.text)
            val latest=f.next()
            assertEquals(c.text,latest.source)
            latest.emit("我们")
            assertEquals("下次会议",f.live.value.zh)
            latest.result.complete("我们下周五开会")
            f.expect(c.text)
            assertEquals("我们下周五开会",f.live.value.zh)
            assertEquals(1,f.firstCount)
            val end=c.copy(text=c.text+"です。")
            assertEquals("",f.draft.finish(1,end))
            val saved=Caption("n",end.start,end.end,end.text,uid=3)
            assertEquals("我们下周五开会",liveRows(listOf(saved),f.live.value).single().zh)
            f.draft.committed(3,end)
            assertEquals("我们下周五开会",liveRows(emptyList(),f.live.value).single().zh)
            assertEquals("我们下周五开会",liveRows(listOf(saved),f.live.value).single().zh)
            assertTrue(saved.zh.isEmpty())
            val confirmed=saved.copy(zh="下次会议在下周五。")
            assertEquals(confirmed,liveRows(listOf(confirmed),f.live.value).single())
            val correction=confirmed.copy(uid=4,zh="下次会议定于下周五。")
            assertEquals(correction,liveRows(listOf(correction),f.live.value).single())
        } finally { f.draft.reset() }
    }

    @Test fun interruptedOrSupersededPreviewCannotOverwriteLaterSpeech()=runBlocking {
        val f=Fixture()
        val a=Slice(0,900,"会議は水曜日")
        val b=a.copy(text="会議は木曜日")
        try {
            f.draft.update(this,7,a)
            val first=f.next()
            first.emit("会议在")
            f.draft.update(this,7,b)
            first.emit("会议在周三")
            first.result.complete("会议在周三")
            val second=f.next()
            assertEquals("会议在",f.live.value.zh)
            second.emit("会议在周四")
            assertEquals("会议在周四",f.live.value.zh)
            second.result.completeExceptionally(IOException("offline"))
            yield()
            assertEquals("会议在周四",f.live.value.zh)
            assertEquals("",f.draft.finish(7,b))
            f.draft.committed(42,b)
            val next=Slice(1300,2300,"また明日")
            f.draft.update(this,8,next)
            second.emit("会议在周四上午")
            assertEquals("",f.live.value.zh)
            assertEquals(listOf("会议在周四",""),liveRows(emptyList(),f.live.value).map { it.zh })
            val third=f.next()
            third.result.complete("明天见")
            f.expect(next.text)
            assertEquals("明天见",f.draft.finish(8,next))
        } finally { f.draft.reset() }
    }

    @Test fun repeatedTimingPacketsDoNotRestartTranslationAndResetIsolatesSessions()=runBlocking {
        val f=Fixture()
        val part=Slice(0,600,"おはよう")
        try {
            f.draft.update(this,null,part)
            val call=f.next()
            repeat(40) { f.draft.update(this,null,part.copy(end=700L+it)) }
            call.emit("早")
            assertEquals("早",f.live.value.zh)
            f.draft.reset()
            f.draft.update(this,null,part)
            call.emit("早上好")
            assertEquals("",f.live.value.zh)
            val next=f.next()
            next.result.complete("早安")
            f.expect(part.text)
            assertEquals("早安",f.live.value.zh)
            assertEquals(1,f.firstCount)
            assertTrue(f.requests.tryReceive().isFailure)
        } finally { f.draft.reset() }
    }

    @Test fun parsesIncrementalChineseAndRejectsTruncation()=runBlocking {
        suspend fun run(body:String,onText:(String)->Unit):String {
            val fake=OkHttpClient.Builder().addInterceptor { chain ->
                val request=chain.request()
                val buf=Buffer()
                request.body!!.writeTo(buf)
                val sent=JSONObject(buf.readUtf8())
                check(sent.getBoolean("stream") && sent.getString("model")==QUICK)
                Response.Builder().code(200).protocol(Protocol.HTTP_1_1).request(request)
                    .message("fixture").body(body.toResponseBody()).build()
            }.build()
            return Cloud(Credentials("fixture-only","","n"),fake).preview("こんばんは",onText)
        }
        val chunks=mutableListOf<String>()
        val body="""
            data: {"choices":[{"delta":{"role":"assistant","content":null}}]}
            data: {"choices":[{"delta":{"content":"晚上"}}]}

            data: {"choices":[{"delta":{"content":"好"}}]}
        """.trimIndent()
        val tail="""

            data: {"choices":[{"delta":{},"finish_reason":"stop"}]}
            data: {"choices":[],"usage":{"prompt_tokens":8,"completion_tokens":3}}
            data: [DONE]
        """.trimIndent()
        assertEquals("晚上好",run(body+tail) { chunks+=it })
        assertEquals(listOf("晚上","晚上好"),chunks)
        assertTrue(runCatching { run(body) {} }.isFailure)
    }
}
