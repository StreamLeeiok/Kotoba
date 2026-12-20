package app.kotoba

import android.content.Context
import android.content.res.Configuration
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.core.content.edit
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal enum class UiLanguage(val tag:String,val nativeName:String) {
    Chinese("zh-CN","简体中文"), English("en","English"), Japanese("ja","日本語");

    val locale:Locale=Locale.forLanguageTag(tag)
    fun save(context:Context) {
        context.getSharedPreferences("options",0).edit { putString("uiLanguage",tag) }
    }

    companion object {
        fun load(context:Context):UiLanguage {
            val tag=context.getSharedPreferences("options",0).getString("uiLanguage",null)
            return entries.firstOrNull { it.tag==tag } ?: Chinese
        }
    }
}

// UI-only configuration. Do not change Locale.getDefault(), ASR languages,
// transcript typography or the locale used by wire formats and subtitles.
internal val LocalStrings=staticCompositionLocalOf<UiText> { error("UI language not provided") }

internal class UiText(private val app:Context,val language:UiLanguage=UiLanguage.load(app)) {
    private fun resourcesFor(choice:UiLanguage)=app.createConfigurationContext(
        Configuration().apply { setLocale(choice.locale) }
    ).resources
    private val resources=resourcesFor(language)
    operator fun invoke(@StringRes id:Int,vararg args:Any):String =
        if(args.isEmpty()) resources.getString(id) else resources.getString(id,*args)
    fun count(@PluralsRes id:Int,n:Int)=resources.getQuantityString(id,n,n)
    fun date(ms:Long,@StringRes pattern:Int=R.string.note_date)=
        SimpleDateFormat(invoke(pattern),language.locale).format(Date(ms))

    // The DB and background jobs share Chinese diagnostic strings, including old
    // recordings. Localize only known status fields, preserving times and API codes.
    private val messages by lazy {
        val source=resourcesFor(UiLanguage.Chinese)
        val ids=intArrayOf(
            R.string.free_quota,R.string.check_access,R.string.rate_limit,
            R.string.rejected,R.string.check_model,R.string.audio_large,
            R.string.cloud_down,R.string.cloud_event,R.string.io_failure,
            R.string.permissions,R.string.processing_error,R.string.original_key,
            R.string.polish,R.string.saved_progress,R.string.final_translation,
            R.string.final_transcription,R.string.missing_final,R.string.recover_live,
            R.string.missing_live,R.string.foreground_mic,R.string.write_error,
            R.string.mic_error,R.string.save_interrupted,R.string.review_delayed,
            R.string.caught_up,R.string.catching_up,R.string.mic_cut,
            R.string.mic_missing,R.string.mic_busy,R.string.mic_back,
            R.string.saving,R.string.connecting,R.string.recovered_audio,
            R.string.unrecoverable,R.string.access_error,R.string.kept,
            R.string.local_recording,R.string.reconnect,R.string.translation_pending,
            R.string.live
        )
        ids.associate { source.getString(it) to resources.getString(it) }
    }

    fun status(raw:String):String {
        if(raw.isBlank() || language==UiLanguage.Chinese) return raw
        messages[raw]?.let { return it }
        val time=raw.substringBefore(' ')
        val prefix=if(time.contains(':') && time.all { it.isDigit() || it==':' }) "$time " else ""
        val body=raw.removePrefix(prefix)
        val result=body.substringBefore('（').split(" · ").joinToString(" · ") { messages[it] ?: it }
        if('（' !in body) return prefix+result
        val details=body.substringAfter('（').removeSuffix("）").split(" · ").joinToString(" · ") { messages[it] ?: it }
        return prefix+result+if(language==UiLanguage.English) " ($details)" else "（$details）"
    }
}
