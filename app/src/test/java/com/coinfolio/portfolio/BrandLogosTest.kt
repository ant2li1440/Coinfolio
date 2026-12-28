package com.coinfolio.portfolio

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import com.coinfolio.portfolio.data.Exchanges
import com.coinfolio.portfolio.data.wallets.Wallet
import com.coinfolio.portfolio.ui.kit.KitBrand
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The signs of the exchanges and of the wallets (BrandLogos): which of them has a logo the app carries, that each logo
 * is a picture of its own, whole and of the size it was drawn at, and what stands for a wallet without a logo. How a
 * sign looks on its page is recorded with the pages (exchanges/, connections/, home-page/, coin-page/, pages/).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
@GraphicsMode(GraphicsMode.Mode.NATIVE) // the pictures are decoded for real
class BrandLogosTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Before fun russian() = AppLanguage.use(false)

    @After fun back() = AppLanguage.use(false)

    private val exchanges = mapOf(
        Exchanges.BINANCE to R.drawable.brand_exchange_binance,
        Exchanges.OKX to R.drawable.brand_exchange_okx,
        Exchanges.BYBIT to R.drawable.brand_exchange_bybit,
        Exchanges.COINBASE to R.drawable.brand_exchange_coinbase,
        Exchanges.KRAKEN to R.drawable.brand_exchange_kraken,
    )

    private val wallets = mapOf(
        Wallet.LEDGER to R.drawable.brand_wallet_ledger,
        Wallet.TREZOR to R.drawable.brand_wallet_trezor,
        Wallet.BITBOX to R.drawable.brand_wallet_bitbox,
        Wallet.METAMASK to R.drawable.brand_wallet_metamask,
        Wallet.TRUST to R.drawable.brand_wallet_trust,
        Wallet.PHANTOM to R.drawable.brand_wallet_phantom,
        Wallet.EXODUS to R.drawable.brand_wallet_exodus,
        Wallet.RABBY to R.drawable.brand_wallet_rabby,
        Wallet.OKX to R.drawable.brand_wallet_okx,
    )

    @Test fun everyExchangeTheAppConnectsHasItsOwnLogoUnderItsName() {
        assertEquals("An exchange added later needs a logo too", exchanges.keys, Exchanges.ALL.toSet())
        for ((id, logo) in exchanges) {
            val brand = BrandLogos.exchange(id)
            assertEquals(id, logo, brand.logo)
            assertEquals(Exchanges.title(id), brand.name)
        }
        assertNull("No exchange, no logo", BrandLogos.exchange("unknown").logo)
    }

    @Test fun aWalletOfTheSetHasItsLogoAndAnotherHasTheFirstLetterOfItsName() {
        for (wallet in Wallet.entries) {
            val title = wallet.shownTitle(context)
            val brand = BrandLogos.wallet(wallet, title)
            assertEquals(wallet.name, wallets[wallet], brand.logo)
            assertEquals(title, brand.name)
        }
        val without = Wallet.entries.filter { it !in wallets }
        assertEquals(
            listOf(
                Wallet.TANGEM, Wallet.SAFEPAL, Wallet.KEYSTONE, Wallet.OTHER_DEVICE, Wallet.COINBASE,
                Wallet.TONKEEPER, Wallet.OTHER,
            ),
            without,
        )
        assertEquals(
            listOf("T", "S", "K", "Д", "C", "T", "Д"),
            without.map { BrandLogos.wallet(it, it.shownTitle(context)).letter },
        )
        AppLanguage.use(true)
        assertEquals("A", BrandLogos.wallet(Wallet.OTHER, Wallet.OTHER.shownTitle(context)).letter)
    }

    @Test fun theLetterIsTheFirstOfTheNameAsACapital() {
        assertEquals("K", KitBrand(" kraken", null).letter)
        assertEquals("Ё", KitBrand("ёлка", null).letter)
        assertEquals("A name of nothing has no letter", "", KitBrand("  ", null).letter)
    }

    /**
     * Each logo is decoded as it was drawn: a square of 144 pixels (nodpi: never scaled by the screen) filled to its
     * corners, since the sign cuts the corners round itself; and no two files are one picture under two names.
     */
    @Test fun everyLogoIsAWholeSquarePictureOfItsOwn() {
        val pictures = HashSet<List<Int>>()
        val all = exchanges.values + wallets.values
        for (logo in all) {
            val name = context.resources.getResourceEntryName(logo)
            val bitmap = BitmapFactory.decodeResource(context.resources, logo)
            assertNotNull(name, bitmap)
            assertEquals(name, SIDE to SIDE, bitmap.width to bitmap.height)
            val last = SIDE - 1
            for ((x, y) in listOf(0 to 0, last to 0, 0 to last, last to last, SIDE / 2 to SIDE / 2)) {
                assertEquals("$name at $x, $y", OPAQUE, Color.alpha(bitmap.getPixel(x, y)))
            }
            val pixels = IntArray(SIDE * SIDE).also { bitmap.getPixels(it, 0, SIDE, 0, 0, SIDE, SIDE) }
            pictures += pixels.toList()
        }
        assertEquals("Fourteen logos, fourteen pictures", all.size, pictures.size)
        assertEquals(LOGOS, all.toSet().size)
    }

    private companion object {
        const val SIDE = 144
        const val OPAQUE = 255
        const val LOGOS = 14
    }
}
