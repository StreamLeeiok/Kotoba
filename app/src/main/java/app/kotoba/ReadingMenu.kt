package app.kotoba

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.util.lerp
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.chrisbanes.haze.HazeState
import kotlinx.coroutines.CompletableDeferred

@Composable
internal fun PaperMenu(expanded: Boolean, dismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    DropdownMenu(
        expanded = expanded, onDismissRequest = dismiss,
        modifier = Modifier.width(248.dp), offset = DpOffset(0.dp, 4.dp),
        shape = RoundedCornerShape(18.dp), containerColor = Paper,
        border = BorderStroke(1.dp, Rule), tonalElevation = 0.dp, shadowElevation = 4.dp,
        content = content
    )
}

@Composable
internal fun PaperMenuItem(
    label: String, leadingIcon: @Composable () -> Unit, enabled: Boolean = true,
    trailingIcon: (@Composable () -> Unit)? = null, onClick: () -> Unit
) {
    DropdownMenuItem(
        modifier = Modifier.padding(horizontal = 7.dp).clip(actionShape).heightIn(min = 56.dp),
        text = { Text(label, fontFamily = Sans, fontSize = 16.sp, fontWeight = FontWeight.Medium) },
        leadingIcon = leadingIcon, trailingIcon = trailingIcon,
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
        colors = MenuDefaults.itemColors(textColor = Brown, disabledTextColor = Muted.copy(alpha = .56f)),
        enabled = enabled, onClick = onClick
    )
}

@Composable
internal fun PaperMenuDivider() {
    HorizontalDivider(Modifier.padding(horizontal = 18.dp, vertical = 4.dp), color = Rule)
}

private fun lineIcon(name: String, path: String) =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
        addPath(PathParser().parsePathString(path).toNodes(), stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.8f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
    }.build()

private val summaryIcon = lineIcon("Summary",
    "M3 6H11 M3 12H13 M3 18H19 M18 2Q18 7 23 7Q18 7 18 12Q18 7 13 7Q18 7 18 2Z")
private val exportIcon = lineIcon("Export",
    "M12 15V3 M7 8L12 3L17 8 M4 13V19Q4 21 6 21H18Q20 21 20 19V13")
private val infoIcon = lineIcon("Details",
    "M12 3A9 9 0 1 0 12 21A9 9 0 1 0 12 3Z M11 11H12V16H13 M12 7.5V7.7")
private val fileIcons = mapOf(
    "m4a" to lineIcon("Audio", "M4 10V14 M8 6V18 M12 3V21 M16 8V16 M20 10V14"),
    "txt" to lineIcon("Text", "M4 5H20 M4 10H17 M4 15H20 M4 20H12"),
    "md" to lineIcon("Markdown", "M10 3L6 21 M18 3L14 21 M4 9H21 M3 15H20"),
    "pdf" to lineIcon("Document", "M5 3H14L19 8V21H5Z M14 3V8H19 M8 12H16 M8 16H14"),
    "srt" to lineIcon("Subtitles", "M3 5H21V19H3Z M6 12H8 M11 12H18 M6 15H13 M16 15H18")
)

@Composable
private fun MenuMark(icon: ImageVector, enabled: Boolean = true) {
    Box(Modifier.size(36.dp).alpha(if (enabled) 1f else .4f), contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.size(32.dp).padding(6.dp), tint = Sepia)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RecordingOptions(
    app: App, note: Note, hasText: Boolean, reviewed: Boolean, glass: HazeState?,
    onSummary: () -> Unit, onDetails: () -> Unit, onExport: (String, String) -> Unit
) {
    val s = LocalStrings.current
    val states by app.summaries.state.collectAsStateWithLifecycle()
    val busy = states[note.id]?.busy == true
    var expanded by remember(note.id) { mutableStateOf(false) }
    val press = remember { MutableInteractionSource() }
    val pressed by press.collectIsPressedAsState()
    val highlight = animateFloatAsState(if (pressed || expanded) 1f else 0f, tween(130), label = "Menu button")
    CompositionLocalProvider(LocalRippleConfiguration provides null) {
        Box {
            IconButton(onClick = { expanded = true }, interactionSource = press,
                modifier = Modifier.drawBehind {
                    drawCircle(Sepia, radius = 18.dp.toPx(), alpha = .095f * highlight.value)
                }) {
                if (busy) CircularProgressIndicator(Modifier.size(34.dp), color = Sepia, strokeWidth = 1.5.dp)
                Icon(Icons.Default.MoreVert, s(R.string.record_options), tint = Sepia)
            }
            if (expanded) RecordingMenuWindow(onClosed = { expanded = false }) { close ->
                var formats by remember { mutableStateOf(false) }
                RecordingMenuPages(formats, glass, dismiss = { close {} }) { showFormats ->
                    if (!showFormats) {
                        PaperMenuItem(s(R.string.summary), leadingIcon = {
                            if (busy) Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(Modifier.size(20.dp), color = Sepia, strokeWidth = 2.dp)
                            } else MenuMark(summaryIcon)
                        }) { close(onSummary) }
                        PaperMenuItem(s(R.string.export), leadingIcon = { MenuMark(exportIcon) },
                            trailingIcon = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = Muted) }) {
                            formats = true
                        }
                        PaperMenuDivider()
                        PaperMenuItem(s(R.string.details), leadingIcon = { MenuMark(infoIcon) }) { close(onDetails) }
                    } else {
                        PaperMenuItem(s(R.string.export), leadingIcon = {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, s(R.string.back), tint = Sepia)
                        }, trailingIcon = {
                            Text(s(if (reviewed) R.string.final_version else R.string.live_version),
                                fontSize = 12.sp, color = Muted)
                        }) { formats = false }
                        PaperMenuDivider()
                        extensions.forEach { (ext, mime) ->
                            val enabled = if (ext == "m4a") note.duration > 0 else hasText
                            PaperMenuItem(if (ext == "md") "Markdown" else ext.uppercase(),
                                leadingIcon = { MenuMark(fileIcons.getValue(ext), enabled) }, enabled = enabled) {
                                close { onExport(ext, mime) }
                            }
                        }
                    }
                }
            }
        }
    }
}

// The 10 dp shadow gutter leaves a 4 dp gap between the button and the card.
private class RecordingMenuPosition(private val gutter: Int, private val gap: Int) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize
    ): IntOffset {
        val left = if (layoutDirection == LayoutDirection.Ltr)
            anchorBounds.right + gutter - popupContentSize.width else anchorBounds.left - gutter
        return IntOffset(
            left.coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0)),
            (anchorBounds.bottom + gap - gutter).coerceIn(0, (windowSize.height - popupContentSize.height).coerceAtLeast(0))
        )
    }
}

@Composable
private fun RecordingMenuWindow(
    onClosed: () -> Unit, content: @Composable (close: (() -> Unit) -> Unit) -> Unit
) {
    val density = LocalDensity.current
    val position = remember(density) {
        with(density) { RecordingMenuPosition(10.dp.roundToPx(), 4.dp.roundToPx()) }
    }
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    val close: (() -> Unit) -> Unit = { action -> if (pending == null) pending = action }
    Popup(
        popupPositionProvider = position, onDismissRequest = { close {} },
        properties = PopupProperties(focusable = true)
    ) {
        // Start on the popup's own frame clock after the window is attached. Keep
        // the frosted layer and any pending selection alive through the last frame.
        // A transparent layer can be culled. Draw at minimum opacity for the
        // first frame so the renderer prepares the blur before motion starts.
        val reveal = remember { Animatable(1f / 255f) }
        val positioned = remember { CompletableDeferred<Unit>() }
        val layoutDirection = LocalLayoutDirection.current
        val closing = pending != null
        LaunchedEffect(closing) {
            if (closing) {
                reveal.animateTo(0f, tween(180, easing = FastOutSlowInEasing))
                onClosed()
                pending?.invoke()
            } else {
                positioned.await()
                withFrameNanos { }
                reveal.animateTo(1f, tween(230, easing = CubicBezierEasing(.22f, .06f, .32f, 1f)))
            }
        }
        Box(Modifier.width(268.dp)
            .onGloballyPositioned { positioned.complete(Unit) }
            .semantics { dismiss { close {}; true } }
            .graphicsLayer {
                val p = reveal.value
                val anchor = (34.dp.toPx() / size.width.coerceAtLeast(1f)).coerceIn(0f, 1f)
                transformOrigin = TransformOrigin(if (layoutDirection == LayoutDirection.Ltr) 1f - anchor else anchor, 0f)
                scaleX = lerp(.81f, 1f, p)
                scaleY = scaleX
                translationY = -10.dp.toPx() * (1f - p)
                alpha = p
            }
        ) {
            Box(Modifier.verticalScroll(rememberScrollState())) { content(close) }
            if (closing) Spacer(Modifier.matchParentSize().pointerInput(Unit) {})
        }
    }
}

// Changing the outline keeps the blur in screen coordinates, with no per-frame
// remeasure of the popup. The inset leaves a thin rim around the frosted surface.
private class MenuClip(val bottom: Int, val inset: Float = 0f) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val radius = with(density) { 18.dp.toPx() } - inset
        val bounds = Rect(inset, inset, size.width - inset, bottom - inset)
        return Outline.Rounded(RoundRect(bounds, CornerRadius(radius)))
    }
}

@Composable
private fun RecordingMenuPages(
    formats: Boolean, glass: HazeState?, dismiss: () -> Unit, content: @Composable ColumnScope.(Boolean) -> Unit
) {
    val target = if (formats) 1f else 0f
    val position = animateFloatAsState(target, tween(200, easing = LinearEasing), label = "Recording menu")
    val moving by remember(target) { derivedStateOf { position.value != target } }
    // Both pages are ready when the menu opens. A constant window size avoids a
    // WindowManager resize and a new surface buffer for every frame of the slide.
    Layout(modifier = Modifier.pointerInput(Unit) {
        detectTapGestures { at ->
            val edge = 10.dp.toPx()
            if (at.x < edge || at.x >= size.width - edge || at.y < edge || at.y >= size.height - edge) dismiss()
        }
    }.padding(10.dp), content = {
        Box(Modifier.testTag("recording-menu-paper").background(glassEdge))
        Box(Modifier.testTag("recording-menu-backdrop").frostFill(glass, Glass.Menu))
        for (page in listOf(false, true)) {
            val visible = if (page == formats) Modifier else Modifier.clearAndSetSemantics {}
            Column(visible.fillMaxWidth().padding(vertical = 8.dp)) { content(page) }
        }
        Spacer(Modifier.pointerInput(Unit) { detectTapGestures { dismiss() } })
        Spacer(Modifier.pointerInput(Unit) {})
    }) { items, constraints ->
        val main = items[2].measure(constraints)
        val export = items[3].measure(constraints)
        val width = maxOf(main.width, export.width)
        val fullHeight = maxOf(main.height, export.height)
        val height = if (formats) export.height else main.height
        val full = Constraints.fixed(width, fullHeight)
        val paper = items[0].measure(full)
        val backdrop = items[1].measure(full)
        val outside = items[4].measure(Constraints.fixed(width, fullHeight - height))
        val guard = items[5].measure(full)
        fun paperHeight() = lerp(main.height, export.height, FastOutSlowInEasing.transform(position.value))
        layout(width, fullHeight) {
            paper.placeWithLayer(0, 0) {
                clip = true
                shape = MenuClip(paperHeight())
                shadowElevation = Glass.Menu.lift.toPx()
                ambientShadowColor = Brown
                spotShadowColor = Brown
            }
            backdrop.placeWithLayer(0, 0) {
                clip = true
                shape = MenuClip(paperHeight(), 1.dp.toPx())
            }
            fun placePage(page: Placeable, entering: Boolean) {
                page.placeWithLayer(0, 0) {
                    val progress = if (formats) position.value else 1f - position.value
                    // The two labels sharing a row should never be legible at the same time.
                    val phase = ((progress - .36f) / .64f).coerceIn(0f, 1f)
                    val exit = (progress / .36f).coerceIn(0f, 1f)
                    alpha = if (entering) LinearOutSlowInEasing.transform(phase) else 1f - exit
                    val direction = if (formats) 1 else -1
                    translationX = direction * if (entering) 12.dp.toPx() * (1f - alpha) else -8.dp.toPx() * exit
                    val bottom = paperHeight()
                    clip = page.height > bottom
                    if (clip) shape = GenericShape { bounds, _ ->
                        addRect(Rect(0f, 0f, bounds.width, bottom.toFloat()))
                    }
                }
            }
            if (moving) placePage(if (formats) main else export, entering = false)
            placePage(if (formats) export else main, entering = true)
            outside.place(0, height)
            // During the transition a repeated tap must never choose a file type.
            if (moving) guard.place(0, 0)
        }
    }
}
