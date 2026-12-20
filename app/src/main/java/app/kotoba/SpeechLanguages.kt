package app.kotoba

import android.content.Context
import androidx.core.content.edit
import androidx.room.TypeConverter
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import java.util.Locale

// Both MT models support these targets. Only offer sources that are also
// supported by BOTH the live WebSocket and the HTTP recognition model.
enum class SpeechLanguage(val code: String, val mt: String, val spoken: Boolean = true) {
    Japanese("ja", "Japanese"), English("en", "English"), Chinese("zh", "Chinese"),
    Korean("ko", "Korean"), Traditional("zh_tw", "Traditional Chinese", false),
    French("fr", "French"), German("de", "German"), Spanish("es", "Spanish"),
    Italian("it", "Italian"), Portuguese("pt", "Portuguese"), Russian("ru", "Russian"),
    Vietnamese("vi", "Vietnamese"), Thai("th", "Thai"), Indonesian("id", "Indonesian"),
    Malay("ms", "Malay"), Tagalog("tl", "Tagalog"), Hindi("hi", "Hindi"),
    Arabic("ar", "Arabic"), Dutch("nl", "Dutch"), Swedish("sv", "Swedish"),
    Danish("da", "Danish"), Finnish("fi", "Finnish"), Polish("pl", "Polish"),
    Czech("cs", "Czech"), Hungarian("hu", "Hungarian"), Turkish("tr", "Turkish", false),
    Hebrew("he", "Hebrew", false), Urdu("ur", "Urdu", false), Bengali("bn", "Bengali", false),
    Khmer("km", "Khmer", false), Persian("fa", "fa", false);

    val locale: Locale get() = when (this) {
        Chinese -> Locale.SIMPLIFIED_CHINESE
        Traditional -> Locale.TRADITIONAL_CHINESE
        else -> Locale.forLanguageTag(code)
    }
    val mark: String get() = when (this) {
        Japanese -> "あ"
        Chinese -> "中"
        Traditional -> "繁"
        Korean -> "한"
        else -> code.uppercase(Locale.ROOT)
    }

    internal fun label(s: UiText): String = when (this) {
        Traditional -> s(R.string.traditional_chinese)
        else -> locale.getDisplayLanguage(s.language.locale)
    }

    fun allowedFor(sources: List<SpeechLanguage>): Boolean =
        this !in sources && !(this == Traditional && Chinese in sources)

    companion object {
        val inputs = entries.filter { it.spoken }
        internal fun fromCode(code: String) = entries.first { it.code == code }
    }
}

// An empty source list selects automatic detection. Once capture starts, all
// stages use the same immutable value, including work resumed after a restart.
data class SpeechLanguages(
    val sources: List<SpeechLanguage> = listOf(SpeechLanguage.Japanese),
    val target: SpeechLanguage = SpeechLanguage.Chinese
) {
    init {
        require(sources.size <= LIMIT && sources.distinct().size == sources.size)
        require(sources.all { it.spoken } && target.allowedFor(sources))
    }

    val mtSource get() = sources.singleOrNull()?.mt ?: "auto"
    fun encode() = sources.joinToString(",") { it.code }.ifEmpty { "auto" } + ">" + target.code
    fun save(context: Context) {
        context.getSharedPreferences("options", 0).edit { putString(KEY, encode()) }
    }

    companion object {
        const val LIMIT = 4
        private const val KEY = "speechLanguages"
        fun decode(value: String): SpeechLanguages {
            val parts = value.split('>')
            require(parts.size == 2)
            val sources = if (parts[0] == "auto") emptyList()
                else parts[0].split(',').map { SpeechLanguage.fromCode(it) }
            return SpeechLanguages(sources, SpeechLanguage.fromCode(parts[1]))
        }
        fun load(context: Context) = runCatching {
            context.getSharedPreferences("options", 0).getString(KEY, null)?.let { decode(it) }
        }.getOrNull() ?: SpeechLanguages()
    }
}

class LanguageConverter {
    @TypeConverter fun encode(pair: SpeechLanguages) = pair.encode()
    @TypeConverter fun decode(value: String) = SpeechLanguages.decode(value)
}

val LANGUAGE_MIGRATION = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE Note ADD COLUMN languages TEXT NOT NULL DEFAULT 'ja>zh'")
    }
}

internal fun UiText.sourceNames(sources: List<SpeechLanguage>): String =
    sources.joinToString(" + ") { it.label(this) }.ifEmpty { this(R.string.auto_language) }

internal fun UiText.direction(pair: SpeechLanguages) =
    sourceNames(pair.sources) + " → " + pair.target.label(this)

internal fun UiText.originalHeading(pair: SpeechLanguages) =
    pair.sources.singleOrNull()?.let { this(R.string.source_heading, it.label(this)) }
        ?: this(R.string.original_text)
