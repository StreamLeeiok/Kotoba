package app.kotoba

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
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
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

class SummaryTest {
    private val rows=listOf(Caption("session",3000,6000,"来週です。","下周。",true),
        Caption("session",0,3000,"初稿"),Caption("session",0,3000,"発表は","报告在",true),
        Caption("other",1,3,"別の記録","",true))
    private val source=summarySource("session",true,rows)
    private val result=json("overview" to "报告定在下周。","points" to
        arr(json("line" to 2,"text" to "下周报告"),json("line" to 309,"text" to "未定位")),
        "actions" to arr()).toString()
    private fun packet(reason:String="stop",text:String=result)=json("choices" to
        arr(json("finish_reason" to reason,"message" to json("content" to text))))

    @Test fun oneRequestWithOnlyOrderedSelectedTextAndPinnedSingaporeModel()=runBlocking {
        var payload=""
        var url=""
        val calls=AtomicInteger()
        val fake=OkHttpClient.Builder().addInterceptor { chain ->
            calls.incrementAndGet()
            val r=chain.request()
            url=r.url.toString()
            payload=Buffer().also { r.body!!.writeTo(it) }.readUtf8()
            Response.Builder().code(200).protocol(Protocol.HTTP_1_1).request(r).message("ok")
                .body(packet().toString().toResponseBody()).build()
        }.build()
        val text=Cloud(Credentials("fixture-test","llm-fixture","user"),fake)
            .summarize(source,UiLanguage.Chinese)
        assertEquals(1,calls.get())
        assertEquals("https://llm-fixture.ap-southeast-1.maas.aliyuncs.com/compatible-mode/v1/chat/completions",url)
        val req=JSONObject(payload)
        assertEquals("deepseek-v4.1-flash-1214",req.getString("model"))
        assertFalse(req.getBoolean("enable_thinking"))
        assertEquals("json_object",req.getJSONObject("response_format").getString("type"))
        val input=req.getJSONArray("messages").getJSONObject(1).getString("content")
        assertTrue(input.indexOf("発表は") in 0 until input.indexOf("来週です。"))
        for(secret in listOf("fixture-test","other","session","初稿","下周","別の記録","input_audio","报告在"))
            assertFalse(secret,input.contains(secret))
        assertEquals(3000L,text.points.first().start)
        assertNull(text.points.last().start)
        assertEquals(text,decodeSummary(text.encode()))
        assertEquals("初稿",summarySource("session",false,rows).lines.single().ja)
    }

    @Test fun neverAcceptsEmptyTruncatedOrOutOfBudgetResults() {
        for(p in listOf(packet("length"),packet("content_filter"),packet(text=""),packet(text="{}"),
            packet(text="""{"overview":"  ","points":[],"actions":[]}"""))) {
            assertTrue(runCatching { summaryResponse(p,source) }.exceptionOrNull() is InvalidSummary)
        }
        val quota=json("error" to json("code" to "AllocationQuota.FreeTierOnly","message" to "private"))
        val err=runCatching { summaryResponse(quota,source) }.exceptionOrNull()!!
        assertTrue(readable(err).contains("免费额度"))
        assertFalse(readable(err).contains("private"))
        val large=summarySource("session",true,listOf(rows.first().copy(ja="長".repeat(300000))))
        assertTrue(runCatching { summaryRequest(large,UiLanguage.English) }.exceptionOrNull() is SummaryTooLong)
    }

    @Test fun completeHourKeepsBothEndsAndFingerprintIgnoresTranslation() {
        val session=(0 until 720).map {
            Caption("talk",it*5000L,it*5000L+5000,"講義の記録 $it","讲座的记录 $it")
        }
        val all=summarySource("talk",false,session)
        val request=summaryRequest(all,UiLanguage.Japanese).toString()
        assertTrue(request.contains("講義の記録 0"))
        assertTrue(request.contains("講義の記録 719"))
        assertTrue(request.contains("日本語"))
        assertEquals(all.hash,summarySource("talk",false,session.map { it.copy(zh="译文更新") }).hash)
        assertNotEquals(all.hash,summarySource("talk",false,session.drop(1)).hash)
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34])
class SummaryServiceTest {
    private fun scenario(block:suspend (App,Credentials,SummarySource)->Unit)=runBlocking {
        withContext(Dispatchers.IO) {
            val app=RuntimeEnvironment.getApplication() as App
            withTimeout(12000) { app.ready.first { it } }
            val auth=Credentials("fixture-secret","","owner")
            app.credentials.value=auth
            app.dao.add(Note("test","試験",1,auth.owner,4000,"done"))
            val line=Caption("test",0,4000,"試験です。","这是测试。",true)
            app.dao.put(line)
            block(app,auth,summarySource("test",true,listOf(line)))
        }
    }

    @Test fun requiresOptInAndPreventsDuplicateSubmissionsAndOrphans()=scenario { app,auth,source ->
        val finish=CompletableDeferred<Unit>()
        val calls=AtomicInteger()
        val service=SummaryService(app) { _,_,_ ->
            calls.incrementAndGet()
            finish.await()
            SummaryText("要点",emptyList(),emptyList())
        }
        val lang=UiLanguage.Chinese
        assertFalse(service.start("test",source,lang,auth,false))
        assertFalse(service.start("test",source.copy(lines=emptyList()),lang,auth,true))
        assertFalse(service.start("test",source,lang,Credentials("fixture-wrong","","other"),true))
        assertFalse(service.start("other",source,lang,auth,true))
        assertNull(app.dao.summary("test").first())
        assertEquals(0,calls.get())
        assertTrue(service.start("test",source,lang,auth,true))
        assertFalse(service.start("test",source,lang,auth,true))
        finish.complete(Unit)
        withTimeout(5000) { service.state.first { it["test"]?.busy!=true } }
        val saved=app.dao.summary("test").first()!!
        assertEquals("要点",decodeSummary(saved.content).overview)
        assertEquals(SUMMARY_MODEL,saved.model)
        assertEquals(1,calls.get())
        app.library.renameNote("test","新名字")
        app.library.moveNote("test",app.library.create("归档",null))
        assertEquals(saved,app.dao.summary("test").first())
        app.dao.deleteNote("test")
        assertNull(app.dao.summary("test").first())
    }

    @Test fun networkOrQuotaFailureNeverReplacesExistingSummaryOrRetries()=scenario { app,auth,source ->
        val old=RecordingSummary("test",false,"ja","old",SUMMARY_MODEL,"existing")
        app.dao.saveSummary(old)
        val calls=AtomicInteger()
        for(e in listOf(ApiFault(403,"AllocationQuota.FreeTierOnly"),IOException("private"),InvalidSummary())) {
            val service=SummaryService(app) { _,_,_ -> calls.incrementAndGet();throw e }
            assertTrue(service.start("test",source,UiLanguage.Chinese,auth,true))
            val done=withTimeout(5000) { service.state.first { it["test"]?.busy==false } }["test"]!!
            assertFalse(done.diagnostic.contains("private"))
            assertTrue(done.error!=null || done.diagnostic.isNotBlank())
            assertEquals(old,app.dao.summary("test").first())
        }
        assertEquals(3,calls.get())
        app.dao.deleteSummary("test")
        assertNotNull(app.dao.get("test"))
        assertEquals(1,app.dao.range("test",true,0,4000).size)
    }
}
