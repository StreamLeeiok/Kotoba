package app.kotoba

import android.content.ClipData
import android.content.ClipboardManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal enum class CaptionCopy(val label: Int) {
    Original(R.string.copy_original),
    Translation(R.string.copy_translation),
    Both(R.string.copy_both)
}

internal fun List<Caption>.copyText(mode: CaptionCopy): String =
    sortedBy { it.start }.mapNotNull { row ->
        val ja = row.ja.trim()
        val zh = row.zh.trim()
        when (mode) {
            CaptionCopy.Original -> ja
            CaptionCopy.Translation -> zh
            CaptionCopy.Both -> listOf(ja, zh).filter { it.isNotEmpty() }.joinToString("\n")
        }.takeIf { it.isNotEmpty() }
    }.joinToString(if (mode == CaptionCopy.Both) "\n\n" else "\n")

// Live revisions can split a row, replace its ID or change its translation.
// Keep the displayed rows and the clipboard source identical throughout a selection.
@Stable
internal class CaptionSelection {
    var snapshot by mutableStateOf<List<Caption>?>(null)
        private set
    var ids by mutableStateOf(emptySet<Long>())
        private set
    val active get() = snapshot != null

    fun toggle(rows: List<Caption>, id: Long) {
        if (!active) snapshot = rows.toList()
        ids = if (id in ids) ids - id else ids + id
        if (ids.isEmpty()) clear()
    }

    fun selectAll() {
        ids = snapshot.orEmpty().mapTo(mutableSetOf()) { it.uid }
    }

    fun clear() {
        ids = emptySet()
        snapshot = null
    }
}

// These are decorative language marks. The localized row label is the accessible name.
@Composable
private fun CopyMark(mode: CaptionCopy, enabled: Boolean, languages: SpeechLanguages) {
    val both = mode == CaptionCopy.Both
    val side = if (both) 21.dp else 32.dp
    val glyph = with(LocalDensity.current) { (if (both) 13.dp else 19.dp).toSp() }
    val shape = RoundedCornerShape(if (both) 6.dp else 9.dp)
    Box(Modifier.size(36.dp).clearAndSetSemantics {}.alpha(if (enabled) 1f else .4f)) {
        if (mode != CaptionCopy.Translation) {
            Box(Modifier.align(if (both) Alignment.TopStart else Alignment.Center)
                .size(side).background(if (both) Gold else Margin, shape), contentAlignment = Alignment.Center) {
                val source = languages.sources.singleOrNull()
                val mark = source?.mark ?: "文"
                Text(mark, fontFamily = if (source == SpeechLanguage.Japanese) Mincho else Sans,
                    color = Sepia, fontSize = if (mark.length > 1) glyph * .72f else glyph, lineHeight = glyph)
            }
        }
        if (mode != CaptionCopy.Original) {
            Box(Modifier.align(if (both) Alignment.BottomEnd else Alignment.Center)
                .size(side).background(if (both) Sepia else Margin, shape), contentAlignment = Alignment.Center) {
                val mark = languages.target.mark
                Text(mark, fontFamily = if (languages.target == SpeechLanguage.Japanese) Mincho else Sans,
                    color = if (both) Paper else Sepia, fontWeight = FontWeight.Medium,
                    fontSize = if (mark.length > 1) glyph * .72f else glyph, lineHeight = glyph)
            }
        }
    }
}

@Composable
internal fun SelectionToolbar(selection: CaptionSelection, languages: SpeechLanguages, live: Boolean, modifier: Modifier = Modifier) {
    val s = LocalStrings.current
    val context = LocalContext.current
    var expanded by remember { mutableStateOf(false) }
    BackHandler { selection.clear() }
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = selection::clear) {
            Icon(Icons.Default.Close, s(R.string.exit_selection))
        }
        Column(Modifier.weight(1f)) {
            Text(s(R.string.selected_captions, selection.ids.size), fontWeight = FontWeight.SemiBold,
                color = Brown, fontSize = 17.sp)
            if (live) Text(s(R.string.selection_live), color = Muted, fontSize = 12.sp)
        }
        TextButton(onClick = selection::selectAll, enabled = selection.ids.size < selection.snapshot.orEmpty().size) {
            Text(s(R.string.select_all_captions))
        }
        Box {
            Button(onClick = { expanded = true }, shape = actionShape) { Text(s(R.string.copy_captions)) }
            PaperMenu(expanded, { expanded = false }) {
                val rows = selection.snapshot.orEmpty().filter { it.uid in selection.ids }
                val missing = rows.count { it.zh.isBlank() }
                val hasOriginal = rows.any { it.ja.isNotBlank() }
                CaptionCopy.entries.forEach { mode ->
                    val enabled = when (mode) {
                        CaptionCopy.Original -> hasOriginal
                        CaptionCopy.Translation -> missing < rows.size
                        CaptionCopy.Both -> hasOriginal && missing < rows.size
                    }
                    if (mode == CaptionCopy.Both) PaperMenuDivider()
                    PaperMenuItem(
                        label = s(mode.label),
                        leadingIcon = { CopyMark(mode, enabled, languages) },
                        enabled = enabled,
                        onClick = {
                            val text = rows.copyText(mode)
                            expanded = false
                            if (text.isNotBlank()) {
                                val copied = runCatching {
                                    val clipboard = checkNotNull(context.getSystemService(ClipboardManager::class.java))
                                    clipboard.setPrimaryClip(ClipData.newPlainText(s(mode.label), text))
                                }.isSuccess
                                if (copied) selection.clear()
                                if (!copied || Build.VERSION.SDK_INT < 33) {
                                    val msg = if (copied) R.string.captions_copied else R.string.operation_error
                                    Toast.makeText(context, s(msg), Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    )
                }
                if (missing > 0) {
                    Text(s(R.string.missing_translations, missing), Modifier.fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 3.dp).background(Margin, actionShape)
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                        color = Muted, fontSize = 13.sp)
                }
            }
        }
    }
}
