package uk.jenis.organiser.nativeapp

import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlinx.coroutines.launch

internal val ink get() = Themes.current.ink
internal val paper get() = Themes.current.paper
internal val card get() = Themes.current.card
internal val line get() = Themes.current.line
internal val muted get() = Themes.current.muted
internal val quiet get() = Themes.current.quiet
internal val accent get() = Themes.current.accent
internal val danger get() = Themes.current.danger
internal val onInk get() = Themes.current.onInk
private val dangerTint get() = Themes.current.dangerTint

internal val cardShape = RoundedCornerShape(20.dp)
internal val rowShape = RoundedCornerShape(14.dp)
private val pillShape = RoundedCornerShape(23.dp)

private object PressTint : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = PressTintNode(interactionSource)
    override fun equals(other: Any?) = other === this
    override fun hashCode() = 1
}

private class PressTintNode(private val source: InteractionSource) : Modifier.Node(), DrawModifierNode {
    private var presses = 0

    override fun onAttach() {
        coroutineScope.launch {
            source.interactions.collect { interaction ->
                when (interaction) {
                    is PressInteraction.Press -> presses++
                    is PressInteraction.Release, is PressInteraction.Cancel -> presses = (presses - 1).coerceAtLeast(0)
                }
                invalidateDraw()
            }
        }
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        if (presses > 0) drawRect(Color(0x1f000000))
    }
}

@Composable
internal fun PlannerTheme(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalIndication provides PressTint) { PlannerOverlays(content) }
}

internal fun Modifier.surface(shape: Shape = cardShape): Modifier =
    shadow(3.dp, shape, clip = false, ambientColor = Color(0x33000000), spotColor = Color(0x33000000))
        .background(card, shape).border(1.dp, line, shape)

@Composable
internal fun Label(text: String, size: Int, colour: Color = ink, bold: Boolean = false, done: Boolean = false,
                   modifier: Modifier = Modifier, lines: Int = Int.MAX_VALUE) {
    BasicText(text = text, modifier = modifier, style = TextStyle(color = if (done) muted else colour, fontSize = size.sp,
        fontFamily = FontFamily.SansSerif, fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
        textDecoration = if (done) TextDecoration.LineThrough else TextDecoration.None),
        overflow = TextOverflow.Ellipsis, maxLines = lines)
}

@Composable
internal fun Caption(text: String, colour: Color = muted, modifier: Modifier = Modifier) {
    BasicText(text = text.uppercase(Locale.UK), modifier = modifier, style = TextStyle(color = colour, fontSize = 13.sp,
        fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, letterSpacing = 0.8.sp),
        overflow = TextOverflow.Ellipsis, maxLines = 1)
}

@Composable
internal fun Hint(text: String) {
    Label(text, 16, muted, modifier = Modifier.padding(vertical = 8.dp))
}

@Composable
private fun Pill(text: String, fill: Color, content: Color, onClick: () -> Unit) {
    Box(Modifier.heightIn(min = 46.dp).clip(pillShape).background(fill)
        .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 18.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center) { Label(text, 17, content, bold = true) }
}

@Composable
internal fun Action(text: String, selected: Boolean = false, onClick: () -> Unit) {
    Pill(text, if (selected) ink else quiet, if (selected) onInk else ink, onClick)
}

@Composable
internal fun Dropdown(options: List<String>, chosen: Int, open: Boolean, toggle: () -> Unit, choose: (Int) -> Unit) {
    val reveal = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
    LaunchedEffect(open) {
        if (open) {
            withFrameNanos { }
            reveal.bringIntoView()
        }
    }
    Column(Modifier.bringIntoViewRequester(reveal).width(IntrinsicSize.Max).clip(rowShape).background(quiet)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 46.dp).clickable(role = Role.DropdownList, onClick = toggle)
            .padding(horizontal = 18.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(24.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Label(options[chosen], 17, bold = true, modifier = Modifier.weight(1f))
            Label(if (open) "▴" else "▾", 17, muted)
        }
        if (open) options.forEachIndexed { index, option ->
            Row(Modifier.fillMaxWidth().heightIn(min = 46.dp).background(if (index == chosen) ink else quiet)
                .clickable(role = Role.Button) { choose(index) }.padding(horizontal = 18.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Label(option, 17, if (index == chosen) onInk else ink, bold = index == chosen)
            }
        }
    }
}

@Composable
internal fun DangerAction(text: String, filled: Boolean = false, onClick: () -> Unit) {
    Pill(text, if (filled) danger else dangerTint, if (filled) onInk else danger, onClick)
}

@Composable
internal fun ButtonRow(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
        verticalAlignment = Alignment.CenterVertically, content = content)
}

internal enum class Glyph { PREVIOUS, NEXT, ADD, SETTINGS }

@Composable
internal fun GlyphIcon(glyph: Glyph, colour: Color = ink, dp: Int = 20) {
    Canvas(Modifier.size(dp.dp)) {
        val unit = size.minDimension / 20f
        val width = 2.2f * unit
        fun stroke(x1: Float, y1: Float, x2: Float, y2: Float) =
            drawLine(colour, Offset(x1 * unit, y1 * unit), Offset(x2 * unit, y2 * unit), width, StrokeCap.Round)
        when (glyph) {
            Glyph.PREVIOUS, Glyph.NEXT -> {
                val tip = if (glyph == Glyph.PREVIOUS) 7f else 13f
                val tail = if (glyph == Glyph.PREVIOUS) 12.5f else 7.5f
                drawPath(Path().apply {
                    moveTo(tail * unit, 4.5f * unit); lineTo(tip * unit, 10f * unit); lineTo(tail * unit, 15.5f * unit)
                }, colour, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            Glyph.ADD -> { stroke(10f, 4f, 10f, 16f); stroke(4f, 10f, 16f, 10f) }
            Glyph.SETTINGS -> listOf(5f to 13f, 10f to 7f, 15f to 12f).forEach { (y, knob) ->
                stroke(3f, y, 17f, y)
                drawCircle(colour, 2.7f * unit, Offset(knob * unit, y * unit))
            }
        }
    }
}

@Composable
internal fun IconAction(glyph: Glyph, description: String, onClick: () -> Unit) {
    Box(Modifier.size(46.dp).clip(CircleShape).background(card).border(1.dp, line, CircleShape)
        .clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = description },
        contentAlignment = Alignment.Center) { GlyphIcon(glyph) }
}

@Composable
internal fun Tabs(options: List<String>, selected: String?, choose: (String) -> Unit) {
    Row(Modifier.clip(RoundedCornerShape(27.dp)).background(quiet).horizontalScroll(rememberScrollState()).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        options.forEach { option ->
            val active = option == selected
            val fill by animateColorAsState(if (active) ink else Color.Transparent, label = "tab")
            Box(Modifier.heightIn(min = 46.dp).clip(pillShape).background(fill)
                .selectable(active, role = Role.Tab) { choose(option) }.padding(horizontal = 18.dp),
                contentAlignment = Alignment.Center) { Label(option, 17, if (active) onInk else ink, bold = true) }
        }
    }
}

@Composable
internal fun Tick(checked: Boolean, description: String, colour: Color = ink, toggle: () -> Unit) {
    Box(Modifier.size(48.dp).clip(CircleShape).toggleable(checked, role = Role.Checkbox) { toggle() }
        .semantics { contentDescription = description }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(26.dp)) {
            val edge = 2.2.dp.toPx()
            if (checked) {
                drawCircle(colour)
                drawPath(Path().apply {
                    moveTo(size.width * 0.28f, size.height * 0.52f)
                    lineTo(size.width * 0.44f, size.height * 0.68f)
                    lineTo(size.width * 0.73f, size.height * 0.36f)
                }, onInk, style = Stroke(edge, cap = StrokeCap.Round, join = StrokeJoin.Round))
            } else drawCircle(colour, (size.minDimension - edge) / 2, style = Stroke(edge))
        }
    }
}

@Composable
internal fun Setting(title: String, detail: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(rowShape).background(paper).clickable(role = Role.Button, onClick = onClick)
        .padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) { Label(title, 18, bold = true); Label(detail, 14, muted) }
        GlyphIcon(Glyph.NEXT, muted, 16)
    }
}
