package app.kotoba

import org.junit.Assert.*
import org.junit.Test

class SegmentationTest {
    private val ja=listOf("次の会議は金曜日に開きます。","開始時刻は午前十時です。","会場は駅前のビルに変わりました。","資料は明日中に共有します。")
    private val zh=listOf("下次会议在周五举行。","上午十点开始。","地点改到了车站前的大楼。","资料明天之内共享。")
    private val old=Caption("j",1000,35500,ja.joinToString(""),zh.joinToString(""),true,uid=120)
    private val spans=ja.indices.map { i ->
        Caption("j",i*9000L+1000,i*9000L+8500,ja[i],zh[i],uid=i+1L)
    }

    @Test fun legacyBilingualRowsPreserveTextTimesAndKeys() {
        val draft=spans.mapIndexed { i,c -> if(i==1) c.copy(ja=c.ja.replace("十","九")) else c }
        val rows=readableSegments(listOf(old),draft)
        assertEquals(ja,rows.map { it.ja })
        assertEquals(zh,rows.map { it.zh })
        assertEquals(spans.map { it.start },rows.map { it.start })
        assertEquals(spans.map { it.end },rows.map { it.end })
        assertEquals(rows.size,rows.distinctBy { it.uid }.size)
        assertEquals(draft,readableSegments(draft,emptyList()))
        val output=textExport("sample",rows,"srt")
        assertTrue(output.contains("00:00:10,000 --> 00:00:17,500"))
        assertTrue(output.contains(ja[1]+"\n"+zh[1]))
    }

    @Test fun restoredSpeechAndDifferentPunctuationAreNotLost() {
        val draft=spans.filterIndexed { i,_ -> i!=2 }
        val row=old.copy(zh=old.zh.replace("。","，"))
        val rows=readableSegments(listOf(row),draft)
        assertEquals(row.ja,rows.joinToString("") { it.ja })
        assertEquals(row.zh,rows.joinToString("") { it.zh })
        assertTrue(rows.any { it.ja==ja[2] && it.zh==zh[2].replace("。","，") })
        assertTrue(rows.all { it.ja.isNotBlank() && it.zh.isNotBlank() && it.start<it.end })
        assertTrue(rows.zipWithNext().all { (a,b) -> a.end<=b.start })
    }

    @Test fun wordTimesAreUsedBeforeTranslation() {
        val words=spans.map { json("text" to it.ja.dropLast(1),"punctuation" to "。",
            "begin_time" to it.start,"end_time" to it.end,"fixed" to true) }
        val event=json("output" to json("sentence" to json("text" to old.ja,
            "begin_time" to old.start,"end_time" to old.end,"sentence_end" to true,"words" to arr(*words.toTypedArray()))))
        val parser=ClipParser(40000,emptyList())
        repeat(2) { parser.ingest("data:"+event) }
        assertEquals(spans.map { it.slice() },parser.finish())
        val review=ClipParser(40000)
        review.ingest(event.toString())
        assertEquals(listOf(old.slice()),review.finish())
    }

    @Test fun noWordTimingOrPunctuationStillProducesValidCues() {
        val src=Slice(4000,64000,"これは字幕です🎧次の発言です".repeat(20))
        val out=polishSegments(src,emptyList(),emptyList())
        assertTrue(out.size>=5)
        assertTrue(out.none { it.text.first().isLowSurrogate() || it.text.last().isHighSurrogate() })
        assertEquals(src.text,out.joinToString("") { it.text })
        assertEquals(src.start,out.first().start)
        assertEquals(src.end,out.last().end)
        assertTrue(out.zipWithNext().all { (a,b) -> a.end==b.start && b.end>b.start })
        val short=Slice(15,1200,"はい。")
        assertEquals(listOf(short),polishSegments(short,emptyList(),emptyList()))
    }

    @Test fun longBilingualPassageKeepsWholeTextAndMonotonicTimes() {
        val draft=spans.mapIndexed { i,c ->
            c.copy(start=5300L+i*15000L,end=20300L+i*15000L,ja=c.ja.repeat(3),zh=c.zh.repeat(3))
        }
        val passage=old.copy(start=5300L,end=65300L,ja=draft.joinToString("") { it.ja },
            zh=draft.joinToString("") { it.zh })
        val segments=readableSegments(listOf(passage),draft.filterIndexed { i,_ -> i!=2 })
        assertTrue(segments.size>=5)
        assertEquals(passage.ja,segments.joinToString("") { it.ja })
        assertEquals(passage.zh,segments.joinToString("") { it.zh })
        assertEquals(passage.start,segments.first().start)
        assertEquals(passage.end,segments.last().end)
        assertTrue(segments.all { it.ja.endsWith('。') && it.zh.endsWith('。') })
        assertTrue(segments.zipWithNext().all { (a,b) -> a.end<=b.start })
    }
}
