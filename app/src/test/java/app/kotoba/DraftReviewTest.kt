package app.kotoba

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34])
class DraftReviewTest {
    private val live=Slice(1200,9700,"この書類にこうな反抗する時は確認します")
    private val fixed="この書類にハンコ押す時は確認します"
    private val extension="ので、こちらも見てください。"
    private val later=live.copy(end=12800,text=live.text+extension)

    private class Fixture(val pipe:Pipeline,val app:App) {
        var clip:suspend ()->Unit={}
        var mt:suspend ()->Unit={}
        val count=AtomicInteger()
        var response="""data:{"output":{"sentences":[{"begin_time":1200,"end_time":4600,"text":"この書類にハンコ"},{"begin_time":4600,"end_time":9700,"text":"押す時は確認します"}]}}"""
        suspend fun expect(text:String)=withTimeout(4500) { app.current.first { it.translatedSource==text } }
    }

    private fun scenario(block:suspend Fixture.()->Unit)=runBlocking {
        withContext(Dispatchers.IO) {
            val app=RuntimeEnvironment.getApplication() as App
            withTimeout(10000) { while(!app.ready.value) delay(20) }
            lateinit var f:Fixture
            val fake=OkHttpClient.Builder().addInterceptor { chain ->
                val req=chain.request()
                val body=if(req.url.encodedPath.endsWith("/generation")) {
                    f.count.incrementAndGet()
                    runBlocking { f.clip() }
                    f.response
                } else {
                    val buf=Buffer()
                    req.body!!.writeTo(buf)
                    val json=JSONObject(buf.readUtf8())
                    val src=json.getJSONArray("messages").getJSONObject(0).getString("content")
                    val zh=if(src.contains("ハンコ")) "盖章时" else "反抗时"
                    if(json.optBoolean("stream")) {
                        """data: {"choices":[{"delta":{"content":"${zh}确认"},"finish_reason":"stop"}]}"""+"\n"+"data: [DONE]"
                    } else {
                        check(json.getString("model")==PRECISE)
                        runBlocking { f.mt() }
                        """{"choices":[{"message":{"content":"${zh}请确认。"}}]}"""
                    }
                }
                Response.Builder().code(200).protocol(Protocol.HTTP_1_1).request(req).message("fixture")
                    .body(body.toResponseBody()).build()
            }.build()
            val id="draft"
            app.dao.add(Note(id,"回归测试",100,"local",10000))
            app.current.value=Live(id,10000)
            val pipe=Pipeline(app,id,Credentials("fixture-only","","local"),fake)
            pipe.wav.writeBytes(wavHeader(320000)+ByteArray(320000))
            f=Fixture(pipe,app)
            try {
                pipe.updateDraft(app.io,1,live)
                f.block()
            } finally {
                pipe.resetDraft()
                pipe.wav.delete()
                Unit
            }
        }
    }

    @Test fun firstTickRevisesUnfinishedSpeechAndKeepsGrowingTail()=scenario {
        expect(live.text)
        assertEquals("反抗时确认",app.current.value.zh)
        clip={
            app.current.update { it.copy(time=12800) }
            pipe.updateDraft(app.io,1,later)
        }
        pipe.review(Window(10000),false)
        assertEquals(1,count.get())
        assertTrue(app.dao.range(pipe.id,false,0,13000).isEmpty())
        val visible=liveRows(emptyList(),app.current.value).single()
        assertEquals(fixed+extension,visible.ja)
        assertEquals(later.text,visible.oldJa)
        assertTrue(visible.zh.isNotBlank() && visible.changed>0)
        expect(fixed+extension)
        assertEquals("盖章时确认",app.current.value.zh)
        val final=later.copy(text=later.text+"はい。",end=14300)
        pipe.updateDraft(app.io,1,final)
        assertEquals(fixed+extension+"はい。",app.current.value.partial!!.text)
        val row=pipe.finishDraft(1,final)!!
        assertEquals(fixed+extension+"はい。",row.ja)
        assertEquals("",row.zh)
        assertEquals("盖章时确认",liveRows(listOf(row),app.current.value).single().zh)
        pipe.fill(row)
        assertEquals("盖章时请确认。",app.dao.range(pipe.id,false,0,15000).single().zh)
        assertEquals(1,app.dao.get(pipe.id)!!.changes)
        pipe.updateDraft(app.io,2,later.copy(start=15000,end=27000))
        assertEquals(later.text,app.current.value.partial!!.text)
        assertNull(app.current.value.revision)
    }

    @Test fun resultFollowsItsOwnRowWhenUtteranceEndedDuringNetworkCall()=scenario {
        var uid=0L
        val next=Slice(13500,15000,"別の話をします。")
        clip={
            app.current.update { it.copy(time=15000) }
            uid=pipe.finishDraft(1,later)!!.uid
            pipe.updateDraft(app.io,2,next)
        }
        pipe.review(Window(10000),false)
        val row=app.dao.range(pipe.id,false,0,15000).single()
        assertEquals(fixed+extension,row.ja)
        assertEquals("盖章时请确认。",row.zh)
        assertEquals(next,app.current.value.partial)
        assertEquals(0,app.dao.translate(uid,"过时的译文"))
        assertFalse(row.checked)
    }

    @Test fun continuousFortyFiveSecondDraftProtectsAnOlderIdenticalMistake()=scenario {
        val prefix=live.text+"。ここまでが最初の説明です。"
        pipe.updateDraft(app.io,1,live.copy(end=30000,text=prefix))
        pipe.updateDraft(app.io,1,live.copy(end=45000,text=prefix+live.text))
        app.current.update { it.copy(time=45000) }
        pipe.wav.writeBytes(wavHeader(1440000)+ByteArray(1440000))
        response="""data:{"output":{"sentences":[{"begin_time":1200,"end_time":9700,"text":"$fixed"},{"begin_time":30000,"end_time":45000,"text":"$fixed"}]}}"""
        pipe.review(Window(45000),false)
        assertEquals(prefix+fixed,app.current.value.partial!!.text)
        assertEquals(1,app.dao.get(pipe.id)!!.changes)
        val saved=pipe.finishDraft(1,live.copy(end=46000,text=prefix+live.text+"。"))!!
        assertEquals(prefix+fixed+"。",saved.ja)
        assertEquals(1200L,saved.start)
    }

    @Test fun newTurnDuringRecognitionCannotReceiveStaleCorrection()=scenario {
        clip={ pipe.updateDraft(app.io,2,live.copy(start=10500,end=17000)) }
        pipe.review(Window(10000),false)
        assertEquals(live.text,app.current.value.partial!!.text)
        assertEquals(0,app.dao.get(pipe.id)!!.changes)
    }

    @Test fun lateTranslationCannotRewriteExpiredSpeech()=scenario {
        clip={ pipe.finishDraft(1,later) }
        mt={ app.current.update { it.copy(time=32000) } }
        pipe.review(Window(10000),false)
        assertEquals(32000L,app.current.value.time)
        assertEquals(later.text,app.dao.range(pipe.id,false,0,32000).single().ja)
        assertEquals(0,app.dao.get(pipe.id)!!.changes)
    }
}
