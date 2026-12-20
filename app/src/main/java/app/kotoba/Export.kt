package app.kotoba

import android.graphics.*
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.text.*
import java.io.*
import java.util.Locale
import kotlin.math.max

val extensions=linkedMapOf("m4a" to "audio/mp4","txt" to "text/plain","md" to "text/markdown",
    "pdf" to "application/pdf","srt" to "application/x-subrip")

fun textExport(title:String,rows:List<Caption>,ext:String):String = buildString {
    val md=ext=="md"
    if(ext!="srt") appendLine((if(md) "# " else "")+title).appendLine()
    rows.forEachIndexed { i,c ->
        if(ext=="srt") {
            appendLine(i+1)
            val end=rows.getOrNull(i+1)?.let { minOf(it.start,c.end) } ?: c.end
            appendLine(clock(c.start,true)+" --> "+clock(max(c.start+1,end),true))
        } else {
            if(md) append("**")
            append(clock(c.start))
            if(md) append("**  ")
            appendLine()
        }
        appendLine(c.ja.replace('\n',' ')+(if(md) "  " else ""))
        if(c.zh.isNotBlank()) appendLine(c.zh.replace('\n',' '))
        appendLine()
    }
}

suspend fun export(app:App,uri:Uri,note:Note,polished:Boolean,ext:String) {
    val rows=if(ext=="m4a") emptyList() else
        app.dao.forReading(note.id,app.dao.range(note.id,polished,0,Long.MAX_VALUE))
    val title=note.title+" · "+UiText(app)(if(polished) R.string.final_version else R.string.live_version)
    val dest=app.contentResolver.openOutputStream(uri,"wt") ?: throw IOException()
    dest.use { file ->
        when(ext) {
            "m4a" -> {
                val tmp=File.createTempFile("kotoba",".m4a",app.cacheDir)
                try { encodeM4a(app.sound(note.id),tmp);tmp.inputStream().use { it.copyTo(file) } }
                finally { tmp.delete() }
            }
            "pdf" -> pdf(app,title,rows,file,note.languages)
            else -> file.write(textExport(title,rows,ext).toByteArray(Charsets.UTF_8))
        }
    }
}

private fun pdf(app:App,title:String,rows:List<Caption>,out:OutputStream,languages:SpeechLanguages) {
    val doc=PdfDocument()
    try {
        var page:PdfDocument.Page?=null
        var n=0;var y=0f
        val txt=TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color=Color.rgb(53,40,30) }
        val jp=app.resources.getFont(R.font.noto_serif_jp)
        fun turn() {
            page?.let {doc.finishPage(it)}
            val p=doc.startPage(PdfDocument.PageInfo.Builder(595,842,++n).create())
            page=p;y=76f
            val head=TextPaint(Paint.ANTI_ALIAS_FLAG).apply {textSize=13f;color=Color.rgb(137,64,38)}
            p.canvas.drawText(TextUtils.ellipsize(title,head,447f,TextUtils.TruncateAt.END).toString(),42f,42f,head)
            p.canvas.drawText(n.toString(),523f,42f,head)
            p.canvas.drawLine(42f,54f,553f,54f,head)
        }
        fun write(text:String,ja:Boolean) {
            val language=if(ja) languages.sources.singleOrNull() else languages.target
            txt.typeface=if(language==SpeechLanguage.Japanese) jp else Typeface.DEFAULT
            txt.textLocale=language?.locale ?: Locale.getDefault()
            txt.textSize=if(ja) 14f else 13f
            val layout=StaticLayout.Builder.obtain(text,0,text.length,txt,509)
                .setIncludePad(false).setLineSpacing(4f,1f).build()
            for(i in 0 until layout.lineCount) {
                if(y>783) turn()
                val line=text.substring(layout.getLineStart(i),layout.getLineEnd(i)).trimEnd()
                page!!.canvas.drawText(line,42f,y,txt)
                y+=22f
            }
        }
        turn()
        rows.forEach { c ->
            if(y>711) turn()
            txt.textSize=10f
            page!!.canvas.drawText(clock(c.start),42f,y,txt)
            y+=20f
            write(c.ja,true)
            if(c.zh.isNotBlank()) write(c.zh,false)
            y+=12f
        }
        doc.finishPage(page!!);doc.writeTo(out)
    } finally {
        doc.close()
    }
}
