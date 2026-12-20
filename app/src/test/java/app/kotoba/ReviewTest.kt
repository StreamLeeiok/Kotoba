package app.kotoba

import org.junit.Assert.*
import org.junit.Test

class ReviewTest {
    private val w=Window(50_000)
    private val before="こうな反抗する時"
    private val after="ハンコ押す時"
    private fun revise(old:List<Slice>,fresh:List<Slice>,draft:Int=-1,now:Long=52_000)=
        planReview(old,fresh,w,now,draft).edits

    @Test fun ongoingLongSentenceAcceptsSmallerInteriorPhrase() {
        val prefix="今日は申請書の書き方と手続きについて詳しく説明していきます。まず最初に名前を書きます。"
        val suffix="その次に日付と住所を記入してください。"
        val left="こちらの書類に、"
        val right="には注意してください。"
        val live=Slice(32450,46490,prefix+left+before+right+suffix)
        val clip=Slice(38840,44920,left+after+right)
        assertTrue(align(listOf(live),listOf(clip),w,52000).isEmpty())
        val expected=Revision(0,0,prefix+left+after+right+suffix)
        assertEquals(listOf(expected),revise(listOf(live),listOf(clip),0))
        assertEquals(listOf(expected),revise(listOf(live),listOf(clip)))
    }

    @Test fun splitAndMergedResultsKeepUnchangedRowsAndPunctuation() {
        val a=Slice(31000,34200,"まず、書類を出します。")
        val b=Slice(34200,38200,"次は、"+before+"の話です。")
        val c=Slice(38200,40400,"ここは注意してください。")
        val corrected=b.text.replace(before,after)
        val expected=listOf(Revision(1,1,corrected))
        val old=listOf(a,b,c)
        assertEquals(expected,revise(old,listOf(Slice(31100,40300,a.text+corrected+c.text))))
        assertEquals(expected,revise(old,listOf(
            Slice(31000,35600,a.text+"次は、ハンコ"),Slice(35600,37500,"押す時の話です。"),c)))
        val exact=planReview(old,listOf(Slice(31000,40400,a.text+b.text+c.text)),w,52000)
        assertTrue(exact.edits.isEmpty())
        assertEquals(listOf(0,1,2),exact.confirmed)
    }

    @Test fun ambiguousEdgesLongSilenceAndExpiredTextAreProtected() {
        val part=Slice(32000,42000,"まだ準備が必要です。次の書類に反抗する時には注意してください。続けましょう。")
        assertTrue(revise(listOf(part),listOf(Slice(36000,40000,"ハンコ押す時"))).isEmpty())
        assertTrue(revise(listOf(part),listOf(Slice(41000,47000,"書類にハンコ押す時には注意"))).isEmpty())
        val exact=part.copy(text=part.text.replace("反抗する","ハンコ押す"))
        assertTrue(revise(listOf(part),listOf(exact),0,62001).isEmpty())
        val split=listOf(Slice(32000,34400,"まだ準備が必要です。次の書類に"),
            Slice(39600,42000,"ハンコ押す時には注意してください。続けましょう。"))
        assertTrue(revise(listOf(part),split).isEmpty())
        assertTrue(revise(listOf(part),listOf(part.copy(text=part.text.dropLast(10)))).isEmpty())
    }

    @Test fun changesCanSpanTwoSavedRowsAndNeverSwallowADraft() {
        val first=Slice(29000,32000,"この書類にこうな反抗")
        val second=Slice(32100,36000,"する時には確認します。")
        val merged=Slice(29100,35900,"この書類にハンコ押す時には確認します。")
        assertEquals(listOf(Revision(0,1,merged.text)),revise(listOf(first,second),listOf(merged)))
        assertTrue(revise(listOf(first,second),listOf(merged),1).isEmpty())
    }

    @Test fun repeatedPhrasesDoNotAffectAnotherUtterance() {
        val early=Slice(23400,26600,"紙に反抗する時です。")
        val late=early.shifted(18000)
        val clip=late.copy(text="紙にハンコ押す時です。")
        assertEquals(listOf(Revision(1,1,clip.text)),revise(listOf(early,late),listOf(clip)))
    }

    @Test fun isolatedShortPhraseWithNoSharedAnchorsCanBeResegmented() {
        val live=Slice(32450,36000,before)
        val split=listOf(Slice(32500,34000,"ハンコ"),Slice(34000,35900,"押す時"))
        assertEquals(listOf(Revision(0,0,after)),revise(listOf(live),split,0))
        assertTrue(revise(listOf(live),split.take(1),0).isEmpty())
        val rows=listOf(live.copy(end=34000,text="こうな反抗"),live.copy(start=34000,text="する時"))
        assertEquals(listOf(Revision(0,1,after)),revise(rows,listOf(live.copy(text=after))))
        assertTrue(revise(rows,listOf(live.copy(text=after)),1).isEmpty())
    }

    @Test fun shiftingOneCharacterInRapidSpeechNeverMovesMatchingWords() {
        val live=listOf(Slice(29000,30000,"これは"),Slice(30000,31200,"問題についてです"),
            Slice(31200,32500,"からです。"))
        val fresh=listOf(Slice(29000,30120,"これは問"),Slice(30120,31320,"題についてですか"),
            Slice(31320,32500,"らです。"))
        assertTrue(revise(live,fresh).isEmpty())
        // A separate correction elsewhere must not invalidate the exact match.
        val extra=Slice(36000,39000,"科学")
        assertEquals(listOf(Revision(3,3,"化学")),revise(live+extra,fresh+extra.copy(text="化学")))
    }

    @Test fun replayPreservesNewWordsAndDoesNotReapplyToChangedEvidence() {
        val source="ここで"+before+"には注意。"
        val fixed=source.replace(before,after)
        assertEquals(fixed+"次に",replayRevision(source,fixed,source+"次に"))
        assertEquals("ここで、"+after+"には確認",replayRevision(source,fixed,"ここで、"+before+"には確認"))
        assertNull(replayRevision(source,fixed,"ここで写真を撮る時には注意。"))
        assertNull(replayRevision(source,fixed,fixed))
    }
}
