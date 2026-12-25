package io.github.orkuntarlaci.sade

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons.Rounded
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlin.math.roundToInt

@Composable
fun Band(title: String) = Label(
    title, Modifier.fillMaxWidth().background(Ink.sheet).padding(horizontal = 20.dp, vertical = 9.dp),
    size = 15, color = Ink.accent, italic = true,
)

@Composable
fun Note(text: String) = Label(text, Modifier.padding(horizontal = 20.dp, vertical = 12.dp), size = 14, color = Ink.soft)

@Composable
fun SwitchRow(title: String, on: Boolean, detail: String? = null, onChange: (Boolean) -> Unit) {
    val knob by animateFloatAsState(if (on) 20f else 0f, label = "knob")
    Row(
        Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = onChange).heightIn(min = 56.dp)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Label(title, size = 16)
            detail?.let { Label(it, size = 13, color = Ink.soft) }
        }
        Box(Modifier.size(46.dp, 26.dp).background(if (on) Ink.accent else Ink.line, CircleShape).padding(3.dp)) {
            Box(Modifier.graphicsLayer { translationX = knob.dp.toPx() }.size(20.dp).background(Ink.text, CircleShape))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun <T> ChoiceRow(title: String, options: List<T>, selected: T, name: (T) -> String, onChange: (T) -> Unit) =
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp)) {
        Label(title, size = 16)
        FlowRow(Modifier.padding(top = 8.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
            options.forEach { option ->
                val on = option == selected
                Label(
                    name(option),
                    Modifier.clip(RoundedCornerShape(10.dp)).background(if (on) Ink.accent else Ink.field)
                        .selectable(on, role = Role.RadioButton) { onChange(option) }.padding(horizontal = 14.dp, vertical = 11.dp),
                    size = 14, color = if (on) Ink.header else Ink.text, weight = if (on) FontWeight.Medium else FontWeight.Normal,
                )
            }
        }
    }

@Composable
fun StepRow(title: String, value: Int, range: IntRange, step: Int = 1, unit: String = "", onChange: (Int) -> Unit) = Row(
    Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Label(title, Modifier.weight(1f), size = 16)
    IconButton(Rounded.Remove, "$title azalt", tint = if (value > range.first) Ink.text else Ink.line) { onChange((value - step).coerceIn(range)) }
    Label("$value$unit", Modifier.width(44.dp), size = 16, align = androidx.compose.ui.text.style.TextAlign.Center)
    IconButton(Rounded.Add, "$title artır", tint = if (value < range.last) Ink.text else Ink.line) { onChange((value + step).coerceIn(range)) }
}

@Composable
fun ActionRow(title: String, detail: String? = null, onClick: () -> Unit) = Column(
    Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(horizontal = 20.dp, vertical = 14.dp),
) {
    Label(title, size = 16)
    detail?.let { Label(it, Modifier.padding(top = 2.dp), size = 13, color = Ink.soft) }
}

@Composable
fun Field(value: String, hint: String, modifier: Modifier = Modifier, onChange: (String) -> Unit) = BasicTextField(
    value, onChange,
    modifier.fillMaxWidth().height(48.dp).background(Ink.field, RoundedCornerShape(14.dp)).semantics { contentDescription = hint },
    textStyle = TextStyle(color = Ink.text, fontSize = 16.sp), cursorBrush = SolidColor(Ink.accent), singleLine = true,
    decorationBox = { field ->
        Box(Modifier.padding(horizontal = 16.dp), Alignment.CenterStart) {
            if (value.isEmpty()) Label(hint, size = 16, color = Ink.soft)
            field()
        }
    },
)

/** Seçili öğeler: tutamaktan sürükleyerek sırala, çarpıyla çıkar. */
@Composable
fun OrderList(items: List<Item>, onMove: (key: String, to: Int) -> Unit, onRemove: (String) -> Unit) =
    OrderList(items, { it.key }, { it.title }, { ItemIcon(it, 36.dp) }, onMove, onRemove)

@Composable
fun <T> OrderList(
    items: List<T>, keyOf: (T) -> String, titleOf: (T) -> String, icon: @Composable (T) -> Unit,
    onMove: (key: String, to: Int) -> Unit, onRemove: (String) -> Unit,
) {
    val current by rememberUpdatedState(items)
    var dragged by remember { mutableStateOf<String?>(null) }
    var shift by remember { mutableFloatStateOf(0f) }
    Column {
        items.forEach { item ->
            val id = keyOf(item)
            key(id) {
                val mine = dragged == id
                Row(
                    Modifier.fillMaxWidth().height(56.dp).zIndex(if (mine) 1f else 0f)
                        .offset { androidx.compose.ui.unit.IntOffset(0, if (mine) shift.roundToInt() else 0) }
                        .background(if (mine) Ink.field else androidx.compose.ui.graphics.Color.Black).padding(start = 20.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    icon(item)
                    Label(titleOf(item), Modifier.weight(1f).padding(start = 14.dp), size = 16, lines = 1)
                    IconButton(Rounded.Close, "${titleOf(item)} çıkar", tint = Ink.soft) { onRemove(id) }
                    Box(
                        Modifier.size(48.dp).pointerInput(id) {
                            detectDragGestures(
                                onDragStart = {
                                    dragged = id
                                    shift = 0f
                                },
                                onDragEnd = { dragged = null },
                                onDragCancel = { dragged = null },
                            ) { change, d ->
                                change.consume()
                                shift += d.y
                                val rowHeight = 56.dp.toPx()
                                val from = current.indexOfFirst { keyOf(it) == id }
                                val to = (from + (shift / rowHeight).roundToInt()).coerceIn(current.indices)
                                if (from >= 0 && to != from) {
                                    shift -= (to - from) * rowHeight
                                    onMove(id, to)
                                }
                            }
                        },
                        Alignment.Center,
                    ) { Glyph(Rounded.DragHandle, "Sırala", tint = Ink.soft) }
                }
            }
        }
    }
}
