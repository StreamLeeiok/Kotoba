package app.kotoba

import android.os.Build
import androidx.core.content.edit
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import dev.chrisbanes.haze.HazeState
import kotlin.math.roundToInt

// A bound audio notebook with a waveform cut out of the cover.
private val archiveIcon=ImageVector.Builder("Archive",24.dp,24.dp,24f,24f).apply {
    addPath(PathParser().parsePathString(
        "M6,2 H18 Q21,2 21,5 V17 Q21,18 20,18 H7 Q5,18 5,19.3 Q5,20.5 7,20.5 H20 V22 H6.5 Q3,22 3,19 V5 Q3,2 6,2 Z "+
        "M7,9 a1,1 0 0,1 2,0 v2 a1,1 0 0,1 -2,0 Z "+
        "M11,6 a1,1 0 0,1 2,0 v8 a1,1 0 0,1 -2,0 Z "+
        "M15,8 a1,1 0 0,1 2,0 v4 a1,1 0 0,1 -2,0 Z"
    ).toNodes(),pathFillType=PathFillType.EvenOdd,fill=SolidColor(Color.Black))
}.build()

internal enum class Page(@androidx.annotation.StringRes val title:Int,val icon:ImageVector) {
    Home(R.string.home,Icons.Default.Home),
    Records(R.string.library,archiveIcon),
    Preferences(R.string.settings,Icons.Default.Settings)
}

private val glide=CubicBezierEasing(.26f,0f,.13f,1f)
private val dockGap=14.dp
@Composable private fun dockHeight()=64.dp + (with(LocalDensity.current){16.sp.toDp()}-16.dp).coerceAtLeast(0.dp)
@Composable internal fun dockSpace()=dockHeight()+dockGap+10.dp

@Composable internal fun MainPages(
    page:Page, select:(Page)->Unit, covered:Boolean, blur:Boolean, origins:Map<Page,Origins>,
    content:@Composable (Page)->Unit
) {
    // Keep the three bounded, lazy viewports in memory. Stagger creation after
    // first paint, and skip all speculative layout while recording or reading.
    var mounted by remember { mutableStateOf(setOf(page)) }
    LaunchedEffect(page,covered) {
        // An early jump across two tabs also needs the intervening page.
        if(page !in mounted) mounted=Page.entries.toSet()
        if(!covered) for(item in Page.entries) if(item !in mounted) {
            delay(480)
            mounted=mounted+item
        }
    }
    val position=animateFloatAsState(page.ordinal.toFloat(),tween(410,easing=glide),label="Page slide")
    val glass=rememberGlass(blur)
    Box(Modifier.fillMaxSize().then(if(covered) Modifier.clearAndSetSemantics {} else Modifier)) {
        // Keep the moving pages and the dock on separate layers.
        // A single animated position drives both the viewport and the marker.
        // A new tap retargets from the current position, even halfway through a slide.
        Box(Modifier.fillMaxSize().clipToBounds().glassSource(glass)) {
            for(item in Page.entries) key(item) {
                if(item in mounted || page !in mounted) {
                    val accessibility=if(item==page) Modifier else Modifier.clearAndSetSemantics {}
                    CompositionLocalProvider(LocalOrigins provides origins.getValue(item)) {
                        Box(Modifier.fillMaxSize().then(accessibility).graphicsLayer {
                            translationX=(item.ordinal-position.value)*size.width
                        }.background(Paper)) { content(item) }
                    }
                }
            }
        }
        // Only the dock accepts touches while controls on another page slide past.
        val sliding by remember(page) { derivedStateOf { position.value!=page.ordinal.toFloat() } }
        if(sliding) Box(Modifier.matchParentSize().pointerInput(Unit) {
            awaitPointerEventScope { while(true) awaitPointerEvent() }
        })
        AnimatedVisibility(!covered,Modifier.align(Alignment.BottomCenter),
            enter=fadeIn(tween(180)),exit=fadeOut(tween(110))) {
            Dock(page,select,position,glass)
        }
    }
}

@Composable private fun Dock(page:Page,select:(Page)->Unit,position:State<Float>,glass:HazeState?) {
    val s=LocalStrings.current
    val shape=CircleShape
    Box(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal+WindowInsetsSides.Bottom))
        .padding(start=14.dp,end=14.dp,bottom=dockGap)
        .widthIn(max=328.dp).fillMaxWidth().height(dockHeight())
        .frost(glass,Glass.Dock,shape)) {
        BoxWithConstraints(Modifier.fillMaxSize().padding(5.dp)) {
            val step=maxWidth/Page.entries.size
            Box(Modifier.offset { IntOffset((step.toPx()*position.value).roundToInt(),0) }
                .width(step).fillMaxHeight()
                .glassSelection(shape))
            Row(Modifier.fillMaxSize().selectableGroup()) {
                for(item in Page.entries) {
                    val active=item==page
                    val ink by animateColorAsState(if(active) Sepia else Muted,tween(200),label="Tab tint")
                    Column(Modifier.weight(1f).fillMaxHeight().clip(shape)
                        .selectable(selected=active,role=Role.Tab,
                            interactionSource=null,indication=null) { if(!active) select(item) },
                        horizontalAlignment=Alignment.CenterHorizontally,
                        verticalArrangement=Arrangement.spacedBy(2.dp,Alignment.CenterVertically)) {
                        Icon(item.icon,contentDescription=null,modifier=Modifier.size(23.dp),tint=ink)
                        Text(s(item.title),fontSize=12.sp,lineHeight=16.sp,maxLines=1,color=ink,
                            fontWeight=if(active) FontWeight.Bold else FontWeight.Medium)
                    }
                }
            }
        }
    }
}

@Composable internal fun PreferencesPage(app:App,configured:Boolean,configure:()->Unit,
                                         chooseLanguage:(UiLanguage)->Unit,blur:Boolean,setBlur:(Boolean)->Unit) {
    val s=LocalStrings.current
    val prefs=remember { app.getSharedPreferences("options",0) }
    var compress by remember { mutableStateOf(prefs.getBoolean("compress",false)) }
    val safe=WindowInsets.safeDrawing
    BoxWithConstraints(Modifier.fillMaxSize()
        .windowInsetsPadding(safe.only(WindowInsetsSides.Horizontal+WindowInsetsSides.Top)),
        contentAlignment=Alignment.TopCenter) {
        val wide=maxWidth>=620.dp
        // The viewport reaches the physical bottom. Only the end of the scrolling
        // content needs clearance for the floating dock and system navigation.
        Column(Modifier.widthIn(max=792.dp).fillMaxSize()
            .verticalScroll(rememberScrollState())
            .windowInsetsPadding(safe.only(WindowInsetsSides.Bottom))
            .padding(horizontal=if(wide) 36.dp else 20.dp)
            .padding(top=if(wide) 26.dp else 20.dp,bottom=dockSpace()+8.dp)) {
            Text(s(R.string.preferences),fontFamily=Mincho,fontWeight=FontWeight.Bold,fontSize=if(wide) 28.sp else 23.sp)
            LanguageSelector(s(R.string.ui_language),s.language,chooseLanguage)
            Column(Modifier.fillMaxWidth().clip(actionShape).background(Margin).padding(20.dp),
                verticalArrangement=Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Text(s(R.string.provider),Modifier.weight(1f).padding(end=8.dp),fontSize=if(wide) 19.sp else 16.sp,fontWeight=FontWeight.SemiBold)
                    Text(if(configured) s(R.string.connected) else s(R.string.not_connected),fontSize=13.sp,color=Sepia)
                }
                Text(s(R.string.provider_summary),
                    color=Muted,fontSize=14.sp,lineHeight=22.sp)
                Button(onClick=configure,shape=actionShape) { Text(s(R.string.manage_key)) }
            }
            Section(s(R.string.live_review))
            Option(s(R.string.compress),compress,
                s(R.string.review_usage,if(compress) "129 MB (48 kbit/s)" else "688 MB")) {
                compress=it
                prefs.edit { putBoolean("compress",it) }
            }
            if(Build.VERSION.SDK_INT>=31) {
                Section(s(R.string.appearance))
                Option(s(R.string.blur),blur,s(R.string.blur_hint),setBlur)
            }
        }
    }
}

@Composable internal fun LanguageSelector(label:String,current:UiLanguage,choose:(UiLanguage)->Unit) {
    Column(Modifier.padding(top=18.dp,bottom=20.dp)) {
        Text(label,fontSize=14.sp,color=Sepia,fontWeight=FontWeight.SemiBold)
        Row(Modifier.padding(top=8.dp).fillMaxWidth().clip(actionShape).background(Margin)
            .selectableGroup().padding(4.dp)) {
            for(option in UiLanguage.entries) {
                val selected=option==current
                Box(Modifier.weight(1f).clip(actionShape)
                    .background(if(selected) Sepia else Color.Transparent)
                    .selectable(selected=selected,role=Role.RadioButton) { if(!selected) choose(option) }
                    .heightIn(min=48.dp).padding(vertical=6.dp),contentAlignment=Alignment.Center) {
                    Text(option.nativeName,fontSize=15.sp,color=if(selected) Paper else Brown,
                        fontWeight=if(selected) FontWeight.SemiBold else FontWeight.Normal)
                }
            }
        }
    }
}

@Composable private fun Section(title:String) {
    Text(title,Modifier.padding(top=26.dp,bottom=10.dp),fontSize=14.sp,color=Sepia,fontWeight=FontWeight.SemiBold)
    HorizontalDivider(color=Rule)
}

@Composable private fun Option(title:String,checked:Boolean,detail:String,change:(Boolean)->Unit) {
    Row(Modifier.fillMaxWidth().toggleable(checked,role=Role.Switch,onValueChange=change)
        .padding(vertical=12.dp),verticalAlignment=Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end=16.dp)) {
            Text(title,fontSize=17.sp,fontWeight=FontWeight.Medium)
            Text(detail,Modifier.padding(top=6.dp),fontSize=14.sp,lineHeight=22.sp,color=Muted)
        }
        Switch(checked,onCheckedChange=null)
    }
}
