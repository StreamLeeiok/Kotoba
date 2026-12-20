package app.kotoba

import kotlin.math.abs

// Keep the recognizer's last hypothesis separate from the text being displayed.
// Only carry a revision forward while its source prefix is still identifiable.
data class DraftRevision(val raw:String,val oldJa:String,val oldZh:String,val changed:Long)

internal fun replayRevision(before:String,after:String,incoming:String):String? {
    if(before==incoming) return after
    if(incoming.startsWith(before)) return after+incoming.drop(before.length)
    val a=stableText(before)
    val b=stableText(after)
    if(a==b) return null
    val prefix=a.commonPrefixWith(b).length
    val suffix=a.drop(prefix).commonSuffixWith(b.drop(prefix)).length
    val end=a.length-suffix
    // The live ASR often revises punctuation or rephrases the unfinished tail.
    // Demand unchanged evidence up to the edit plus a little right context.
    if(!stableText(incoming).startsWith(a.take(end+minOf(2,suffix)))) return null
    val pos=incoming.indices.filter { incoming[it].isLetterOrDigit() }
    val fixed=after.indices.filter { after[it].isLetterOrDigit() }
    if(end==prefix && suffix==0) return null
    val from=pos.getOrNull(prefix) ?: incoming.length
    val to=if(end>prefix) pos[end-1]+1 else from
    val replacement=if(b.length-suffix>prefix)
        after.substring(fixed[prefix],fixed[b.length-suffix-1]+1) else ""
    return incoming.replaceRange(from,to,replacement)
}

internal data class Revision(val first:Int,val last:Int,val text:String)
internal data class ReviewPlan(val edits:List<Revision>,val confirmed:List<Int>)

// The two recognizers can disagree on every sentence boundary. Align the
// characters of the excerpt, retaining offsets into the original punctuation.
private class Transcript(val rows:List<Slice>) {
    val text=rows.joinToString("") { it.text }
    val offsets=text.indices.filter { text[it].isLetterOrDigit() }
    val letters=stableText(text)
    val row=IntArray(letters.length)
    val time=LongArray(letters.length)
    val starts=IntArray(rows.size+1)
    init {
        var i=0
        rows.forEachIndexed { index,s ->
            starts[index+1]=starts[index]+s.text.length
            val n=stableText(s.text).length
            repeat(n) { j ->
                row[i]=index
                time[i++]=s.start+(s.end-s.start)*(2*j+1)/(2*n)
            }
        }
    }
    fun span(from:Int,to:Int)=if(from==to) "" else text.substring(offsets[from],offsets[to-1]+1)
}

private data class Run(val a:Int,val b:Int,val length:Int)
private data class Change(val from:Int,val to:Int,val replacement:String,val first:Int,val last:Int)

// A short utterance can be completely different in the second pass. If the
// complete audio interval agrees, tolerate a split on either side of the match.
private fun wholePhrases(old:List<Slice>,fresh:List<Slice>,w:Window,now:Long):List<Match> {
    val whole=align(old,fresh,w,now).toMutableList()
    for((i,s) in old.withIndex()) {
        if(!w.permits(s,now) || stableText(s.text).length>24) continue
        val parts=fresh.filter { it.overlaps(s)>150 }
        if(parts.size !in 2..4 || parts.zipWithNext().any { (a,b) -> b.start-a.end !in -100L..700L }) continue
        val joined=Slice(parts.first().start,parts.last().end,parts.joinToString("") { it.text })
        if(!w.permits(joined,now) || abs(joined.start-s.start)>450 || abs(joined.end-s.end)>450) continue
        if(joined.overlaps(s)*4<maxOf(joined.end-joined.start,s.end-s.start)*3) continue
        if(old.count { it.overlaps(joined)>150 }==1) whole+=Match(i,i,joined)
    }
    return whole
}

internal fun planReview(old:List<Slice>,fresh:List<Slice>,w:Window,now:Long,draft:Int=-1):ReviewPlan {
    val a=Transcript(old)
    val b=Transcript(fresh)
    if(a.letters.isEmpty() || b.letters.isEmpty()) return ReviewPlan(emptyList(),emptyList())
    // Approximate positions only disambiguate repeats. Eligibility always uses
    // the original audio intervals, never a character-count estimate.
    val map=characterMatches(a.letters,b.letters) { i,j -> abs(a.time[i]-b.time[j])<=3500 }
    val runs=mutableListOf<Run>()
    var i=0
    while(i<map.size) {
        val start=i++
        if(map[start]<0) continue
        while(i<map.size && map[i]==map[i-1]+1) i++
        if(i-start>=2) runs+=Run(start,map[start],i-start)
    }
    val changes=mutableListOf<Change>()
    val confirmed=mutableListOf<Int>()
    fun allowed(index:Int)=w.permits(old[index],now)
    fun continuous(t:Transcript,lo:Int,hi:Int):Boolean =
        (t.row[lo] until t.row[hi]).all { t.rows[it+1].start-t.rows[it].end<=1200 }

    for(k in 0..runs.size) {
        val left=runs.getOrNull(k-1)
        val right=runs.getOrNull(k)
        if(left==null && right==null) break
        val x=if(left==null) 0 else left.a+left.length
        val y=if(left==null) 0 else left.b+left.length
        val u=right?.a ?: a.letters.length
        val v=right?.b ?: b.letters.length
        if(x==u && y==v) continue
        if(maxOf(u-x,v-y)>24) continue
        // At a cut edge there is only one textual anchor. Require the same
        // audio edge and never infer a missing prefix/suffix from silence.
        if(left==null || right==null) {
            if(x==u || y==v || abs((u-x)-(v-y))>6) continue
            if(left==null && abs(old.first().start-fresh.first().start)>500) continue
            if(right==null && abs(old.last().end-fresh.last().end)>500) continue
            if((left ?: right!!).length<3) continue
        }
        val lo=(x-1).coerceAtLeast(0)
        val hi=u.coerceAtMost(a.letters.lastIndex)
        val p=(y-1).coerceAtLeast(0)
        val q=v.coerceAtMost(b.letters.lastIndex)
        if(!continuous(a,lo,hi) || !continuous(b,p,q)) continue
        if(abs(a.time[lo]-b.time[p])>3000 || abs(a.time[hi]-b.time[q])>3000) continue
        val first=a.row[x]
        val last=a.row[maxOf(x,u-1)]
        if(!(first..last).all(::allowed)) continue
        // Never join a mutable draft to a persisted row. A later pass can
        // resolve a word which itself straddles that still-moving boundary.
        if(first!=last && (last==draft || last-first>1)) continue
        val from=a.offsets[x]
        val to=if(u>x) a.offsets[u-1]+1 else from
        val replacement=b.span(y,v)
        if(stableText(replacement)==a.letters.substring(x,u)) continue
        if(y==v && (u-x>6 || first!=last)) continue
        changes+=Change(from,to,replacement,first,last)
    }

    val edits=mutableListOf<Revision>()
    for(c in changes) {
        if(c.first<=(edits.lastOrNull()?.last ?: -1)) continue
        val group=mutableListOf(c)
        for(other in changes) if(other.from>c.from && other.first<=group.last().last) group+=other
        val last=group.last().last
        val start=a.starts[c.first]
        var text=a.text.substring(start,a.starts[last+1])
        for(change in group.asReversed()) {
            text=text.replaceRange(change.from-start,change.to-start,change.replacement)
        }
        if(stableText(text).isNotEmpty()) edits+=Revision(c.first,last,text)
    }

    // A time boundary may move by a word even when the content is already
    // correct. Never use the time-only fallback over a continuous text match.
    for(index in old.indices) {
        if(!allowed(index) || edits.any { index in it.first..it.last }) continue
        val indices=map.indices.filter { a.row[it]==index }
        if(indices.isEmpty() || map[indices.first()]<0) continue
        val contiguous=indices.withIndex().all { (n,j) ->
            map[j]==map[indices.first()]+n && abs(a.time[j]-b.time[map[j]])<=3500
        }
        if(contiguous) confirmed+=index
    }
    if(a.letters==b.letters) return ReviewPlan(emptyList(),confirmed.filter { it!=draft })

    for(m in wholePhrases(old,fresh,w,now)) {
        if(confirmed.any { it in m.first..m.last } || edits.any { it.first<=m.last && it.last>=m.first }) continue
        if(m.last!=m.first) {
            if(m.last==draft || m.last-m.first>1 || old[m.last].start-old[m.first].end>700) continue
        }
        val src=stableText((m.first..m.last).joinToString("") { old[it].text })
        val dst=stableText(m.candidate.text)
        if(src==dst || src.isEmpty() || maxOf(src.length,dst.length)>24) continue
        if(minOf(src.length,dst.length)*2<maxOf(src.length,dst.length)) continue
        if(src.startsWith(dst) || dst.startsWith(src) || src.endsWith(dst) || dst.endsWith(src)) continue
        val interval=Slice(old[m.first].start,old[m.last].end,"")
        val cut=fresh.any { piece ->
            piece.overlaps(interval)>150 && (piece.start<m.candidate.start || piece.end>m.candidate.end)
        }
        if(cut) continue
        edits+=Revision(m.first,m.last,m.candidate.text)
    }
    return ReviewPlan(edits.sortedByDescending { it.last },confirmed.filter { it!=draft })
}
