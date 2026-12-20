package app.kotoba

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.TreeMap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

// Positions are UTF-16 offsets into the original ASR text. The preceding word
// can end before the next word starts, so a cut has two audio timestamps.
private data class Cut(val at:Int, val end:Long, val start:Long)
private const val STOPS = "。！？!?…\n"
private const val CLAUSES = "、，,；;：:"
private const val CLOSERS = "」』）】”’》〉)]"
private fun boundary(text:String,i:Int):Int {
    if(i<=0 || i>=text.length) return 0
    var j=i-1
    while(j>0 && (text[j] in CLOSERS || text[j]==' ')) j--
    return when {
        text[j] in STOPS || (text[j]=='.' && text[i].isWhitespace()) -> 3
        text[j] in CLAUSES -> 2
        text[j].isWhitespace() || text[i-1].isWhitespace() -> 1
        else -> 0
    }
}

private fun canCut(text:String,i:Int):Boolean {
    if(i<=0 || i>=text.length) return false
    val a=text[i-1]
    val b=text[i]
    if (b.isLowSurrogate() || b in STOPS || b in CLAUSES || b in CLOSERS ||
        b=='\u200d' || a=='\u200d' || b=='\ufe0f' || b.category==CharCategory.NON_SPACING_MARK) return false
    if (a.isDigit() && b.isDigit()) return false
    return !(a.code<128 && b.code<128 && a.isLetterOrDigit() && b.isLetterOrDigit())
}

// Match stable characters across the two passes. Keep a bounded traceback
// for insertions and corrections. Identical word streams take the linear path.
internal fun characterMatches(a:String,b:String,near:((Int,Int)->Boolean)?=null):IntArray {
    if(a==b) return IntArray(a.length) { it }
    val found=IntArray(a.length) { -1 }
    if(a.isEmpty() || b.isEmpty() || a.length.toLong()*b.length>6_000_000) return found
    val trace=ByteArray(a.length*b.length)
    val length=IntArray(b.length+1)
    for(i in a.indices) {
        var diagonal=0
        for(j in b.indices) {
            val above=length[j+1]
            if(a[i]==b[j] && (near==null || near(i,j))) {
                length[j+1]=diagonal+1
                trace[i*b.length+j]=1
            } else if(length[j]>above) {
                length[j+1]=length[j]
                trace[i*b.length+j]=2
            }
            diagonal=above
        }
    }
    var i=a.lastIndex
    var j=b.lastIndex
    while(i>=0 && j>=0) {
        when(trace[i*b.length+j].toInt()) {
            1 -> { found[i]=j; i--;j-- }
            2 -> j--
            else -> i--
        }
    }
    return found
}

private fun anchors(source:Slice,ref:List<Slice>,words:Boolean):List<Cut> {
    val text=source.text
    val first=Cut(0,source.start,source.start)
    val last=Cut(text.length,source.end,source.end)
    val timed=ref.filter { it.overlaps(source)>0 && it.start<it.end }
    if(timed.isEmpty()) return listOf(first,last)
    val pos=text.indices.filter { text[it].isLetterOrDigit() }
    val parts=timed.map { stableText(it.text) }
    val map=characterMatches(parts.joinToString(""),stableText(text))
    val cuts=mutableListOf(first)
    fun add(offset:Int,end:Long,start:Long) {
        if(!canCut(text,offset) || offset<=cuts.last().at || end<=cuts.last().start ||
            start<end || start>=source.end) return
        cuts+=Cut(offset,end,start)
    }
    var offset=0
    var prevEnd=source.start
    var prevPos=0
    for((idx,part) in parts.withIndex()) {
        val matched=(offset until offset+part.length).filter { map[it]>=0 }
        offset+=part.length
        if(matched.isEmpty() || matched.size*2<part.length) continue
        val span=timed[idx]
        val begin=pos[map[matched.first()]]
        val finish=pos[map[matched.last()]]+1
        val start=span.start.coerceIn(source.start,source.end)
        val end=span.end.coerceIn(start,source.end)
        if(start<prevEnd-150 || start>=end) continue
        // Recognition can add a complete phrase absent from the live draft.
        if(!words && start-prevEnd>1800 && begin-prevPos>=6 && prevPos>0) {
            val split=(prevPos until begin).firstOrNull { boundary(text,it)>0 && canCut(text,it) }
            add(split ?: prevPos,prevEnd,prevEnd)
        }
        if(words || start-source.start>=700) {
            val cut=if(words) begin else {
                // Resolve minor substitutions at the edge of a sentence.
                (max(1,begin-5)..minOf(text.lastIndex,begin+4))
                    .filter { canCut(text,it) && boundary(text,it)>0 }
                    .minByOrNull { abs(it-begin) } ?: begin
            }
            val left=if(start-prevEnd>1800 && begin-prevPos>=6) start else minOf(prevEnd,start)
            add(cut,left,start)
        }
        prevEnd=end
        prevPos=finish
    }
    cuts+=last
    return cuts
}

private fun longSpan(chars:Int,ms:Long) = chars>72 || ms>12_000L && chars>14

// Use word boundaries when the recognizer supplied them. For historical
// recordings interpolate only inside the two surrounding known timestamps.
private fun subdivide(text:String,base:List<Cut>,words:Boolean):List<Cut> {
    val result=mutableListOf(base.first())
    val limits=if(words) listOf(base.last()) else base.drop(1)
    for(limit in limits) {
        while(true) {
            val left=result.last()
            val chars=limit.at-left.at
            val ms=limit.end-left.start
            if(!longSpan(chars,ms) || ms<1200) break
            val count=max(chars/48.0,ms/8000.0).roundToInt().coerceAtLeast(2)
            val target=max(1000.0,ms.toDouble()/count)
            val candidates=if(words) base.asSequence() else
                (left.at+1 until limit.at).asSequence().filter { canCut(text,it) }.map {
                    val t=left.start+ms*(it-left.at)/chars
                    Cut(it,t,t)
                }
            val pick=candidates.filter {
                it.at-left.at>=3 && limit.at-it.at>=3 && it.end-left.start>=650 &&
                    limit.end-it.start>=650 && it.start-left.start<=target*1.65 &&
                    it.at-left.at<=80 && it.at>left.at && it.at<limit.at
            }.minByOrNull {
                val distance=abs(it.start-left.start-target)/target
                val pause=(it.start-it.end).coerceIn(0L,650L)/1300.0
                distance-boundary(text,it.at)*.20-pause
            } ?: break
            result+=pick
        }
        result+=limit
    }
    return result
}

internal fun polishSegments(source:Slice,words:List<Slice>,live:List<Slice>):List<Slice> {
    if(source.end<=source.start || source.text.isBlank()) return emptyList()
    val marks=anchors(source,words,true)
    val timed=marks.size>2 && marks.zipWithNext().all { (a,b) ->
        b.at-a.at<=72 && b.end-a.start<14_000
    }
    val cuts=if(timed) subdivide(source.text,marks,true)
        else subdivide(source.text,anchors(source,live,false),false)
    val pieces=cuts.zipWithNext { a,b ->
        Slice(a.start,b.end,source.text.substring(a.at,b.at))
    }
    return if(pieces.any { it.text.isBlank() || it.start>=it.end }) listOf(source) else pieces
}

// Older rows have one translation for a whole passage. Map Japanese cuts to
// nearby Chinese punctuation, preserving every character and the raw DB row.
private fun historical(row:Caption,live:List<Caption>):List<Caption> {
    val ja=polishSegments(row.slice(),emptyList(),live.map { it.slice() })
    if(ja.size<2 || row.zh.isBlank()) return listOf(row)
    val zh=row.zh
    val index=TreeMap<Long,Int>()
    val refs=live.filter { it.zh.isNotBlank() }.map { Slice(it.start,it.end,it.zh) }
    for(c in anchors(Slice(row.start,row.end,zh),refs,false)) {
        index[c.start]=c.at
        index[c.end]=c.at
    }
    val result=mutableListOf<Caption>()
    var from=0
    var jaFrom=0
    var first=0
    for(i in ja.indices) {
        val to=if(i==ja.lastIndex) zh.length else {
            val t=ja[i+1].start
            val lo=index.floorEntry(t) ?: return listOf(row)
            val hi=index.ceilingEntry(t) ?: return listOf(row)
            val byTime=if(lo.key==hi.key) lo.value else
                lo.value+((hi.value-lo.value)*(t-lo.key).toDouble()/(hi.key-lo.key)).roundToInt()
            // A repeated phrase can match a later draft sentence, especially
            // when speech was missed. Reject implausible jumps in the translation.
            val sourceEnd=jaFrom+(first..i).sumOf { ja[it].text.length }
            val scale=zh.length.toDouble()/row.ja.length
            val byText=(sourceEnd*scale).roundToInt()
            val expected=(sourceEnd-jaFrom)*scale
            val wanted=if(abs(byTime-byText)>max(5.0,minOf(15.0,expected*.4)))
                byText else (byTime*.7+byText*.3).roundToInt()
            val radius=minOf(18,max(5,((wanted-from)*.50).roundToInt()))
            val sentenceEnd=boundary(row.ja,sourceEnd)==3
            val cut=(max(from+2,wanted-radius)..minOf(zh.length-2,wanted+radius))
                .filter { canCut(zh,it) && boundary(zh,it)>0 }
                .minByOrNull { abs(it-wanted)-boundary(zh,it)*(if(sentenceEnd) 4 else 1) }
            cut ?: (max(from+2,wanted-3)..minOf(zh.length-2,wanted+3))
                .filter { canCut(zh,it) }.minByOrNull { abs(it-wanted) } ?: continue
        }
        val part=zh.substring(from,to)
        if(part.isBlank()) return listOf(row)
        val jaEnd=jaFrom+(first..i).sumOf { ja[it].text.length }
        result+=row.copy(start=ja[first].start,end=ja[i].end,ja=row.ja.substring(jaFrom,jaEnd),zh=part)
        first=i+1
        jaFrom=jaEnd
        from=to
    }
    return result
}

internal fun readableSegments(rows:List<Caption>,live:List<Caption>):List<Caption> {
    var localId=0L
    return rows.flatMap { row ->
        if(!row.polished || !longSpan(row.ja.length,row.end-row.start)) listOf(row)
        else historical(row,live.filter { it.start<row.end && it.end>row.start }).map { it.copy(uid=--localId) }
    }
}

internal suspend fun Store.forReading(id:String,rows:List<Caption>):List<Caption> {
    if(rows.none { it.polished && longSpan(it.ja.length,it.end-it.start) }) return rows
    return withContext(Dispatchers.Default) {
        readableSegments(rows,range(id,false,0,Long.MAX_VALUE))
    }
}
