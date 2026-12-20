package app.kotoba

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.map

private data class StoredSummary(val item:RecordingSummary?)

@Composable internal fun SummaryDialog(
    app:App,note:Note,rows:List<Caption>,polished:Boolean,configure:()->Unit,
    close:()->Unit,jump:(Boolean,Long)->Unit
) {
    val s=LocalStrings.current
    val context=LocalContext.current
    val uri=LocalUriHandler.current
    val saved by remember(note.id) { app.dao.summary(note.id).map { StoredSummary(it) } }.collectAsStateWithLifecycle(null)
    val states by app.summaries.state.collectAsStateWithLifecycle()
    val auth by app.credentials.collectAsStateWithLifecycle()
    val state=states[note.id] ?: SummaryState()
    val previous=saved?.item
    val result=remember(previous) { previous?.let { runCatching { decodeSummary(it.content) }.getOrNull() } }
    val source=remember(rows,polished,note.id) { summarySource(note.id,polished,rows) }
    val scope=rememberCoroutineScope()
    var replace by rememberSaveable(note.id) { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var language by rememberSaveable(note.id) { mutableStateOf(UiLanguage.Chinese) }
    // A confirmation is for this transcript and key only, never for the next recording.
    var checked by remember(auth,source,language,replace) { mutableStateOf(false) }
    val version=if(polished) R.string.final_version else R.string.live_version
    val account=auth
    val error=state.error?.let { s(it) } ?: s.status(state.diagnostic)
    fun clear() {
        checked=false
        replace=false
        app.summaries.clear(note.id)
    }
    Dialog(onDismissRequest=close,properties=DialogProperties(usePlatformDefaultWidth=false)) {
        Surface(Modifier.padding(14.dp).widthIn(max=664.dp).fillMaxWidth().heightIn(max=790.dp),
            shape=actionShape,color=Paper) {
            Column(Modifier.padding(horizontal=20.dp,vertical=10.dp)) {
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Text(s(R.string.summary_title),Modifier.weight(1f),fontFamily=Mincho,
                        fontWeight=FontWeight.Bold,fontSize=23.sp)
                    TextButton(onClick=close) { Text(s(R.string.close)) }
                }
                HorizontalDivider(color=Rule)
                key(state.busy,previous,replace) {
                    Column(Modifier.weight(1f,fill=false).verticalScroll(rememberScrollState())
                        .padding(vertical=16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                        if(error.isNotEmpty()) Text(error,color=MaterialTheme.colorScheme.error)
                        when {
                            state.busy -> {
                                LinearProgressIndicator(Modifier.fillMaxWidth())
                                Text(s(R.string.summary_loading),fontSize=18.sp)
                                Text(s(R.string.summary_hide),color=Muted)
                                TextButton(onClick=::clear) { Text(s(R.string.summary_cancel)) }
                            }
                            saved==null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                            previous!=null && result!=null && !replace -> {
                                val from=if(previous.polished) R.string.final_version else R.string.live_version
                                val lang=UiLanguage.entries.find { it.tag==previous.language }
                                Text(s(R.string.summary_meta,s(from),lang?.nativeName ?: previous.language),
                                    fontSize=13.sp,color=Muted)
                                if(previous.polished!=polished || previous.sourceHash!=source.hash)
                                    Text(s(R.string.summary_changed),fontSize=14.sp,color=Sepia)
                                SummaryBody(result) { jump(previous.polished,it) }
                                Text(s(R.string.summary_notice),fontSize=13.sp,color=Muted)
                                Text(previous.model,fontSize=12.sp,color=Muted)
                                HorizontalDivider(color=Rule)
                                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                                    TextButton(onClick={
                                        val text=buildString {
                                            appendLine(result.overview)
                                            for(p in result.points) appendLine((p.start?.let { clock(it)+"  " } ?: "• ")+p.text)
                                            if(result.actions.isNotEmpty()) appendLine(s(R.string.summary_actions))
                                            result.actions.forEach { appendLine("• "+it) }
                                        }
                                        val clipboard=context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        clipboard.setPrimaryClip(ClipData.newPlainText(s(R.string.summary),text))
                                        Toast.makeText(context,s(R.string.summary_copied),Toast.LENGTH_SHORT).show()
                                    }) { Text(s(R.string.summary_copy)) }
                                    TextButton(onClick={
                                        clear()
                                        language=lang ?: UiLanguage.Chinese
                                        replace=true
                                    }) { Text(s(R.string.summary_update)) }
                                    TextButton(onClick={ deleting=true }) {
                                        Text(s(R.string.summary_remove),color=MaterialTheme.colorScheme.error)
                                    }
                                }
                            }
                            source.lines.isEmpty() -> Text(s(R.string.summary_none),color=Muted)
                            account==null || account.owner!=note.owner -> {
                                Text(s(R.string.summary_key))
                                Button(onClick={ close(); configure() },shape=actionShape) { Text(s(R.string.manage_key)) }
                            }
                            else -> {
                                if(previous!=null) Text(s(R.string.summary_replace),color=Sepia,fontSize=14.sp)
                                Text(s(R.string.summary_disclosure,s(version)),fontSize=15.sp,lineHeight=23.sp)
                                LanguageSelector(s(R.string.summary_language),language) { language=it }
                                Column(Modifier.fillMaxWidth().clip(actionShape).background(Margin).padding(14.dp)) {
                                    SelectionContainer {
                                        Text(SUMMARY_MODEL,color=Sepia,fontWeight=FontWeight.SemiBold,fontSize=15.sp)
                                    }
                                    Text(s(R.string.summary_usage),Modifier.padding(top=6.dp),
                                        fontSize=14.sp,color=Muted,lineHeight=21.sp)
                                    TextButton(onClick={
                                        runCatching { uri.openUri(QUOTA_URL) }.onFailure {
                                            Toast.makeText(context,s(R.string.summary_browser),Toast.LENGTH_LONG).show()
                                        }
                                    }) { Text(s(R.string.summary_console)) }
                                }
                                Row(Modifier.fillMaxWidth().toggleable(checked,role=Role.Checkbox) { checked=it }
                                    .heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically) {
                                    Checkbox(checked,onCheckedChange=null)
                                    Text(s(R.string.summary_confirm),Modifier.padding(start=12.dp),fontSize=14.sp)
                                }
                                Button(enabled=checked,modifier=Modifier.fillMaxWidth(),shape=actionShape,onClick={
                                    if(app.summaries.start(note.id,source,language,account,checked)) {
                                        checked=false
                                        replace=false
                                    }
                                }) { Text(s(R.string.summary_generate)) }
                            }
                        }
                        if(replace && !state.busy) TextButton(onClick=::clear) { Text(s(R.string.cancel)) }
                    }
                }
            }
        }
    }
    if(deleting) AlertDialog(onDismissRequest={deleting=false},
        title={Text(s(R.string.summary_remove))},text={Text(s(R.string.summary_delete_prompt))},
        confirmButton={ TextButton(onClick={
            scope.launch {
                app.dao.deleteSummary(note.id)
                clear()
                deleting=false
                close()
            }
        }) { Text(s(R.string.delete)) } },
        dismissButton={ TextButton(onClick={deleting=false}) { Text(s(R.string.cancel)) } })
}

@Composable private fun SummaryBody(body:SummaryText,jump:(Long)->Unit) {
    val s=LocalStrings.current
    Text(body.overview,Modifier.fillMaxWidth().clip(actionShape).background(Margin).padding(16.dp),
        color=Brown,fontSize=18.sp,lineHeight=29.sp)
    if(body.points.isNotEmpty()) Text(s(R.string.summary_points),color=Sepia,fontWeight=FontWeight.Bold)
    for(p in body.points) {
        Row(verticalAlignment=Alignment.Top) {
            if(p.start!=null) TextButton(onClick={jump(p.start)},contentPadding=PaddingValues(4.dp)) {
                Text(clock(p.start),fontSize=13.sp)
            }
            Text(p.text,Modifier.weight(1f).padding(start=8.dp,top=9.dp),lineHeight=25.sp)
        }
    }
    if(body.actions.isNotEmpty()) Text(s(R.string.summary_actions),color=Sepia,fontWeight=FontWeight.Bold)
    for(a in body.actions) Text("•  "+a,lineHeight=25.sp)
}
