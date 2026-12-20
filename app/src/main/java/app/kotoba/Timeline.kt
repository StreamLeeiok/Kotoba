package app.kotoba

import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

const val RATE = 16000
const val BYTES_MS = 32
const val REVIEW_MS = 45_000L
const val EDIT_MS = 30_000L
const val EVERY_MS = 10_000L
const val PART_MS = 300_000L
const val OVERLAP = 2_000L
const val STREAM_MODEL = "qwen-audio-3.1-asr-flash-streaming"
const val CLIP_MODEL = "qwen-audio-3.1-asr-flash"
const val QUICK = "qwen-mt-lite"
const val PRECISE = "qwen-mt-plus"

data class Slice(val start: Long, val end: Long, val text: String) {
    fun shifted(offset: Long) = copy(start = start + offset, end = end + offset)
    fun overlaps(other: Slice) = min(end,other.end) - max(start,other.start)
}

fun clock(ms: Long, sub: Boolean = false): String {
    val v = ms.coerceAtLeast(0)
    val s = v / 1000
    return if (sub) String.format(Locale.ROOT, "%02d:%02d:%02d,%03d", s/3600, s/60%60, s%60, v%1000)
    else if (s >= 3600) String.format(Locale.ROOT, "%d:%02d:%02d", s/3600,s/60%60,s%60)
    else String.format(Locale.ROOT,"%02d:%02d",s/60,s%60)
}

data class Window(val until: Long) {
    val from = max(0L, until - REVIEW_MS)
    fun permits(s: Slice, now: Long) =
        s.start >= max(from,now - EDIT_MS) && s.end <= until && s.start < s.end && now >= until
}

fun stableText(s: String) = s.filter { it.isLetterOrDigit() }
fun difference(old: String, fresh: String): IntRange {
    if (fresh == old) return IntRange.EMPTY
    val start = old.commonPrefixWith(fresh).length
    val suffix = old.drop(start).commonSuffixWith(fresh.drop(start)).length
    return start until fresh.length - suffix
}

// A rolling excerpt can cut a sentence in half. Only replace fully aligned groups.
data class Match(val first: Int, val last: Int, val candidate: Slice)
fun align(old: List<Slice>, fresh: List<Slice>, w: Window, now: Long): List<Match> {
    val out = mutableListOf<Match>()
    var used = -1
    for (n in fresh) {
        if (!w.permits(n,now) || stableText(n.text).isEmpty()) continue
        val indexes = old.indices.filter { old[it].overlaps(n) > min(150L,(old[it].end-old[it].start)/3) }
        if (indexes.isEmpty() || indexes.first() <= used) continue
        val a = indexes.first()
        val b = indexes.last()
        if ((a..b).any { !w.permits(old[it],now) }) continue
        val start = old[a].start
        val end = old[b].end
        if (abs(n.start-start)>650 || abs(n.end-end)>650 || n.overlaps(Slice(start,end,""))*4 < max(end-start,n.end-n.start)*3) continue
        if (n.text == old.subList(a,b+1).joinToString("") { it.text }) continue
        out.add(Match(a,b,n))
        used = b
    }
    return out
}

fun sameSpeech(a: Slice, b: Slice): Boolean {
    val shared = a.overlaps(b)
    if (shared <= 0) return false
    return shared * 2 >= min(a.end-a.start,b.end-b.start) ||
        (stableText(a.text)==stableText(b.text) && abs(a.start-b.start)<900)
}

fun validHost(space: String): String {
    if (space.isBlank()) return "dashscope-intl.aliyuncs.com"
    require(Regex("[a-z0-9][a-z0-9-]{0,61}[a-z0-9]").matches(space)) { "工作空间 ID 格式不正确" }
    return "$space.ap-southeast-1.maas.aliyuncs.com"
}

fun costUsd(model: String, input: Long, output: Long): Double {
    val (a,b) = when(model) {
        STREAM_MODEL -> 0.93 to 0.70
        CLIP_MODEL -> 0.15 to 0.47
        QUICK -> 0.12 to 0.36
        PRECISE -> 2.46 to 7.37
        else -> return 0.0
    }
    return (a*input + b*output) / 1_000_000
}
