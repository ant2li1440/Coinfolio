package com.coinfolio.portfolio.ui.nfts

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coinfolio.portfolio.ui.kit.kitPixels
import com.coinfolio.portfolio.ui.kit.kitType
import com.coinfolio.portfolio.ui.wallets.WalletsLook

private val SHAPE = RoundedCornerShape(14.dp)
private const val LETTER_SP = 40

/** The picture of a collectible: at once if it was loaded before ([ready]), else once it is ([load]). */
class NftPicture(val ready: () -> Bitmap?, val load: suspend () -> Bitmap?)

/**
 * [picture] in a frame as large as [modifier] makes it: until it is loaded, or without one, the first letter of the
 * item's [name] stands there. Told by [failed] when it could not be had. A screen reader passes over it: the name
 * stands beside it.
 */
@Composable
internal fun Framed(
    name: String,
    picture: NftPicture?,
    look: WalletsLook,
    modifier: Modifier = Modifier,
    failed: () -> Unit = {},
) {
    var shown by remember(picture) { mutableStateOf(picture?.ready?.invoke()) }
    LaunchedEffect(picture) {
        if (picture == null || shown != null) return@LaunchedEffect
        shown = picture.load()
        if (shown == null) failed()
    }
    val edge = Modifier.border(kitPixels(1), Color(look.text.line), SHAPE)
    Box(
        modifier.clip(SHAPE).background(Color(look.rows.raised)).then(edge).clearAndSetSemantics { },
        contentAlignment = Alignment.Center,
    ) {
        val bitmap = shown
        if (bitmap == null) {
            Text(letter(name), color = Color(look.text.muted), style = kitType(LETTER_SP.sp))
        } else {
            Image(remember(bitmap) { bitmap.asImageBitmap() }, null, Modifier.fillMaxSize())
        }
    }
}

/** What stands for an item without a picture: the first letter or figure of its [name]. */
private fun letter(name: String): String {
    val at = name.indexOfFirst(Char::isLetterOrDigit)
    return if (at < 0) "◆" else name[at].uppercase()
}
