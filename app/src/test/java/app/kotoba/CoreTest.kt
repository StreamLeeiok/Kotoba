package app.kotoba

import org.junit.Assert.*
import org.junit.Test
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class CoreTest {
    @Test fun speechLanguagesAreConsistentAcrossProtocols() {
        assertEquals("ja>zh",SpeechLanguages().encode())
        assertEquals(24,SpeechLanguage.inputs.size)
        assertEquals(31,SpeechLanguage.entries.size)
        val cases=listOf(
            Triple("ja>zh","Japanese","Chinese"),
            Triple("en>ja","English","Japanese"),
            Triple("en,ja>ko","auto","Korean"),
            Triple("en,ja,zh,ko>fr","auto","French"),
            Triple("auto>zh_tw","auto","Traditional Chinese")
        )
        for((value,from,to) in cases) {
            val pair=SpeechLanguages.decode(value)
            assertEquals(value,pair.encode())
            val stream=JSONObject(task("run-task","id",pair)).getJSONObject("payload")
            for(request in listOf(stream,audioRequest(byteArrayOf(4),"",true,pair),audioRequest(byteArrayOf(4),"",false,pair))) {
                val p=request.getJSONObject("parameters")
                if(value.startsWith("auto>")) assertFalse(p.has("language_hints"))
                else {
                    val hints=p.getJSONArray("language_hints")
                    assertEquals(value.substringBefore(">"),(0 until hints.length()).joinToString(","){hints.getString(it)})
                }
            }
            for(model in listOf(QUICK,PRECISE)) {
                val mt=translationRequest("word",model,pair).getJSONObject("translation_options")
                assertEquals(from,mt.getString("source_lang"))
                assertEquals(to,mt.getString("target_lang"))
            }
        }
        for(value in listOf("ja>ja","en,ja>en","ja,zh>zh_tw","en,en>ja","ja,ko,en,id,fr>zh","zh_tw>ja","auto>auto","auto,ja>en")) {
            assertTrue(value,runCatching { SpeechLanguages.decode(value) }.isFailure)
        }
    }
    val w=Window(750000)
    @Test fun earlyBoundsAndTraffic() {
        assertEquals(0L,Window(14000).from)
        assertEquals(705000L,w.from)
        assertEquals(16120000L,(1L..360).sumOf { t-> val now=t*EVERY_MS;now-Window(now).from })
    }
    @Test fun editingMovesWithRecording() {
        val s=Slice(726000,729000,"化学")
        assertTrue(w.permits(s,756000))
        assertFalse(w.permits(s,756001))
        assertFalse(w.permits(s.copy(start=725999),756000))
        assertFalse(w.permits(s.copy(end=750001),756000))
        assertFalse(w.permits(s,780000))
    }
    @Test fun preventRewritingOldContext() {
        val a=Slice(710000,713000,"科学")
        val b=Slice(732000,737000,"科学")
        val c=b.copy(text="化学")
        assertEquals(listOf(Match(1,1,c)),align(listOf(a,b),listOf(a.copy(text="化学"),c),w,756000))
        assertTrue(align(listOf(b),listOf(c),w,772000).isEmpty())
        assertTrue(align(listOf(b),listOf(c.copy(start=736000)),w,756000).isEmpty())
        assertTrue(align(listOf(b),listOf(b),w,756000).isEmpty())
    }
    @Test fun crossingGroupIsNotOverwritten() {
        val a=Slice(724000,728000,"科学")
        val b=Slice(728000,731000,"の力")
        val c=Slice(724000,731000,"化学の力")
        assertTrue(align(listOf(a,b),listOf(c),w,756000).isEmpty())
        assertEquals(1,align(listOf(a,b),listOf(c),w,750000).size)
    }
    @Test fun wordChangesOnly() {
        assertEquals(3..3,difference("次は「科学」です","次は「化学」です"))
        assertTrue(difference("原文","原文").isEmpty())
    }
    @Test fun twoSegments() {
        val s=Slice(298000,300000,"この建物は")
        val t=Slice(298100,303000,"この建物は明治時代に建てられた。")
        assertTrue(sameSpeech(s,t))
        assertEquals(t.text,joinAtSeam(s,t)?.text)
        assertEquals(303000L,joinAtSeam(s,t)?.end)
        assertFalse(sameSpeech(s,s.copy(start=300000,end=302000)))
    }
    @Test fun wavCrashRecoveryAndRanges() {
        val f=File.createTempFile("kotoba","wav")
        try {
            f.writeBytes(wavHeader(0)+ByteArray(32001){it.toByte()})
            assertEquals(1000L,repair(f))
            assertEquals(32044L,f.length())
            val clip=excerpt(f,100,400)
            assertEquals(9644,clip.size)
            assertEquals(9600,ByteBuffer.wrap(clip,40,4).order(ByteOrder.LITTLE_ENDIAN).int)
            assertEquals(3200.toByte(),clip[44])
            assertTrue(runCatching { excerpt(f,-1,100) }.isFailure)
            assertTrue(runCatching { excerpt(f,0,300001) }.isFailure)
        } finally { f.delete() }
    }
    @Test fun srtAlignment() {
        val txt=textExport("例",listOf(Caption("r",6000,12100,"来週","下周"),Caption("r",12000,18000,"はい","好")),"srt")
        assertTrue(txt.contains("00:00:06,000 --> 00:00:12,000\n来週\n下周\n\n2\n"))
        assertEquals("01:00:01,007",clock(3601007,true))
    }
    @Test fun hostIsRestricted() {
        assertEquals("dashscope-intl.aliyuncs.com",validHost(""))
        assertEquals("llm-abc.ap-southeast-1.maas.aliyuncs.com",validHost("llm-abc"))
        for(v in listOf("http://other.host","foo@bar.com","demo/path","example.com","space?x"))
            assertTrue(runCatching {validHost(v)}.isFailure)
    }
    @Test fun speechContract() {
        val body=JSONObject(task("run-task","id"))
        assertEquals("duplex",body.getJSONObject("header").getString("streaming"))
        val p=body.getJSONObject("payload").getJSONObject("parameters")
        assertEquals("ja",p.getJSONArray("language_hints").getString(0))
        assertEquals(16000,p.getInt("sample_rate"))
        val messages=audioRequest(wavHeader(0),"日".repeat(410),false).getJSONObject("input").getJSONArray("messages")
        assertEquals(390,messages.getJSONObject(0).getJSONArray("content").getJSONObject(0).getString("text").length)
        assertTrue(messages.toString().contains("base64,"))
        assertEquals("Chinese",translationRequest("こんにちは",QUICK).getJSONObject("translation_options").getString("target_lang"))
    }
    @Test fun readServerEvents() {
        val p=ClipParser(2200)
        p.ingest("data:{\"output\":{\"sentence\":{\"text\":\"お\",\"begin_time\":0,\"sentence_end\":false}}}")
        p.ingest("data:{\"output\":{\"sentence\":{\"text\":\"おはよう。\",\"begin_time\":20,\"end_time\":1200,\"sentence_end\":true}}}")
        p.ingest("data:{\"output\":{\"sentence\":{\"text\":\"はい。\",\"begin_time\":1300,\"end_time\":2050,\"sentence_end\":true}},\"usage\":{\"input_tokens\":1000}}")
        assertEquals(listOf(Slice(20,1200,"おはよう。"),Slice(1300,2050,"はい。")),p.finish())
        assertEquals(.00015,p.usd,.00000001)
        assertTrue(runCatching {ClipParser(2100).finish()}.isFailure)
        assertNull(sentence(json("heartbeat" to true,"text" to "a"),2))
    }
    @Test fun safeCloudDiagnostics() {
        val code=serviceCode(json("error" to json("code" to "AllocationQuota.FreeTierOnly","message" to "sensitive")))
        val message=readable(ApiFault(403,code))
        assertTrue(message.contains("免费额度"))
        assertFalse(message.contains("sensitive"))
        val fault=runCatching {
            ClipParser(5440).ingest("""data:{"code":"InvalidParameter","message":"sensitive"}""")
        }.exceptionOrNull()!!
        assertTrue(readable(fault).contains("InvalidParameter"))
        assertFalse(readable(fault).contains("sensitive"))
        assertEquals("",serviceCode(json("code" to "unknown-private-content")))
    }
}
