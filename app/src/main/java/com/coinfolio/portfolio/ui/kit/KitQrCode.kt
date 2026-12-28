package com.coinfolio.portfolio.ui.kit

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.coinfolio.portfolio.data.wallets.connect.QrCode
import java.util.function.BooleanSupplier

/** The space above and below the code, and the widest it is drawn (dp). */
private const val QR_ENDS_DP = 12
private const val QR_WIDEST_DP = 320

/**
 * A part of a form: [code] for another phone's camera, dark on white whatever the theme, as cameras read it, as wide as
 * the form lets it be. A screen reader says it as [said].
 */
fun kitQrCode(code: QrCode, said: String): FormPart = object : FormPart(QR_ENDS_DP, QR_ENDS_DP) {
    @Composable
    override fun Content(look: FormLook, motion: BooleanSupplier) {
        Box(contentAlignment = Alignment.Center) {
            Canvas(
                Modifier.widthIn(max = QR_WIDEST_DP.dp).fillMaxWidth().aspectRatio(1f)
                    .semantics { contentDescription = said },
            ) { drawCode(code) }
        }
    }
}

/** The squares of [code] in whole pixels, so that no line shows between two dark ones, in the middle of the rest. */
private fun DrawScope.drawCode(code: QrCode) {
    drawRect(Color.White)
    val side = (size.minDimension / (code.size + 2 * QrCode.MARGIN)).toInt()
    val left = ((size.width - side * code.size) / 2).toInt()
    val top = ((size.height - side * code.size) / 2).toInt()
    val square = Size(side.toFloat(), side.toFloat())
    for (y in 0 until code.size) {
        for (x in 0 until code.size) {
            val corner = Offset((left + x * side).toFloat(), (top + y * side).toFloat())
            if (code.dark(x, y)) drawRect(Color.Black, corner, square)
        }
    }
}
