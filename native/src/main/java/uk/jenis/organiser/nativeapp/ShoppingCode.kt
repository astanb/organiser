package uk.jenis.organiser.nativeapp

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.net.URLEncoder

internal const val phoneShortcutName = "Shopping list"

private fun linkValue(text: String) = URLEncoder.encode(text, "UTF-8").replace("+", "%20")

internal fun phoneShortcutLink(list: String) =
    "shortcuts://run-shortcut?name=${linkValue(phoneShortcutName)}&input=text&text=${linkValue(list)}"

@Composable
internal fun ShoppingCode(names: List<String>, close: () -> Unit) {
    var plain by rememberSaveable { mutableStateOf(false) }
    val list = names.joinToString("\n")
    val content = if (plain) list else phoneShortcutLink(list)
    val code = remember(content) {
        runCatching {
            QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.CHARACTER_SET to "UTF-8",
                EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.L, EncodeHintType.MARGIN to 2))
        }.getOrNull()
    }
    PlannerDialog("Send to phone", close) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Action("Shortcut", !plain) { plain = false }
            Action("Plain text", plain) { plain = true }
        }
        if (code == null) Label("This list is too long for one code. Try plain text or a shorter list.", 17, danger)
        else Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(400.dp).background(Color.White).semantics { contentDescription = "Shopping list code" }) {
                val cell = size.width / code.width
                for (y in 0 until code.height) for (x in 0 until code.width) {
                    if (code[x, y]) drawRect(Color.Black, Offset(x * cell, y * cell), Size(cell + 0.5f, cell + 0.5f))
                }
            }
        }
        Label(if (plain) "Point the iPhone camera at the code, then hold the text that appears and choose Copy."
            else "Point the iPhone camera at the code and tap the banner. The phone needs a Shortcut named “$phoneShortcutName”.", 16, muted)
        ButtonRow { Action("Done", true, close) }
    }
}
