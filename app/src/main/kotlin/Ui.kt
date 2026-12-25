package io.github.orkuntarlaci.sade

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch

object Ink {
    val text = Color(0xFFF2F2F2)
    val soft = Color(0xFF9A9A9A)
    val line = Color(0xFF2A2A2A)
    val field = Color(0xFF1E1E1E)
    val sheet = Color(0xFF171717)
    val header = Color(0xFF0B2545)
    val accent = Color(0xFF6FA8DC)
    val warn = Color(0xFFE5261F)
    val dot = Color(0xFFFF5A4F)
}

val LocalSettings = staticCompositionLocalOf { Settings() }
val LocalDots = compositionLocalOf<State<Set<String>>?> { null }

/** Bütün ekranların ortak kökü. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SadeTheme(content: @Composable () -> Unit) {
    val app = LocalContext.current.app
    val settings by app.settings.flow.collectAsStateWithLifecycle()
    val dots = DotsService.packages.collectAsStateWithLifecycle()
    CompositionLocalProvider(
        LocalSettings provides settings,
        LocalDots provides dots,
        LocalIndication provides PressLight,
        LocalOverscrollFactory provides null,
        content = content,
    )
}

/** Basılan yerde hafif bir aydınlanma. */
private object PressLight : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = Node(interactionSource)
    override fun equals(other: Any?) = other === this
    override fun hashCode() = 1

    private class Node(private val source: InteractionSource) : Modifier.Node(), DrawModifierNode {
        private var pressed = false
        override fun onAttach() {
            coroutineScope.launch {
                source.interactions.collect {
                    when (it) {
                        is PressInteraction.Press -> pressed = true
                        is PressInteraction.Release, is PressInteraction.Cancel -> pressed = false
                        else -> return@collect
                    }
                    invalidateDraw()
                }
            }
        }

        override fun ContentDrawScope.draw() {
            drawContent()
            if (pressed) drawRoundRect(Color.White.copy(alpha = 0.10f), cornerRadius = CornerRadius(12.dp.toPx()))
        }
    }
}

@Composable
fun Label(
    text: String,
    modifier: Modifier = Modifier,
    size: Int = 15,
    color: Color = Ink.text,
    weight: FontWeight = FontWeight.Normal,
    italic: Boolean = false,
    align: TextAlign = TextAlign.Start,
    lines: Int = Int.MAX_VALUE,
) = BasicText(
    text, modifier,
    style = TextStyle(
        color = color, fontSize = size.sp, fontWeight = weight, textAlign = align,
        fontStyle = if (italic) FontStyle.Italic else FontStyle.Normal,
    ),
    maxLines = lines, overflow = TextOverflow.Ellipsis,
)

@Composable
fun Glyph(icon: ImageVector, description: String?, modifier: Modifier = Modifier, size: Dp = 22.dp, tint: Color = Ink.text) = Image(
    rememberVectorPainter(icon), description, modifier.size(size), colorFilter = ColorFilter.tint(tint),
)

/** Parmak için en az 48 dp alanlı ikon düğmesi. */
@Composable
fun IconButton(icon: ImageVector, description: String, modifier: Modifier = Modifier, tint: Color = Ink.text, onClick: () -> Unit) = Box(
    modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick),
    contentAlignment = Alignment.Center,
) { Glyph(icon, description, tint = tint) }

@Composable
fun rememberIcon(entry: AppEntry): ImageBitmap? {
    val icons = LocalContext.current.app.icons
    val s = LocalSettings.current
    val size = maxOf(s.iconSize, s.dockIcon, s.topIcon)
    val start = remember(entry, s.iconShape, size) { icons.peek(entry, s.iconShape) }
    val bitmap by produceState(start, entry, s.iconShape, size) {
        value = start ?: icons.load(entry, s.iconShape)
    }
    return bitmap
}

@Composable
fun AppIcon(entry: AppEntry, size: Dp, modifier: Modifier = Modifier) {
    val bitmap = rememberIcon(entry)
    val dot = entry.shortcut == null && LocalSettings.current.dots && LocalDots.current?.value?.contains(entry.packageName) == true
    Box(modifier.size(size)) {
        if (bitmap != null) Image(bitmap, null, Modifier.matchParentSize())
        if (dot) Box(Modifier.align(Alignment.TopEnd).size(size * 0.22f).background(Ink.dot, CircleShape))
    }
}
