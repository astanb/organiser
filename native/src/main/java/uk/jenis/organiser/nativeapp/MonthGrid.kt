package uk.jenis.organiser.nativeapp

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate

@Composable
internal fun MonthGrid(dates: List<LocalDate>, today: LocalDate, events: Map<String, List<Entry>>,
                       tasks: Map<LocalDate?, List<Entry>>, openDay: (LocalDate) -> Unit) {
    val gap = 3.dp
    val shape = RoundedCornerShape(8.dp)
    val offset = dates.first().dayOfWeek.value - 1
    Column(Modifier.fillMaxWidth().padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(gap)) {
        Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
            listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun").forEach {
                Box(Modifier.weight(1f).padding(start = 8.dp)) { Label(it, 15, bold = true) }
            }
        }
        repeat((offset + dates.size + 6) / 7) { week ->
            Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                repeat(7) { column ->
                    val date = dates.getOrNull(week * 7 + column - offset)
                    if (date == null) Spacer(Modifier.weight(1f)) else {
                        val entries = events[date.toString()].orEmpty() + tasks[date].orEmpty()
                        val current = date == today
                        val text = if (current) Color.White else ink
                        Column(Modifier.weight(1f).height(78.dp).background(if (current) ink else card, shape)
                            .border(1.dp, line, shape).clickable(role = Role.Button) { openDay(date) }
                            .padding(horizontal = 8.dp, vertical = 5.dp)) {
                            Label(date.dayOfMonth.toString(), 20, text, bold = true)
                            entries.firstOrNull()?.let { entry ->
                                val prefix = if (entry.time != null) "" else if (entry.done) "✓ " else "□ "
                                val colour = personColour(entry.person)
                                BasicText(prefix + entry.title, Modifier.fillMaxWidth().background(colour.tint, shape).padding(horizontal = 4.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    style = TextStyle(color = ink, fontSize = 14.sp))
                                if (entries.size > 1) Label("+${entries.size - 1} more", 13, text)
                            }
                        }
                    }
                }
            }
        }
    }
}
