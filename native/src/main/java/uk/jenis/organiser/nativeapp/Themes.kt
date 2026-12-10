package uk.jenis.organiser.nativeapp

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

internal data class Theme(val name: String, val dark: Boolean, val paper: Color, val card: Color, val ink: Color, val line: Color,
                          val muted: Color, val quiet: Color, val accent: Color, val danger: Color, val dangerTint: Color,
                          val onInk: Color) {
    fun tint(pastel: Color, strength: Float = 0.24f) = if (dark) lerp(card, pastel, strength) else pastel
    fun strong(colour: Color) = if (dark) lerp(colour, Color.White, 0.5f) else colour
    fun personTint(tint: Color, accent: Color) = if (dark) lerp(card, accent, 0.4f) else tint
}

internal val themes = listOf(
    Theme("Paper", false, Color(0xfff5f2ea), Color(0xffffffff), Color(0xff1f372d), Color(0xffe3ded1), Color(0xff66736b),
        Color(0xffebe6d9), Color(0xffb04e2c), Color(0xffa5342a), Color(0xfff6e2dd), Color.White),
    Theme("Snow", false, Color(0xfff2f5f8), Color(0xffffffff), Color(0xff1c2733), Color(0xffdce3ea), Color(0xff5f6b78),
        Color(0xffe5ebf1), Color(0xff2f6fb0), Color(0xffa5342a), Color(0xfff6e2dd), Color.White),
    Theme("Solarized Light", false, Color(0xfffdf6e3), Color(0xfffffcf2), Color(0xff073642), Color(0xffe6dfc8), Color(0xff657b83),
        Color(0xffeee8d5), Color(0xffcb4b16), Color(0xffb3302d), Color(0xfff7ddd6), Color(0xfffdf6e3)),
    Theme("Midnight", true, Color(0xff121816), Color(0xff1c2522), Color(0xffe6efe9), Color(0xff2d3a35), Color(0xff9aa8a0),
        Color(0xff2a3531), Color(0xffe08a66), Color(0xffe5766b), Color(0xff4a2622), Color(0xff13201a)),
    Theme("Nord", true, Color(0xff2e3440), Color(0xff3b4252), Color(0xffeceff4), Color(0xff4c566a), Color(0xffaeb7c6),
        Color(0xff434c5e), Color(0xff88c0d0), Color(0xffe0868f), Color(0xff4d3038), Color(0xff2e3440)),
    Theme("Dracula", true, Color(0xff282a36), Color(0xff343746), Color(0xfff8f8f2), Color(0xff4a4d62), Color(0xffb3b8d6),
        Color(0xff44475a), Color(0xffbd93f9), Color(0xffff6e6e), Color(0xff55303a), Color(0xff282a36)),
    Theme("Solarized Dark", true, Color(0xff002b36), Color(0xff073642), Color(0xffeee8d5), Color(0xff0f4a58), Color(0xff93a1a1),
        Color(0xff0d4250), Color(0xffd8a41c), Color(0xfff0736f), Color(0xff4a2a2c), Color(0xff002b36)),
    Theme("Black", true, Color(0xff000000), Color(0xff121212), Color(0xffe8e8e8), Color(0xff2a2a2a), Color(0xff9a9a9a),
        Color(0xff222222), Color(0xfff0a070), Color(0xffef7a70), Color(0xff3d1f1c), Color(0xff000000))
)

internal object Themes {
    private var prefs: SharedPreferences? = null

    var current by mutableStateOf(themes.first())
        private set

    fun load(context: Context) {
        val store = context.applicationContext.getSharedPreferences("appearance", Context.MODE_PRIVATE)
        current = themes.find { it.name == store.getString("theme", null) } ?: themes.first()
        prefs = store
    }

    fun keep(theme: Theme) {
        current = theme
        prefs?.edit()?.putString("theme", theme.name)?.apply()
    }
}

@Composable
internal fun ThemePicker(close: () -> Unit) {
    PlannerDialog("Theme", close) {
        themes.forEach { theme ->
            val chosen = theme == Themes.current
            Row(Modifier.fillMaxWidth().clip(rowShape).background(theme.paper)
                .border(if (chosen) 3.dp else 1.dp, if (chosen) accent else line, rowShape)
                .clickable(role = Role.RadioButton) { Themes.keep(theme) }.padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Label(if (chosen) "✓ ${theme.name}" else theme.name, 18, theme.ink, bold = true, modifier = Modifier.weight(1f))
                listOf(theme.card, theme.quiet, theme.accent, theme.ink).forEach { swatch ->
                    Box(Modifier.size(22.dp).clip(CircleShape).background(swatch).border(1.dp, theme.line, CircleShape))
                }
            }
        }
        ButtonRow { Action("Done", true, close) }
    }
}
