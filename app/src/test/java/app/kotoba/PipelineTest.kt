package app.kotoba

import kotlinx.coroutines.*
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34])
class PipelineTest {
    @Test fun speechLanguagesSurviveSettingsChangeDuringRecoveryAndPolish() = runBlocking {
        withContext(Dispatchers.IO) {
            val app=RuntimeEnvironment.getApplication() as App
            withTimeout(10000) { while(!app.ready.value) delay(20) }
            val id="multilingual"
            val languages=SpeechLanguages.decode("ja,en>ko")
            app.dao.add(Note(id,"Test",1,"local",4000,"polishing",languages=languages))
            app.dao.addGap(Gap(id,0,4000))
            app.sound(id).writeBytes(wavHeader(128000)+ByteArray(128000))
            SpeechLanguages.decode("en>ja").save(app)
            val note=app.dao.get(id)!!
            val sent=java.util.concurrent.ConcurrentLinkedQueue<org.json.JSONObject>()
            val fake=OkHttpClient.Builder().addInterceptor { chain ->
                val r=chain.request()
                val body=okio.Buffer()
                r.body!!.writeTo(body)
                val packet=org.json.JSONObject(body.readUtf8())
                sent.add(packet)
                val reply=when {
                    packet.has("parameters") -> """data:{"output":{"sentences":[{"begin_time":0,"end_time":3000,"text":"Hello, みんな。"}]}}"""
                    packet.optBoolean("stream") -> """data:{"choices":[{"delta":{"content":"안녕"},"finish_reason":"stop"}]}"""
                    else -> """{"choices":[{"message":{"content":"안녕"}}]}"""
                }
                Response.Builder().code(200).protocol(Protocol.HTTP_1_1).request(r)
                    .message("fixture").body(reply.toResponseBody()).build()
            }.build()
            val pipe=Pipeline(app,id,Credentials("fixture-only","","local"),fake,note.languages)
            assertEquals("안녕",pipe.cloud.preview("Hello") {})
            assertTrue(pipe.recover())
            pipe.missing(false)
            pipe.polish(note)
            pipe.missing(true)
            assertEquals(listOf(QUICK,CLIP_MODEL,QUICK,CLIP_MODEL,PRECISE),sent.map { it.getString("model") })
            for(packet in sent) {
                if(packet.has("parameters")) {
                    val hints=packet.getJSONObject("parameters").getJSONArray("language_hints")
                    assertEquals("ja",hints.getString(0))
                    assertEquals("en",hints.getString(1))
                } else {
                    val mt=packet.getJSONObject("translation_options")
                    assertEquals("auto",mt.getString("source_lang"))
                    assertEquals("Korean",mt.getString("target_lang"))
                }
            }
            assertEquals("안녕",app.dao.range(id,true,0,4000).single().zh)
        }
    }

    @Test fun afterStopReusesPolishedSpeechForGaps() = runBlocking {
        withContext(Dispatchers.IO) {
            val app=RuntimeEnvironment.getApplication() as App
            withTimeout(10000) { while(!app.ready.value) delay(20) }
            val calls=AtomicInteger()
            val fake=OkHttpClient.Builder().addInterceptor { chain ->
                calls.incrementAndGet()
                error("Gap completion must not send a second audio request")
            }.build()
            val n=Note("tail","复核",11,"local",70400,"polishing")
            val p=Pipeline(app,n.id,Credentials("local-fixture","","local"),fake)
            app.dao.add(n)
            val live=p.insert(Slice(59870,64960,"第一稿"),"初稿")
            app.dao.addGap(Gap(n.id,64960,70400))
            app.dao.addGap(Gap(n.id,25000,32000))
            p.insert(Slice(59870,65200,"本文"),"正文",true)
            val missed=p.insert(Slice(25800,30800,"来週"),final=true)
            p.restoreCoveredGaps()
            assertNotNull(app.dao.gap(n.id))
            app.dao.progress(n.id,n.duration)
            p.restoreCoveredGaps()
            assertNotNull(app.dao.gap(n.id))
            app.dao.translate(missed,"下周")
            p.restoreCoveredGaps()
            p.restoreCoveredGaps()
            assertNull(app.dao.gap(n.id))
            val rows=app.dao.range(n.id,false,0,n.duration)
            assertEquals(listOf("来週","第一稿"),rows.map { it.ja })
            assertEquals(listOf("下周","初稿"),rows.map { it.zh })
            assertEquals(live,rows.last().uid)
            assertEquals(0,calls.get())
        }
    }

    @Test fun liveCorrectionAndRecovery() = runBlocking {
        withContext(Dispatchers.IO) {
            val app=RuntimeEnvironment.getApplication() as App
            withTimeout(10000) { while(!app.ready.value) delay(20) }
            val note=Note("sample","内部测试",10,"local",45000)
            app.dao.add(note)
            app.current.value=Live("sample",45000)
            app.sound(note.id).writeBytes(wavHeader(1440000)+ByteArray(1440000))
            val requests=AtomicInteger(0)
            val fake=OkHttpClient.Builder().addInterceptor { chain ->
                val r=chain.request()
                requests.incrementAndGet()
                val body=if(r.url.encodedPath.endsWith("/generation"))
                    """data:{"output":{"sentences":[{"begin_time":1200,"end_time":4000,"text":"先週"},{"begin_time":21000,"end_time":23500,"text":"化学"}]}}"""
                    else """{"choices":[{"message":{"content":"化学"}}]}"""
                Response.Builder().code(200).protocol(Protocol.HTTP_1_1).request(r).message("fixture").body(body.toResponseBody()).build()
            }.build()
            val pipe=Pipeline(app,note.id,Credentials("local-fixture","","local"),fake)
            pipe.insert(Slice(1200,4000,"来週"),"下周")
            val old=pipe.insert(Slice(21000,23500,"科学"),"科学")
            pipe.review(Window(45000),false)
            val result=app.dao.range(note.id,false,0,45000)
            assertEquals(listOf("来週","化学"),result.map { it.ja })
            assertEquals(listOf("下周","化学"),result.map { it.zh })
            assertEquals(0,app.dao.translate(old,"过期"))
            assertEquals(2,requests.get())
            app.dao.addGap(Gap(note.id,0,45000))
            assertTrue(pipe.recover())
            assertNull(app.dao.gap(note.id))
            assertEquals(2,app.dao.range(note.id,false,0,45000).size)
            pipe.polish(note)
            assertEquals(45000L,app.dao.get(note.id)!!.progress)
            assertEquals(listOf("先週","化学"),app.dao.range(note.id,true,0,45000).map { it.ja })
            assertEquals("来週",app.dao.range(note.id,false,0,45000).first().ja)
            val count=requests.get()
            pipe.polish(app.dao.get(note.id)!!)
            assertEquals(count,requests.get())
            app.sound(note.id).delete()
            Unit
        }
    }
}
