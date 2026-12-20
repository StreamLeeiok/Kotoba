package app.kotoba

import android.animation.ValueAnimator
import android.app.Activity
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.core.animation.doOnEnd

internal const val MIC_SOURCE="record-button"

// Android 12+ already supplies a startup window. Animate that window out instead
// of inserting a second splash screen or delaying the first interactive frame.
@RequiresApi(31)
internal fun Activity.animateLaunch() {
    splashScreen.setOnExitAnimationListener { view ->
        val icon=view.iconView
        ValueAnimator.ofFloat(0f,1f).apply {
            duration=360
            addUpdateListener {
                val p=it.animatedValue as Float
                icon?.apply {
                    scaleX=1f-.13f*p
                    scaleY=scaleX
                    translationY=-height*.055f*p
                }
                view.alpha=1f-ramp(p,.10f,1f)
            }
            doOnEnd { view.remove() }
            start()
        }
    }
}

@Composable internal fun LaunchCurtain(ready:Boolean) {
    if(Build.VERSION.SDK_INT>=31) return
    var finished by rememberSaveable { mutableStateOf(false) }
    if(finished) return
    val progress=remember { Animatable(0f) }
    LaunchedEffect(ready) {
        if(ready) {
            progress.animateTo(1f,tween(360,easing=FastOutSlowInEasing))
            finished=true
        }
    }
    Box(Modifier.fillMaxSize().graphicsLayer { alpha=1f-progress.value }.background(Paper)
        .pointerInput(Unit) { awaitPointerEventScope { while(true) awaitPointerEvent() } },
        contentAlignment=Alignment.Center) {
        Image(painterResource(R.drawable.logo),null,Modifier.size(92.dp).graphicsLayer {
            scaleX=1f-progress.value*.13f
            scaleY=scaleX
            translationY=-size.height*.055f*progress.value
        })
    }
}

private fun ramp(value:Float,low:Float,high:Float)=((value-low)/(high-low)).coerceIn(0f,1f)

internal class Origin(val layer:GraphicsLayer) {
    var coordinates:LayoutCoordinates?=null
    fun visibleBounds():Rect? {
        val node=coordinates?.takeIf { it.isAttached } ?: return null
        return node.boundsInRoot().takeIf { !it.isEmpty && it.width>1 && it.height>1 }
    }
}

internal class Origins {
    val visible=mutableMapOf<String,Origin>()
}
internal val LocalOrigins=compositionLocalOf<Origins?> { null }

// Reuse the source drawing commands while the surface grows. No window
// screenshot, bitmap allocation or text reflow is needed on animation frames.
@Composable internal fun Modifier.motionSource(id:String):Modifier {
    val origins=LocalOrigins.current ?: return this
    val layer=rememberGraphicsLayer()
    val source=remember(id,layer) { Origin(layer) }
    DisposableEffect(id,origins,source) {
        origins.visible[id]=source
        onDispose { origins.visible.remove(id,source) }
    }
    return onGloballyPositioned { source.coordinates=it }.drawWithContent {
        layer.record { this@drawWithContent.drawContent() }
        drawLayer(layer)
    }
}

internal fun surfaceFrame(start:Rect,screen:Size,p:Float):Rect {
    val t=p.coerceIn(0f,1f)
    return androidx.compose.ui.geometry.lerp(start,Rect(Offset.Zero,screen),t)
}

private val OpenCurve=CubicBezierEasing(.28f,0f,.14f,1f)
private val ReturnCurve=CubicBezierEasing(.32f,0f,.24f,1f)

// Both pages keep their normal full-size layout. Only the paper boundary,
// source artwork and destination layer change during the transition.
@Composable internal fun ExpandingPage(
    sourceId:String,enterFromSource:Boolean,closing:Boolean=false,onClosed:()->Unit={},
    content:@Composable ()->Unit
) {
    val origins=LocalOrigins.current
    val mic=sourceId==MIC_SOURCE
    var entered by rememberSaveable { mutableStateOf(!enterFromSource) }
    val progress=remember { Animatable(if(entered) 1f else 0f) }
    val finish by rememberUpdatedState(onClosed)
    val source=remember(closing) { origins?.visible?.get(sourceId) }
    val start=remember(closing) { source?.visibleBounds() }
    val path=remember { Path() }
    LaunchedEffect(closing) {
        val end=if(closing) 0f else 1f
        if(progress.value!=end) {
            val duration=when {
                start==null -> 170
                closing -> 320
                mic -> 500
                else -> 420
            }
            progress.animateTo(end,tween(duration,easing=if(closing) ReturnCurve else OpenCurve))
        }
        if(closing) finish() else entered=true
    }
    Box(Modifier.fillMaxSize()
        .pointerInput(Unit) { awaitPointerEventScope { while(true) awaitPointerEvent() } }
        .drawWithContent {
            val p=progress.value
            if(p>=1f || start==null) {
                drawContent()
                return@drawWithContent
            }
            val frame=surfaceFrame(start,size,p)
            val lift=4f*p*(1f-p)
            val radius=12.dp.toPx()*(1f-p)+15.dp.toPx()*lift
            path.reset()
            path.addRoundRect(RoundRect(frame,CornerRadius(radius)))
            drawRect(Brown,alpha=.095f*lift)
            drawPath(path,Brown,alpha=.10f*lift,style=Stroke(2.dp.toPx()))
            clipPath(path) {
                // Keep the button and its growing background the same colour
                // until the old label has dissolved. The card follows the top edge.
                val surface=if(mic) lerp(Sepia,Paper,ramp(p,.30f,.82f)) else Paper
                drawRect(surface)
                val fade=if(mic) ramp(p,.03f,.30f) else ramp(p,.04f,.36f)
                val origin=source?.coordinates
                if(fade<1f && origin!=null && origin.isAttached && !source.layer.isReleased) {
                    val position=origin.positionInRoot()
                    val pivot=if(mic) start.center else start.topLeft
                    val to=if(mic) frame.center else frame.topLeft
                    val at=position+to-pivot
                    withTransform({
                        translate(at.x,at.y)
                        val factor=1f+p*.24f
                        scale(factor,factor,pivot-position)
                    }) { drawLayer(source.layer) }
                    drawRect(surface,alpha=fade)
                }
                if(mic && p>.23f && p<.73f) {
                    val opacity=ramp(p,.23f,.40f)*(1f-ramp(p,.53f,.73f))
                    for(i in -3..3) {
                        val beat=(p-.23f)*6.28f-i*.68f
                        val height=(8f+(4-kotlin.math.abs(i))*7f*(.6f+.4f*kotlin.math.sin(beat))).dp.toPx()
                        val x=frame.center.x+i*10.dp.toPx()
                        drawLine(Paper,Offset(x,frame.center.y-height/2),Offset(x,frame.center.y+height/2),
                            strokeWidth=4.dp.toPx(),cap=StrokeCap.Round,alpha=opacity)
                    }
                }
                this@drawWithContent.drawContent()
            }
        }) {
        Box(Modifier.fillMaxSize().graphicsLayer {
            val p=progress.value
            alpha=if(start==null) p else ramp(p,if(mic) .61f else .20f,if(mic) 1f else .80f)
            if(start!=null && !size.isEmpty()) {
                val frame=surfaceFrame(start,size,p)
                // Scale uniformly. The reader heading stays just inside the
                // moving top edge while the rest of the page is revealed.
                scaleX=if(mic) minOf(frame.width/size.width,frame.height/size.height)
                    else frame.width/size.width
                scaleY=scaleX
                translationX=frame.center.x-size.center.x
                translationY=if(mic) frame.center.y-size.center.y
                    else frame.top-(1f-scaleY)*size.height/2
            }
        }.background(Paper)
            // Both transcript lists draw to the bottom edge. Each page protects
            // its own controls and reserves space after the last caption.
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top))
        ) { content() }
        // Keep touches on the animating surface out of controls that are still moving.
        val moving by remember { derivedStateOf { progress.value<1f } }
        if(moving || closing) Box(Modifier.matchParentSize().clearAndSetSemantics {}
            .pointerInput(Unit) { awaitPointerEventScope { while(true) awaitPointerEvent() } })
    }
}
