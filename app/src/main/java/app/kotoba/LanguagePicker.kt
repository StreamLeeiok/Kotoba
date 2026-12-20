package app.kotoba

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

@Composable
internal fun RecordingLanguages(spacious: Boolean) {
    val s = LocalStrings.current
    val context = LocalContext.current
    var languages by remember { mutableStateOf(SpeechLanguages.load(context)) }
    var open by rememberSaveable { mutableStateOf(false) }
    Row(Modifier.padding(top = 4.dp, bottom = if (spacious) 12.dp else 6.dp)
        .widthIn(max = 380.dp).clip(actionShape)
        .clickable(role = Role.Button, onClickLabel = s(R.string.language_picker)) { open = true }
        .heightIn(min = 48.dp).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(s.direction(languages), Modifier.weight(1f, fill = false), color = Sepia,
            fontSize = 15.sp, textAlign = TextAlign.Center, lineHeight = 21.sp)
        Icon(Icons.Default.KeyboardArrowDown, null, Modifier.padding(start = 4.dp).size(18.dp), tint = Sepia)
    }
    if (open) LanguagePicker(languages, { open = false }) { selected ->
        selected.save(context)
        languages = selected
        open = false
    }
}

@Composable
private fun LanguagePicker(initial: SpeechLanguages, dismiss: () -> Unit, save: (SpeechLanguages) -> Unit) {
    val s = LocalStrings.current
    // Save drafts across rotation, but persist to settings only on confirmation.
    var codes by rememberSaveable { mutableStateOf(initial.sources.joinToString(",") { it.code }) }
    var target by rememberSaveable { mutableStateOf(initial.target) }
    var showTargets by rememberSaveable { mutableStateOf(false) }
    val sources = remember(codes) {
        if (codes.isEmpty()) emptyList() else codes.split(',').map { SpeechLanguage.fromCode(it) }
    }
    val valid = target.allowedFor(sources)
    val preview = s.sourceNames(sources) + " → " + if (valid) target.label(s) else s(R.string.choose_target)

    Dialog(onDismissRequest = dismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.padding(horizontal = 12.dp, vertical = 12.dp)
            .widthIn(max = 748.dp).fillMaxWidth().heightIn(max = 636.dp),
            shape = RoundedCornerShape(24.dp), color = Paper, border = BorderStroke(1.dp, Rule)) {
            BoxWithConstraints {
                val wide = maxWidth >= 590.dp
                val short = maxHeight < 450.dp
                val inset = if (wide) 24.dp else 14.dp
                Column(Modifier.fillMaxSize().padding(horizontal = inset)) {
                    if (!short) Text(s(R.string.language_picker), Modifier.padding(top = 21.dp),
                        fontFamily = Mincho, fontWeight = FontWeight.Bold, color = Brown, fontSize = 24.sp)
                    Text(preview, Modifier.padding(top = 7.dp, bottom = if (short) 6.dp else 16.dp),
                        fontSize = 15.sp, color = Sepia, maxLines = if (short) 1 else 3,
                        overflow = TextOverflow.Ellipsis)
                    HorizontalDivider(color = Rule)
                    if (!wide) Row(Modifier.fillMaxWidth().padding(vertical = 4.dp).selectableGroup()) {
                        for (isTarget in listOf(false, true)) {
                            val active = showTargets == isTarget
                            val label = s(if (isTarget) R.string.target_language else R.string.source_languages)
                            Text(label, Modifier.weight(1f).clip(actionShape)
                                .background(if (active) Margin else Color.Transparent)
                                .selectable(active, role = Role.Tab) { showTargets = isTarget }
                                .padding(vertical = 12.dp), textAlign = TextAlign.Center,
                                color = if (active) Sepia else Muted, fontWeight = FontWeight.Medium)
                        }
                    }
                    Row(Modifier.weight(1f).fillMaxWidth()) {
                        if (wide || !showTargets) {
                            LanguageList(Modifier.weight(1f).padding(end = if (wide) 16.dp else 0.dp),
                                true, sources, target, wide) { choice ->
                                val next = when {
                                    choice == null -> emptyList()
                                    choice in sources -> sources - choice
                                    sources.size < SpeechLanguages.LIMIT -> sources + choice
                                    else -> sources
                                }
                                codes = next.joinToString(",") { it.code }
                            }
                        }
                        if (wide) VerticalDivider(color = Rule)
                        if (wide || showTargets) {
                            LanguageList(Modifier.weight(1f).padding(start = if (wide) 16.dp else 0.dp),
                                false, sources, target, wide) { target = requireNotNull(it) }
                        }
                    }
                    HorizontalDivider(color = Rule)
                    Row(Modifier.fillMaxWidth().padding(vertical = if (short) 3.dp else 12.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        if (wide) Text(s(if (valid) R.string.language_remember else R.string.language_conflict),
                            Modifier.weight(1f), fontSize = 13.sp, color = if (valid) Muted else Sepia)
                        else Spacer(Modifier.weight(1f))
                        TextButton(onClick = dismiss) { Text(s(R.string.cancel)) }
                        Spacer(Modifier.width(10.dp))
                        if (!wide && !valid && !showTargets) {
                            Button(onClick = { showTargets = true }, shape = actionShape) {
                                Text(s(R.string.target_language))
                            }
                        } else Button(enabled = valid, onClick = { save(SpeechLanguages(sources, target)) },
                            shape = actionShape) { Text(s(R.string.speech_confirm)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun LanguageList(modifier: Modifier, source: Boolean, sources: List<SpeechLanguage>,
                         target: SpeechLanguage, wide: Boolean, choose: (SpeechLanguage?) -> Unit) {
    val s = LocalStrings.current
    val choices = if (source) SpeechLanguage.inputs else SpeechLanguage.entries
    val selected = if (source) sources.firstOrNull() else target
    val first = choices.indexOf(selected).let { if (it < 4) 0 else it - 1 }
    val scroll = rememberLazyListState(initialFirstVisibleItemIndex = first)
    Column(modifier.fillMaxHeight()) {
        Row(Modifier.fillMaxWidth().padding(vertical = if (wide) 12.dp else 5.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (wide) Text(s(if (source) R.string.source_languages else R.string.target_language),
                Modifier.weight(1f), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Brown)
            val hint = if (source) s(R.string.limit_sources) + "  ·  " + sources.size + "/4"
                else s(R.string.single_target)
            Text(hint, fontSize = 12.sp, color = Muted)
        }
        LazyColumn(Modifier.fillMaxSize().then(if (source) Modifier else Modifier.selectableGroup()),
            state = scroll, contentPadding = PaddingValues(bottom = 8.dp)) {
            if (source) item(key = "auto") {
                LanguageRow(null, true, sources.isEmpty(), true) { choose(null) }
                HorizontalDivider(Modifier.padding(vertical = 5.dp), color = Rule)
            }
            items(choices, key = { it.code }) { item ->
                val enabled = if (source) item in sources || sources.size < SpeechLanguages.LIMIT
                    else item.allowedFor(sources)
                val checked = if (source) item in sources else enabled && item == target
                LanguageRow(item, source, checked, enabled) { choose(item) }
            }
        }
    }
}

@Composable
private fun LanguageRow(language: SpeechLanguage?, source: Boolean, checked: Boolean,
                        enabled: Boolean, choose: () -> Unit) {
    val s = LocalStrings.current
    val label = language?.label(s) ?: s(R.string.auto_language)
    val action = if (source) Modifier.toggleable(checked, enabled = enabled, role = Role.Checkbox) { choose() }
        else Modifier.selectable(checked, enabled = enabled, role = Role.RadioButton, onClick = choose)
    val tag = (if (source) "source-" else "target-") + (language?.code ?: "auto")
    Row(Modifier.fillMaxWidth().padding(vertical = 1.dp).clip(actionShape).testTag(tag)
        .background(if (checked) Margin else Color.Transparent).then(action)
        .heightIn(min = 52.dp).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, color = when { !enabled -> Muted.copy(alpha = .48f); checked -> Sepia; else -> Brown },
                fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Normal, fontSize = 16.sp)
            val native = when (language) {
                SpeechLanguage.Traditional -> "繁體中文"
                SpeechLanguage.Chinese -> if (source) "中文" else "简体中文"
                null -> ""
                else -> language.locale.getDisplayLanguage(language.locale)
            }
            if (native.isNotEmpty() && !native.equals(label, true)) {
                Text(native, fontSize = 12.sp, color = Muted.copy(alpha = if (enabled) 1f else .45f))
            }
        }
        if (source) Checkbox(checked, onCheckedChange = null, enabled = enabled,
            colors = CheckboxDefaults.colors(checkedColor = Sepia, uncheckedColor = Muted, checkmarkColor = Paper))
        else RadioButton(checked, onClick = null, enabled = enabled,
            colors = RadioButtonDefaults.colors(selectedColor = Sepia, unselectedColor = Muted))
    }
}
