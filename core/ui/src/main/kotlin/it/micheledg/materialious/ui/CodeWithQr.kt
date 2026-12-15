package it.micheledg.materialious.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.micheledg.materialious.network.CodeRenewal
import it.micheledg.materialious.network.qr.QrEncoder
import kotlinx.coroutines.delay

/**
 * [text] as a QR code: dark modules on a white card with the four module quiet zone a scanner needs, whatever the theme (a
 * code on a dark surface does not scan). The encoder is the app's own ([QrEncoder]); nothing leaves the device.
 */
@Composable
fun QrImage(text: String, label: String, modifier: Modifier = Modifier, size: Dp = 192.dp) {
    val matrix = remember(text) { QrEncoder.encode(text) }
    Canvas(modifier.size(size).semantics { contentDescription = label }) {
        val cell = this.size.minDimension / (matrix.size + 8)
        drawRoundRect(Color.White, cornerRadius = CornerRadius(cell * 2, cell * 2))
        for (y in 0 until matrix.size) {
            var x = 0
            while (x < matrix.size) {
                if (!matrix.dark(x, y)) { x++; continue }
                var end = x
                while (end < matrix.size && matrix.dark(end, y)) end++
                drawRect(Color.Black, Offset((x + 4) * cell, (y + 4) * cell), Size((end - x) * cell, cell))
                x = end
            }
        }
    }
}

/**
 * How long the code on screen still works: a ring that drains and m:ss. The code is replaced by a new one before this reaches
 * zero, so it never rests on 0:00. [clock] is the time source, replaced in tests and shots.
 */
@Composable
fun CodeCountdown(expiresAtMillis: Long, modifier: Modifier = Modifier, totalMillis: Long = 300_000, clock: () -> Long = System::currentTimeMillis) {
    var now by remember(expiresAtMillis) { mutableLongStateOf(clock()) }
    LaunchedEffect(expiresAtMillis) {
        while (true) {
            now = clock()
            delay(1_000)
        }
    }
    val seconds = CodeRenewal.secondsLeft(expiresAtMillis, now)
    val text = CodeRenewal.clock(seconds)
    val description = stringResource(R.string.code_expires_in, text)
    Row(modifier.semantics(mergeDescendants = true) { contentDescription = description }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        CircularProgressIndicator(progress = { ((expiresAtMillis - now).toFloat() / totalMillis).coerceIn(0f, 1f) }, modifier = Modifier.size(32.dp), strokeWidth = 4.dp)
        Text(text, style = MaterialTheme.typography.titleMedium.copy(fontFamily = FontFamily.Monospace))
    }
}

/**
 * A code to read out or type, the QR code that does the same by pointing a camera at it, and how long both stay good. [url] is
 * what the QR code carries (`QrLink.build`).
 */
@Composable
fun CodeWithQr(code: String, url: String, expiresAtMillis: Long, modifier: Modifier = Modifier, clock: () -> Long = System::currentTimeMillis) {
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(
            code,
            modifier = Modifier.fillMaxWidth(),
            style = MaterialTheme.typography.displayMedium.copy(fontFamily = FontFamily.Monospace),
            textAlign = TextAlign.Center,
            maxLines = 1,
            softWrap = false,
            autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = 16.sp, maxFontSize = 45.sp),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
            QrImage(url, stringResource(R.string.qr_label))
            CodeCountdown(expiresAtMillis, clock = clock)
        }
    }
}
