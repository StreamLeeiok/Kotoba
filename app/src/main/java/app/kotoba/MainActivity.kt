package app.kotoba

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.*
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.*
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.*

val Paper=Color(0xFFFCF7ED)
val Margin=Color(0xFFF4E9D5)
val Sepia=Color(0xFF894026)
val Brown=Color(0xFF36291E)
val Muted=Color(0xFF735F4A)
val Rule=Color(0xFFDFD0BA)
val Gold=Color(0xFFF1DFBC)
val Mincho=FontFamily(Font(R.font.noto_serif_jp))
val Sans=FontFamily.SansSerif
val actionShape=RoundedCornerShape(12.dp)
private val palette=lightColorScheme(primary=Sepia,onPrimary=Paper,background=Paper,onBackground=Brown,
    surface=Paper,onSurface=Brown,surfaceContainerHigh=Paper,secondaryContainer=Gold,onSecondaryContainer=Brown,
    surfaceVariant=Margin,onSurfaceVariant=Muted,outline=Muted,outlineVariant=Rule,primaryContainer=Gold,onPrimaryContainer=Brown)

@Composable internal fun Note.label():String {
    val s=LocalStrings.current
    return when(stage) {
        "done" -> s(R.string.polished)
        "recording" -> s(R.string.recording)
        "polishing" -> s(R.string.progress,progress*100/duration.coerceAtLeast(1))
        "failed" -> s(R.string.failed)
        "empty" -> s(R.string.interrupted)
        else -> s(R.string.waiting)
    }
}

class MainActivity:ComponentActivity() {
    private val app get()=application as App
    override fun onCreate(savedInstanceState:Bundle?) {
        if(Build.VERSION.SDK_INT<31) setTheme(R.style.AppTheme)
        super.onCreate(savedInstanceState)
        if(Build.VERSION.SDK_INT>=31 && savedInstanceState==null) animateLaunch()
        // The paper surfaces stay light even when the device switches to dark mode.
        val transparent=android.graphics.Color.TRANSPARENT
        val bars=SystemBarStyle.light(transparent,transparent)
        enableEdgeToEdge(statusBarStyle=bars,navigationBarStyle=bars)
        if(Build.VERSION.SDK_INT>=29) window.isNavigationBarContrastEnforced=false
        setContent { MaterialTheme(colorScheme=palette) {
            Surface(Modifier.fillMaxSize(),color=Paper) {
                var language by remember { mutableStateOf(UiLanguage.load(app)) }
                val strings=remember(language) { UiText(app,language) }
                CompositionLocalProvider(LocalStrings provides strings) {
                    Root(app) { choice ->
                        choice.save(app)
                        language=choice
                    }
                }
            }
        } }
    }
}

@Composable internal fun Root(app:App,chooseLanguage:(UiLanguage)->Unit) {
    val s=LocalStrings.current
    val ready by app.ready.collectAsStateWithLifecycle()
    val notes by remember { app.dao.notes() }.collectAsStateWithLifecycle(emptyList())
    val folders by remember { app.dao.folders() }.collectAsStateWithLifecycle(emptyList())
    val live by app.current.collectAsStateWithLifecycle()
    val auth by app.credentials.collectAsStateWithLifecycle()
    val problem by app.error.collectAsStateWithLifecycle()
    var config by rememberSaveable { mutableStateOf(false) }
    var page by rememberSaveable { mutableStateOf(Page.Home) }
    val options=remember { app.getSharedPreferences("options",0) }
    var blur by remember { mutableStateOf(options.getBoolean("dockBlur",true)) }
    var currentFolder by rememberSaveable { mutableStateOf<Long?>(null) }
    var action by rememberSaveable { mutableStateOf<LibraryAction?>(null) }
    var targetNote by rememberSaveable { mutableStateOf("") }
    var targetFolder by rememberSaveable { mutableStateOf<Long?>(null) }
    var open by rememberSaveable { mutableStateOf("") }
    var tapped by rememberSaveable { mutableStateOf("") }
    var closing by rememberSaveable { mutableStateOf("") }
    val origins=remember { Page.entries.associateWith { Origins() } }
    var stopping by rememberSaveable { mutableStateOf(false) }
    var lastLive by rememberSaveable { mutableStateOf("") }
    val active=live.id.isNotEmpty()
    val selected=notes.firstOrNull { it.id==lastLive.ifEmpty { open } }
    fun read(id:String) {
        closing=""
        tapped=id
        open=id
    }
    val context=androidx.compose.ui.platform.LocalContext.current
    fun manage(note:Note,option:LibraryAction) {
        targetFolder=null
        targetNote=note.id
        action=option
    }
    fun folderAction(folder:Folder?) {
        targetNote=""
        targetFolder=folder?.id
        action=if(folder==null) LibraryAction.New else LibraryAction.Menu
    }
    fun leaveFolder() {
        if(currentFolder==null) page=Page.Home
        else currentFolder=folders.find { it.id==currentFolder }?.parentId
    }
    fun begin() {
        runCatching { ContextCompat.startForegroundService(context,Intent(context,RecordingService::class.java).setAction(START)) }
            .onFailure { app.error.value=s(R.string.mic_start_failed) }
    }
    val ask=rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if(it[Manifest.permission.RECORD_AUDIO]==true || context.checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED)
            begin()
        else app.error.value=s(R.string.mic_permission)
    }
    fun start() {
        if(auth==null) { config=true;return }
        val grants=mutableListOf(Manifest.permission.RECORD_AUDIO)
        if(Build.VERSION.SDK_INT>=33) grants+=Manifest.permission.POST_NOTIFICATIONS
        val missing=grants.filter { context.checkSelfPermission(it)!=PackageManager.PERMISSION_GRANTED }
        if(missing.isEmpty()) begin() else ask.launch(missing.toTypedArray())
    }
    LaunchedEffect(live.id) {
        if(active) { lastLive=live.id;config=false;action=null;closing="";tapped="" }
        else if(lastLive.isNotEmpty()) { open=lastLive;lastLive="";stopping=false }
    }
    BackHandler(active || selected!=null || page!=Page.Home) {
        when {
            active -> if(!live.stopping) stopping=true
            selected!=null -> closing=selected.id
            page==Page.Records -> leaveFolder()
            else -> page=Page.Home
        }
    }
    CompositionLocalProvider(LocalOrigins provides origins.getValue(page)) {
        Box(Modifier.fillMaxSize()) {
            if(ready) {
                // Keep the original list, its scroll position and row coordinates
                // alive, but hide it from accessibility while a page covers it.
                val covered=active || selected!=null
                MainPages(page,{page=it},covered,blur,origins) { target ->
                    when(target) {
                        Page.Home -> Home(notes,folders,auth!=null,
                            ::start,::read,{manage(it,LibraryAction.Menu)})
                        Page.Records -> LibraryPage(notes,folders,currentFolder,::leaveFolder,{currentFolder=it},
                            {folderAction(null)},::read,{manage(it,LibraryAction.Menu)},::folderAction)
                        Page.Preferences -> PreferencesPage(app,auth!=null,{config=true},chooseLanguage,blur) {
                            blur=it
                            options.edit { putBoolean("dockBlur",it) }
                        }
                    }
                }
                if(active) key(live.id) {
                    ExpandingPage(MIC_SOURCE,enterFromSource=true) {
                        LivePage(app,live,blur) { stopping=true }
                    }
                } else if(selected!=null) key(selected.id) {
                    val leaving=closing==selected.id
                    ExpandingPage(selected.id,enterFromSource=tapped==selected.id,closing=leaving,
                        onClosed={open="";closing="";tapped=""}) {
                        Reader(app,selected,{closing=selected.id},{config=true},
                            folders.pathLabel(selected.folderId,s(R.string.root)),leaving,blur) { manage(selected,it) }
                    }
                }
            } else if(Build.VERSION.SDK_INT>=31) {
                CircularProgressIndicator(Modifier.align(Alignment.Center))
            }
            LaunchCurtain(ready)
        }
    }
    if(ready && !active && !config && problem.isEmpty()) {
        val pending=notes.firstOrNull { it.needsLocation }
        val option=action
        val item=notes.find { it.id==targetNote }
        val folder=folders.find { it.id==targetFolder }
        fun notify(text:String?) {
            if(!text.isNullOrBlank()) Toast.makeText(context,text,Toast.LENGTH_SHORT).show()
        }
        if(pending!=null) key(pending.id) {
            LibraryDialog(app,folders,LibraryAction.Save,note=pending) {
                open=pending.id
                notify(it)
            }
        } else if(option!=null && (item!=null || folder!=null || option==LibraryAction.New)) {
            key(targetNote,targetFolder,option) {
                LibraryDialog(app,folders,option,item,folder,currentFolder) {
                    action=null
                    notify(it)
                }
            }
        }

    }
    if(config && !active) Settings(app,auth) { config=false }
    if(stopping && active) AlertDialog(onDismissRequest={stopping=false},title={ Text(s(R.string.stop_question)) },
        text={ Text(s(R.string.stop_hint)) },
        confirmButton={ TextButton(onClick={
            stopping=false
            context.startService(Intent(context,RecordingService::class.java).setAction(STOP))
        }) { Text(s(R.string.stop_and_save)) } },dismissButton={ TextButton(onClick={stopping=false}) { Text(s(R.string.continue_recording)) } })
    if(problem.isNotEmpty()) AlertDialog(onDismissRequest={app.error.value=""},title={Text(s(R.string.recording_alert))},
        text={Text(s.status(problem))},confirmButton={TextButton(onClick={app.error.value=""}){Text(s(R.string.ok))}})
}

@Composable fun Back(onClick:()->Unit) {
    val s=LocalStrings.current
    IconButton(onClick=onClick) { Icon(Icons.AutoMirrored.Filled.ArrowBack,s(R.string.back),tint=Sepia) }
}

@Composable fun Home(notes:List<Note>,folders:List<Folder>,configured:Boolean,
                     start:()->Unit,open:(String)->Unit,manage:(Note)->Unit) {
    val s=LocalStrings.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Paint each pane to the edge. Reserve only its exposed sides for
        // system UI, so a landscape navigation bar can span two backgrounds.
        val safe=WindowInsets.safeDrawing
        val padding=safe.asPaddingValues()
        val direction=LocalLayoutDirection.current
        val width=maxWidth-padding.calculateLeftPadding(direction)-padding.calculateRightPadding(direction)
        val height=maxHeight-padding.calculateTopPadding()-padding.calculateBottomPadding()
        val wide=width>=740.dp && width>=height && height>380.dp
        val tall=width>=520.dp && height>=940.dp && height>width
        val coverInsets=safe.only(if(wide) WindowInsetsSides.Start+WindowInsetsSides.Vertical
            else WindowInsetsSides.Horizontal+WindowInsetsSides.Top)
        val recordsInsets=safe.only(if(wide) WindowInsetsSides.End+WindowInsetsSides.Vertical
            else WindowInsetsSides.Horizontal+WindowInsetsSides.Bottom)
        val spacious=wide || tall
        val compact=height<520.dp
        val hero:@Composable ()->Unit = {
            Image(painterResource(R.drawable.landscape),contentDescription=null,contentScale=androidx.compose.ui.layout.ContentScale.Fit,
                modifier=Modifier.widthIn(max=324.dp).fillMaxWidth(.86f).heightIn(max=if(compact) 125.dp else 236.dp).aspectRatio(300f/206f))
        }
        val entry:@Composable ()->Unit = {
            Column(horizontalAlignment=Alignment.CenterHorizontally) {
                Text(s(R.string.new_recording),fontSize=if(spacious) 35.sp else if(s.language==UiLanguage.English) 21.sp else 25.sp,
                    fontFamily=Mincho,fontWeight=FontWeight.Bold,
                    letterSpacing=if(s.language==UiLanguage.English) 0.sp else 3.sp)
                RecordingLanguages(spacious)
                Button(onClick=start,shape=actionShape,
                    contentPadding=PaddingValues(horizontal=if(width<380.dp) 10.dp else 24.dp,vertical=10.dp),
                    modifier=Modifier.motionSource(MIC_SOURCE)
                    .heightIn(min=54.dp).widthIn(min=168.dp)) {
                    Icon(painterResource(R.drawable.ic_mic),null,Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if(configured) s(R.string.start) else s(R.string.setup_key),
                        fontSize=if(width<380.dp && s.language==UiLanguage.English) 15.sp else 17.sp)
                }
            }
        }
        val records:@Composable (Modifier)->Unit = { m ->
            Column(m.windowInsetsPadding(recordsInsets).padding(bottom=dockSpace()-10.dp)
                .padding(horizontal=if(spacious) 36.dp else 18.dp,vertical=if(spacious) 30.dp else 12.dp)) {
                Text(s(R.string.recent),Modifier.fillMaxWidth().padding(vertical=8.dp),fontFamily=Mincho,
                    fontWeight=FontWeight.Bold,fontSize=if(spacious) 26.sp else 21.sp)
                HorizontalDivider(Modifier.padding(top=8.dp),color=Muted)
                if(notes.isEmpty()) {
                    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
                        horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center) {
                        Text(s(R.string.empty_quote),fontFamily=Mincho,color=Sepia,fontSize=22.sp)
                        Text(s(R.string.empty_subtitle),fontSize=16.sp,modifier=Modifier.padding(top=10.dp))
                        Spacer(Modifier.height(24.dp))
                        Text(s(R.string.empty_hint),fontSize=13.sp,color=Muted)
                    }
                } else LazyColumn(Modifier.weight(1f)) {
                    items(notes.take(3),key={it.id}) { note ->
                        RecordRow(note,wide,{open(note.id)},{manage(note)},
                            folders.find { it.id==note.folderId }?.name)
                        HorizontalDivider(color=Rule)
                    }
                }
                if(height>=420.dp) Text(s(if(configured) R.string.home_region else R.string.home_local),
                    fontSize=12.sp,color=Muted,modifier=Modifier.padding(top=10.dp))
            }
        }
        when {
            spacious -> {
                val cover: @Composable (Modifier) -> Unit = { panel ->
                    Column(panel.background(Margin).windowInsetsPadding(coverInsets)
                        .verticalScroll(rememberScrollState()).padding(26.dp),
                        horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center) {
                        Text(s.date(System.currentTimeMillis(),R.string.home_date),color=Muted,letterSpacing=1.sp)
                        Spacer(Modifier.height(24.dp))
                        hero()
                        Spacer(Modifier.height(16.dp))
                        entry()
                    }
                }
                if (wide) Row(Modifier.fillMaxSize()) {
                    cover(Modifier.weight(.4f).fillMaxHeight())
                    VerticalDivider(color=Rule)
                    records(Modifier.weight(.6f).fillMaxHeight())
                } else Column(Modifier.fillMaxSize()) {
                    cover(Modifier.fillMaxWidth().heightIn(max=height*.58f+padding.calculateTopPadding()))
                    HorizontalDivider(color=Rule)
                    records(Modifier.weight(1f).fillMaxWidth())
                }
            }
            else -> Column {
                Row(Modifier.fillMaxWidth().background(Margin).windowInsetsPadding(coverInsets)
                    .padding(16.dp),verticalAlignment=Alignment.CenterVertically) {
                    if(!compact && width>=320.dp) Box(Modifier.weight(.82f),contentAlignment=Alignment.Center){hero()}
                    Box(Modifier.weight(1.2f),contentAlignment=Alignment.Center){entry()}
                }
                records(Modifier.weight(1f).fillMaxWidth())
            }
        }
    }
}

@Composable fun Settings(app:App,current:Credentials?,close:()->Unit) {
    val s=LocalStrings.current
    var key by remember { mutableStateOf("") }
    var space by remember { mutableStateOf(current?.space ?: "") }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var remove by remember { mutableStateOf(false) }
    var carry by remember { mutableStateOf(false) }
    val scope=rememberCoroutineScope()
    fun apply(test:Boolean) {
        if(busy) return
        busy=true
        scope.launch {
            try {
                val secret=key.trim().ifEmpty { current?.key.orEmpty() }
                val cred=Credentials(secret,space.trim(),
                    if(current!=null && (carry || (secret==current.key && space.trim()==current.space))) current.owner
                    else ownerFor(secret,space.trim()))
                if(test) {
                    val start=SystemClock.elapsedRealtime()
                    withContext(Dispatchers.IO) { Cloud(cred).checkKey() }
                    status=s(R.string.test_ok,SystemClock.elapsedRealtime()-start)
                } else {
                    if(current?.key!=cred.key || current.space!=cred.space) app.switch(cred)
                    close()
                }
            } catch(e:Exception){status=if(e is IllegalArgumentException) s(R.string.check_key) else s.status(readable(e))}
            finally {busy=false}
        }
    }
    AlertDialog(onDismissRequest={if(!busy)close()},properties=DialogProperties(securePolicy=SecureFlagPolicy.SecureOn),
        title={Text(s(R.string.connect),fontFamily=Mincho,fontWeight=FontWeight.SemiBold)},
        text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)){
            Text(s(R.string.region),color=Sepia,fontWeight=FontWeight.SemiBold)
            Text(s(R.string.key_explanation))
            OutlinedTextField(key,{key=it;status=""},Modifier.fillMaxWidth(),singleLine=true,enabled=!busy,
                visualTransformation=PasswordVisualTransformation(),label={Text(if(current==null) s(R.string.api_key) else s(R.string.saved_key))})
            OutlinedTextField(space,{space=it;status=""},Modifier.fillMaxWidth(),singleLine=true,enabled=!busy,
                label={Text(s(R.string.workspace))},supportingText={ Text(s(R.string.workspace_hint)) })
            if(current!=null && (key.isNotBlank() || space!=current.space)) Row(verticalAlignment=Alignment.CenterVertically) {
                Checkbox(carry,{carry=it})
                Text(s(R.string.carry),fontSize=13.sp)
            }
            Text(s(R.string.test_info),fontSize=13.sp)
            Row {
                TextButton(enabled=!busy,onClick={apply(true)}){Text(s(R.string.test_connection))}
                if(current!=null) TextButton(enabled=!busy,onClick={remove=true}){Text(s(R.string.delete_key),color=Color(0xFF9F3426))}
            }
            if(busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if(status.isNotBlank()) Text(status,color=Sepia)
        }},
        confirmButton={Button(enabled=!busy && (current!=null || key.isNotBlank()),onClick={apply(false)}) {Text(s(R.string.save_settings))}},
        dismissButton={TextButton(onClick=close,enabled=!busy) {Text(s(R.string.cancel))}})
    if(remove) AlertDialog(onDismissRequest={remove=false},title={Text(s(R.string.delete_key_question))},
        text={Text(s(R.string.delete_key_hint))},
        confirmButton={TextButton(onClick={remove=false;scope.launch { app.switch(null);close() }}){Text(s(R.string.delete))}},
        dismissButton={TextButton(onClick={remove=false}){Text(s(R.string.cancel))}})
}
