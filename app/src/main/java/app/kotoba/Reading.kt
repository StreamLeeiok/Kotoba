package app.kotoba

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.*
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.*
import androidx.media3.exoplayer.ExoPlayer
import dev.chrisbanes.haze.HazeState
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.map
import java.util.Locale

@Composable fun Marked(value:String,prior:String,changed:Long,size:Int,ja:Boolean,modifier:Modifier,
                       language:SpeechLanguage?) {
    var flash by remember(changed) { mutableStateOf(changed>0 && System.currentTimeMillis()-changed in 0..3000) }
    LaunchedEffect(changed) {
        if(flash) { delay((changed+3000-System.currentTimeMillis()).coerceIn(0,3000));flash=false }
    }
    val alpha by androidx.compose.animation.core.animateFloatAsState(if(flash) 1f else 0f,
        animationSpec=androidx.compose.animation.core.tween(380),label="修订")
    val text=buildAnnotatedString {
        append(value)
        if(alpha>0f) {
            val r=difference(prior,value)
            if(!r.isEmpty()) addStyle(SpanStyle(background=Color(0xFFF2C879).copy(alpha=alpha*.66f)),r.first,r.last+1)
        }
    }
    val font=when {
        language==SpeechLanguage.Japanese -> Mincho
        !ja -> Sans
        language==SpeechLanguage.Chinese || language==SpeechLanguage.Korean -> Sans
        else -> FontFamily.Serif
    }
    val style=if(language==null) LocalTextStyle.current else LocalTextStyle.current.copy(
        localeList=androidx.compose.ui.text.intl.LocaleList(language.locale.toLanguageTag()))
    Text(text,modifier,style=style,fontFamily=font,fontWeight=if(ja) FontWeight.Normal else FontWeight.Medium,
        fontSize=size.sp,lineHeight=(size*1.68).sp,color=if(ja) Color(0xFF493629) else Brown)
}

@Composable private fun Stamp(c:Caption,active:Boolean,pending:Boolean,chosen:Boolean?) {
    val s=LocalStrings.current
    val width=if(c.start>=3600000) 82.dp else 62.dp
    if(chosen!=null) {
        Row(Modifier.width(width).padding(top=6.dp),verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.spacedBy(4.dp,Alignment.CenterHorizontally)) {
            Box(Modifier.size(18.dp).border(1.5.dp,if(chosen) Sepia else Muted,CircleShape)
                .background(if(chosen) Sepia else Color.Transparent,CircleShape),contentAlignment=Alignment.Center) {
                if(chosen) Icon(Icons.Default.Check,null,Modifier.size(15.dp),tint=Paper)
            }
            Text(clock(c.start),fontSize=12.sp,color=if(chosen) Sepia else Muted,maxLines=1)
        }
        return
    }
    Column(Modifier.width(width).padding(top=5.dp),
        horizontalAlignment=Alignment.CenterHorizontally) {
        Text(clock(c.start),Modifier.clip(RoundedCornerShape(4.dp)).background(if(active) Gold else Color.Transparent)
            .padding(horizontal=4.dp,vertical=3.dp),fontSize=13.sp,color=if(active) Sepia else Muted)
        if(pending) Text(s(R.string.draft),fontSize=11.sp,color=Sepia)
    }
}

private fun dualColumns(width: Dp, size: Int) = width >= maxOf(700.dp, (104 + size * 24).dp)

@Composable private fun CaptionHeading(languages: SpeechLanguages, modifier: Modifier = Modifier) {
    val s = LocalStrings.current
    Row(modifier.fillMaxWidth().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(s.originalHeading(languages), Modifier.weight(1f), fontSize = 13.sp, color = Sepia, letterSpacing = 2.sp)
        Text(s(R.string.time), Modifier.width(104.dp), textAlign = TextAlign.Center, fontSize = 13.sp, color = Muted)
        Text(s(R.string.target_heading, languages.target.label(s)), Modifier.weight(1f), fontSize = 13.sp,
            color = Sepia, letterSpacing = 2.sp)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable private fun Captions(rows:List<Caption>,selection:CaptionSelection,languages:SpeechLanguages,list:LazyListState,modifier:Modifier,size:Int,
                                active:Int,live:Boolean,time:Long,loaded:Boolean=true,
                                padding:PaddingValues=PaddingValues(bottom=18.dp),onPick:(Long)->Unit) {
    val s=LocalStrings.current
    val source=languages.sources.singleOrNull() ?: SpeechLanguage.Japanese.takeIf { it in languages.sources }
    BoxWithConstraints(modifier) {
        // Leave room for the timestamp and two readable lines at larger text sizes.
        val wide=dualColumns(maxWidth,size)
        val inset=if(wide) 10.dp else 5.dp
        Column {
            if(live && wide) CaptionHeading(languages,Modifier.padding(top=16.dp,bottom=6.dp))
            LazyColumn(Modifier.fillMaxSize(),state=list,contentPadding=padding) {
                itemsIndexed(rows,key={_,c->c.uid}) { i,c ->
                    val pending=live && !c.checked && c.start>=time-EDIT_MS
                    val chosen=if(selection.active) c.uid in selection.ids else null
                    val base=Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                        .background(when {
                            chosen==true -> Gold
                            chosen==null && i==active && !live -> Margin
                            else -> Color.Transparent
                        })
                        .semantics { if(chosen!=null) selected=chosen }
                        .combinedClickable(
                            onLongClickLabel=s(R.string.select_caption),
                            onLongClick={ selection.toggle(rows,c.uid) },
                            onClick={ if(selection.active) selection.toggle(rows,c.uid) else onPick(c.start) }
                        ).padding(horizontal=inset,vertical=if(wide) 16.dp else 12.dp)
                    if(wide) {
                        Row(base) {
                            Marked(c.ja,c.oldJa,c.changed,size,true,Modifier.weight(1f),source)
                            Box(Modifier.width(104.dp),contentAlignment=Alignment.Center){Stamp(c,i==active,pending,chosen)}
                            Marked(c.zh,c.oldZh,c.changed,size,false,Modifier.weight(1f),languages.target)
                        }
                    } else Row(base) {
                        Stamp(c,i==active,pending,chosen)
                        Column(Modifier.weight(1f).padding(start=7.dp)) {
                            Marked(c.ja,c.oldJa,c.changed,size,true,Modifier.fillMaxWidth(),source)
                            Marked(c.zh,c.oldZh,c.changed,size,false,Modifier.fillMaxWidth(),languages.target)
                        }
                    }
                    if(i<rows.lastIndex) HorizontalDivider(color=Rule.copy(alpha=.55f))
                }
            }
        }
        if(loaded && rows.isEmpty()) Text(if(live) s(R.string.listening) else s(R.string.no_captions),
            Modifier.align(Alignment.Center),fontFamily=Mincho,color=Muted,fontSize=20.sp)
    }
}

private fun Modifier.transcriptBar(glass: HazeState?, wide: Boolean, gutter: Dp, inset: Dp) =
    fillMaxWidth().padding(horizontal = gutter, vertical = 7.dp)
        .frost(glass, Glass.Bar, RoundedCornerShape(if (wide) 22.dp else 18.dp))
        .pointerInput(Unit) {} // Blank parts of the bar must not select captions beneath it.
        .padding(horizontal = inset)

@Composable fun LivePage(app:App,live:Live,blur:Boolean,stop:()->Unit) {
    val s=LocalStrings.current
    val complete by remember { app.dao.watch(live.id,false) }.collectAsStateWithLifecycle(emptyList())
    val gaps by remember { app.dao.gaps(live.id) }.collectAsStateWithLifecycle(0)
    val selection=remember(live.id) { CaptionSelection() }
    val latest=remember(complete,live.partial,live.zh,live.recent) {
        liveRows(complete,live)
    }
    val rows=selection.snapshot ?: latest
    var size by rememberSaveable { mutableIntStateOf(22) }
    var follow by rememberSaveable { mutableStateOf(true) }
    val list=rememberLazyListState()
    val drag by list.interactionSource.collectIsDraggedAsState()
    LaunchedEffect(drag) { if(drag && !selection.active) follow=false }
    LaunchedEffect(follow,rows.lastOrNull(),size,selection.active) {
        if(!selection.active && follow && rows.isNotEmpty()) list.scrollToItem(rows.lastIndex)
    }
    val glass = rememberGlass(blur)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide=maxWidth>=620.dp
        Scaffold(
            containerColor = Color.Transparent, contentWindowInsets = WindowInsets(0,0,0,0),
            bottomBar = {
                val showJump = !follow && !selection.active
                val jump: @Composable () -> Unit = {
                    FilledTonalButton(onClick={follow=true}) { Text(s(R.string.jump_live)) }
                }
                Column(
                    Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
                        .transcriptBar(glass,wide,if(wide) 16.dp else 6.dp,if(wide) 14.dp else 4.dp)
                        .testTag("live-controls").padding(vertical=6.dp),
                    horizontalAlignment=Alignment.CenterHorizontally
                ) {
                    if(showJump && !wide) jump()
                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                        Box(Modifier.size(10.dp).background(Color(0xFFC34231),CircleShape))
                        Spacer(Modifier.width(10.dp))
                        Text(clock(live.time),fontSize=if(wide) 19.sp else 14.sp,color=Sepia)
                        if(wide && (!showJump || this@BoxWithConstraints.maxWidth>=800.dp)) Row(Modifier.width(120.dp).padding(horizontal=15.dp),verticalAlignment=Alignment.CenterVertically) {
                            repeat(17){ k-> Box(Modifier.padding(horizontal=1.dp).width(3.dp)
                                .height((4+live.volume*28*(.3f+(k*7%10)*.07f)).dp).background(Sepia,RoundedCornerShape(2.dp))) }
                        }
                        Column(Modifier.weight(1f).padding(horizontal=10.dp)) {
                            Text(s.status(live.status),color=Muted,fontSize=13.sp,maxLines=2,overflow=TextOverflow.Ellipsis)
                            if(gaps>0) Text(s.count(R.plurals.gap_count,gaps),fontSize=12.sp,color=Sepia)
                        }
                        if(showJump && wide) {
                            jump()
                            Spacer(Modifier.width(10.dp))
                        }
                        Button(onClick=stop,enabled=!live.stopping,shape=actionShape) { Text(if(wide) s(R.string.stop_recording) else s(R.string.stop)) }
                    }
                }
            }
        ) { clearance ->
            Column(Modifier.fillMaxSize().padding(horizontal=if(wide) 34.dp else 12.dp)) {
                if(selection.active) SelectionToolbar(selection,live.languages,true,Modifier.padding(vertical=9.dp))
                else Row(Modifier.padding(vertical=9.dp),verticalAlignment=Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(s(R.string.live),fontFamily=Mincho,fontWeight=FontWeight.Bold,fontSize=if(wide) 25.sp else if(s.language==UiLanguage.Japanese) 15.sp else 18.sp)
                        Text(s.direction(live.languages),fontSize=13.sp,color=Muted,maxLines=2,overflow=TextOverflow.Ellipsis)
                    }
                    if(this@BoxWithConstraints.maxWidth>=740.dp) Text(if(live.reviewing) s(R.string.reviewing) else s(R.string.review_interval),
                        fontSize=13.sp,color=Muted)
                    TextButton(onClick={size=(size-2).coerceAtLeast(16)},enabled=size>16) { Text("A−") }
                    TextButton(onClick={size=(size+2).coerceAtMost(36)},enabled=size<36) { Text("A+",fontSize=18.sp) }
                }
                HorizontalDivider(color=Muted)
                Captions(rows,selection,live.languages,list,
                    Modifier.weight(1f).fillMaxWidth().testTag("live-captions").glassSource(glass).background(Paper),
                    size,if(follow) rows.lastIndex else -1,true,live.time,padding=clearance) {follow=false}
            }
        }
    }
}

@Composable
private fun VersionSwitch(
    glass: HazeState?, reviewed: Boolean, ready: Boolean, compact: Boolean, select: (Boolean) -> Unit
) {
    val s = LocalStrings.current
    Row(Modifier.testTag("version-switch").frost(glass, Glass.Switch, CircleShape)
        .selectableGroup().padding(4.dp)) {
        for (choice in listOf(true, false)) {
            val active = choice == reviewed
            val enabled = !choice || ready
            Box(
                Modifier.clip(CircleShape)
                    .then(if (active) Modifier.glassSelection(CircleShape) else Modifier)
                    .selectable(selected = active, enabled = enabled, role = Role.Tab,
                        interactionSource = null, indication = null) { if (ready) select(choice) }
                    .defaultMinSize(minWidth = 66.dp, minHeight = 40.dp)
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(s(if (choice) R.string.final_version else R.string.live_version),
                    fontWeight = FontWeight.Medium,
                    color = if (!enabled) Muted.copy(alpha = .55f) else if (active) Sepia else Brown,
                    maxLines = 1, fontSize = if (compact) 12.sp else 14.sp)
            }
        }
    }
}

@Composable internal fun Reader(app:App,note:Note,back:()->Unit,settings:()->Unit,
                                location:String,leaving:Boolean,blur:Boolean,manage:(LibraryAction)->Unit) {
    val s=LocalStrings.current
    val context=LocalContext.current
    var final by rememberSaveable(note.id) { mutableStateOf(true) }
    val viewFinal=final && note.stage=="done"
    val transcript by remember(note.id,viewFinal) {
        app.dao.watch(note.id,viewFinal).map { app.dao.forReading(note.id,it) }
    }.collectAsStateWithLifecycle(initialValue=null)
    val selection=remember(note.id) { CaptionSelection() }
    val rows=selection.snapshot ?: transcript.orEmpty()
    val scope=rememberCoroutineScope()
    val list=rememberLazyListState()
    var dialog by remember { mutableStateOf("") }
    var position by rememberSaveable { mutableLongStateOf(0L) }
    var play by remember { mutableStateOf(false) }
    var following by rememberSaveable { mutableStateOf(true) }
    var seek by remember { mutableStateOf<Float?>(null) }
    var rate by rememberSaveable { mutableFloatStateOf(1f) }
    var format by rememberSaveable { mutableStateOf("") }
    var exportFinal by rememberSaveable { mutableStateOf(false) }
    var feedback by remember { mutableStateOf("") }
    // Construct the decoder only on an explicit audio interaction, off the
    // critical path for the first frame of the card transition.
    val playback=remember(note.id) { lazy(LazyThreadSafetyMode.NONE) {
        ExoPlayer.Builder(context).build().apply {
            setAudioAttributes(AudioAttributes.Builder().setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build(),true)
            setHandleAudioBecomingNoisy(true)
            setMediaItem(MediaItem.fromUri(Uri.fromFile(app.sound(note.id))))
            setPlaybackSpeed(rate)
            seekTo(position); prepare()
        }
    } }
    val player by playback
    fun pause() { if(playback.isInitialized()) player.pause() }
    DisposableEffect(playback) { onDispose { if(playback.isInitialized()) player.release() } }
    LaunchedEffect(leaving) { if(leaving) pause() }
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_STOP) { pause() }
    LaunchedEffect(playback) {
        while(true) {
            if(playback.isInitialized()) {
                play=player.isPlaying
                position=player.currentPosition.coerceAtLeast(0)
            }
            delay(180)
        }
    }
    val current=rows.indexOfLast { it.start<=position && position<it.end }
    val dragging by list.interactionSource.collectIsDraggedAsState()
    LaunchedEffect(dragging) { if(dragging) following=false }
    LaunchedEffect(current,following,viewFinal,selection.active) {
        if(!selection.active && following && current>=0) list.scrollToItem((current-1).coerceAtLeast(0))
    }
    val save=rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val uri=result.data?.data ?: return@rememberLauncherForActivityResult
        val ext=format
        val version=exportFinal
        feedback=s(R.string.exporting)
        app.io.launch {
            val msg=runCatching { export(app,uri,note,version,ext); s(R.string.exported,ext.uppercase()) }
                .getOrElse { s(R.string.export_error) }
            withContext(Dispatchers.Main) { feedback=msg }
        }
    }
    val glass = rememberGlass(blur)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= (if(s.language==UiLanguage.Chinese) 660.dp else 820.dp)
        val fontSize = if (wide) 21 else 18
        val gutter = if (wide) 16.dp else 6.dp
        val inset = if (wide) 14.dp else 4.dp
        val columns = dualColumns(maxWidth - (gutter + inset) * 2, fontSize)
        val compact = maxWidth < 400.dp
        val bar = Modifier.transcriptBar(glass,wide,gutter,inset)
        val picker: @Composable () -> Unit = {
            VersionSwitch(glass, viewFinal, note.stage == "done", compact) {
                final = it
                following = true
            }
        }
        // Only the scrollable transcript is a haze source. Scaffold measures the bars
        // first so content padding tracks translations, font scale and selection mode.
        Scaffold(
            containerColor = Color.Transparent, contentWindowInsets = WindowInsets(0,0,0,0),
            topBar = {
                Column(bar.testTag("reader-header")) {
                    if(selection.active) SelectionToolbar(selection,note.languages,false,Modifier.padding(vertical=8.dp).heightIn(min=54.dp))
                    else Row(Modifier.fillMaxWidth().padding(vertical=7.dp),verticalAlignment=Alignment.CenterVertically) {
                        Back(back)
                        Column(Modifier.weight(1f).clickable { manage(LibraryAction.Rename) }.padding(end=5.dp)) {
                            Text(note.title,fontSize=if(wide) 24.sp else 18.sp,maxLines=1,overflow=TextOverflow.Ellipsis,
                                fontFamily=Mincho,fontWeight=FontWeight.Bold)
                            Text(s.date(note.created)+"  ·  "+note.label(),color=Muted,fontSize=12.sp)
                        }
                        if(wide) picker()
                        RecordingOptions(app,note,rows.isNotEmpty(),viewFinal,glass,
                            onSummary={dialog="summary"},onDetails={dialog="details"}) { ext,mime ->
                            format=ext
                            exportFinal=viewFinal
                            val suffix=if(ext=="m4a") "" else "-"+s(if(viewFinal) R.string.final_version else R.string.live_version)
                            val filename=note.title.replace(Regex("[/:*?<>|]"),"_")+suffix+"."+ext
                            save.launch(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                                .setType(mime).putExtra(Intent.EXTRA_TITLE,filename))
                        }
                    }
                    if(!wide && !selection.active) Row(Modifier.align(Alignment.CenterHorizontally).padding(bottom=8.dp)
                        .horizontalScroll(rememberScrollState()),verticalAlignment=Alignment.CenterVertically) {
                        picker()
                    }
                    if(note.warning.isNotEmpty()) Text(s.status(note.warning),color=Sepia,fontSize=14.sp)
                    if(note.stage!="done" || feedback.isNotEmpty()) Row(verticalAlignment=Alignment.CenterVertically) {
                        Text(feedback.ifBlank { s.status(note.info).ifBlank { s(R.string.pending_review) } },
                            Modifier.weight(1f).padding(vertical=6.dp),fontSize=13.sp,color=Muted)
                        if(note.stage=="failed" || note.stage=="waiting")
                            TextButton(onClick={
                                if(note.owner==app.credentials.value?.owner) {
                                    app.enqueue(note.id,true);feedback=""
                                } else settings()
                            }){Text(s(R.string.retry))}
                    }
                    if (columns) {
                        HorizontalDivider(color = Rule.copy(alpha = .64f))
                        CaptionHeading(note.languages, Modifier.padding(top = 6.dp, bottom = 9.dp))
                    }
                }
            },
            bottomBar = {
                Box(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
                    .then(bar).testTag("reader-player")) {
                    Row(Modifier.fillMaxWidth().padding(vertical=6.dp),verticalAlignment=Alignment.CenterVertically) {
                        FilledIconButton(onClick={
                            if(player.isPlaying) player.pause() else {
                                if(player.playbackState==Player.STATE_ENDED) player.seekTo(0)
                                following=true;player.play()
                            }
                        },enabled=note.duration>0) {
                            if(play) Text("Ⅱ",Modifier.semantics { contentDescription=s(R.string.pause_audio) },fontWeight=FontWeight.Bold) else Icon(Icons.Default.PlayArrow,s(R.string.play))
                        }
                        Text(clock(seek?.toLong()?:position),fontSize=12.sp,color=Sepia)
                        Slider(value=(seek?:position.toFloat()).coerceIn(0f,note.duration.coerceAtLeast(1).toFloat()),
                            onValueChange={seek=it},valueRange=0f..note.duration.coerceAtLeast(1).toFloat(),
                            modifier=Modifier.weight(1f).padding(horizontal=6.dp),onValueChangeFinished={
                                seek?.let {player.seekTo(it.toLong());position=it.toLong()};seek=null;following=true
                            })
                        Text(clock(note.duration),fontSize=12.sp,color=Muted)
                        TextButton(onClick={
                            val speeds=listOf(1f,1.25f,1.5f,2f,.75f)
                            rate=speeds[(speeds.indexOf(rate)+1)%speeds.size];player.setPlaybackSpeed(rate)
                        }) { Text(rate.toString().removeSuffix(".0")+"×") }
                    }
                }
            }
        ) { clearance ->
            Captions(rows, selection, note.languages, list,
                Modifier.fillMaxSize().testTag("reader-captions").glassSource(glass)
                    .background(Paper).padding(horizontal = gutter + inset),
                fontSize, current, false, position, loaded = transcript != null, padding = clearance) {
                player.seekTo(it)
                position = it
                following = true
            }
        }
    }
    when(dialog) {
        "summary" -> SummaryDialog(app,note,rows,viewFinal,settings,{dialog=""}) { sourceFinal,at ->
            dialog=""
            final=sourceFinal
            position=at.coerceIn(0L,note.duration.coerceAtLeast(0))
            if(playback.isInitialized()) player.seekTo(position)
            following=true
            val index=rows.indexOfLast { it.start<=position }
            if(sourceFinal==viewFinal && index>=0) scope.launch { list.scrollToItem((index-1).coerceAtLeast(0)) }
        }
        "details" -> AlertDialog(onDismissRequest={dialog=""},title={Text(s(R.string.details))},text={
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(location,fontWeight=FontWeight.SemiBold,color=Sepia,
                    modifier=Modifier.padding(bottom=10.dp))
                Text(s.direction(note.languages),color=Muted,modifier=Modifier.padding(bottom=10.dp))
                fun delayText(t:Long)=if(t<0) s(R.string.unknown) else "$t ms"
                Text(s(R.string.metrics,delayText(note.firstJa),delayText(note.firstZh),
                    note.checks,note.changes,delayText(note.reviewMs),
                    String.format(Locale.ROOT,"%.2f",note.uploaded/1e6),
                    String.format(Locale.ROOT,"%.4f",note.dollars)))
                Text(s(R.string.metrics_hint),
                    Modifier.padding(vertical=12.dp),fontSize=13.sp,color=Muted)
                TextButton(onClick={dialog="";manage(LibraryAction.Rename)}){Text(s(R.string.rename))}
                TextButton(onClick={dialog="";manage(LibraryAction.Move)}){Text(s(R.string.move))}
                TextButton(onClick={pause();dialog="";manage(LibraryAction.Delete)}){Text(s(R.string.delete_record),color=Color(0xFFA43929))}
            }
        },confirmButton={TextButton(onClick={dialog=""}){Text(s(R.string.close))}})

    }
}
