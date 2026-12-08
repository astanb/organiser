package uk.jenis.organiser.nativeapp

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.YearMonth

@Composable
internal fun MonthGrid(dates: List<LocalDate>, month: YearMonth, today: LocalDate, events: Map<String, List<Entry>>,
                       openDay: (LocalDate) -> Unit) {
    val gap = 6.dp
    val shape = RoundedCornerShape(14.dp)
    val chip = RoundedCornerShape(6.dp)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(gap)) {
        Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
            listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun").forEach {
                Box(Modifier.weight(1f).padding(start = 10.dp)) { Caption(it) }
            }
        }
        dates.chunked(7).forEach { week ->
            Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                week.forEach { date ->
                    run {
                        val entries = events[date.toString()].orEmpty()
                        val current = date == today
                        val fade = if (YearMonth.from(date) == month) 1f else 0.45f
                        Column(Modifier.weight(1f).height(88.dp).alpha(fade).clip(shape).background(card)
                            .border(if (current) 2.dp else 1.dp, if (current) accent else line, shape)
                            .clickable(role = Role.Button) { openDay(date) }
                            .padding(horizontal = 9.dp, vertical = 7.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Label(date.dayOfMonth.toString(), 19, if (current) accent else ink, bold = true, modifier = Modifier.weight(1f))
                                if (entries.size > 2) Label("${entries.size}", 13, muted)
                            }
                            val scroll = rememberScrollState()
                            LaunchedEffect(scroll.maxValue) {
                                val distance = scroll.maxValue
                                while (distance > 0) {
                                    delay(2500)
                                    scroll.animateScrollTo(distance, tween(distance * 25, easing = LinearEasing))
                                    delay(2500)
                                    scroll.animateScrollTo(0, tween(500))
                                }
                            }
                            Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(scroll, enabled = false),
                                verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                entries.forEach { entry ->
                                    val colour = personColour(entry.person)
                                    BasicText(listOfNotNull(entry.time?.takeIf { it.first().isDigit() }, entry.title).joinToString(" "),
                                        Modifier.fillMaxWidth().background(colour.tint, chip).padding(horizontal = 6.dp, vertical = 1.dp),
                                        maxLines = 1, overflow = TextOverflow.Ellipsis, style = TextStyle(color = ink, fontSize = 14.sp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
