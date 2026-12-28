package com.coinfolio.portfolio

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.coinfolio.portfolio.data.nft.NftFinds
import com.coinfolio.portfolio.data.wallets.AddressKind
import com.coinfolio.portfolio.ui.kit.PagePart
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
import java.util.TimeZone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * «NFT», «Отложенные NFT», the page of one and the row on the home page on their own: what they say and do, and how
 * they are drawn, pixel for pixel, in the light and dark themes and in English. Each picture is recorded in nfts/.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the pixels can be compared
class NftLookTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
    private val kit: ViewKit = ViewKit(
        activity, AuroraMotion(activity, activity.getSharedPreferences("m", 0)), CoinLogoLoader(activity),
    ) { false }.apply { setPalette(AuroraTheme.palette(activity)) }
    private val host = TestNftHost { kit }
    private val memory = NftMemory()
    private val screen = NftScreen(activity, kit, host, memory)
    private val fixture = NftFixture(activity)
    private val container get() = AppContainer.of(activity)
    private val zone: TimeZone = TimeZone.getDefault()

    @Before fun start() {
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        AppLanguage.use(false)
        fixture.install()
    }

    @After fun stop() {
        fixture.forget()
        TimeZone.setDefault(zone)
        AppLanguage.use(false)
        AuroraTheme.setMode(RuntimeEnvironment.getApplication(), "light")
        activity.setContentView(View(activity))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(DRAIN_MS))
    }

    /** The parts of a page and the rows it gave to the app, one under another, as the app's list has them. */
    private fun page(add: (MutableList<PagePart>) -> Unit): PagePart {
        host.rows = emptyList()
        host.footer = null
        val parts = mutableListOf<PagePart>().also(add)
        val rows = host.rows
        val footer = host.footer
        return object : PagePart {
            @Composable
            override fun Content() = Column {
                parts.forEach { it.Content() }
                rows.forEach { it.Content() }
                footer?.Content()
            }
        }
    }

    private fun gallery() = page(screen::addGallery)
    private fun apart() = page(screen::addApart)

    private fun item(key: String): PagePart {
        memory.item = key
        return screen.item()
    }

    /** [part] on a phone-wide column, as the app's page column holds it. */
    private fun show(part: PagePart): LinearLayout {
        val column = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val side = kit.dp(SIDE_DP)
        column.setPadding(side, kit.dp(TOP_DP), side, kit.dp(BOTTOM_DP))
        column.setBackgroundColor(kit.palette.background)
        column.addPart(part)
        val scroll = ScrollView(activity)
        scroll.addView(column, ViewGroup.LayoutParams(-1, -2))
        activity.setContentView(scroll)
        settle()
        val width = activity.window.decorView.width
        column.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        column.layout(0, 0, column.measuredWidth, column.measuredHeight)
        settle()
        return column
    }

    /** Runs what is due and lets Compose draw it. */
    private fun settle() {
        repeat(SETTLE_STEPS) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(STEP_MS)) }
        Snapshot.sendApplyNotifications()
        compose.waitForIdleIfShown()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun texts(part: PagePart) = UiNodes.texts(show(part)).map { it.value }

    private fun compare(name: String, part: PagePart, out: File?): String? {
        val column = show(part)
        val drawn = Bitmap.createBitmap(column.width, column.height, Bitmap.Config.ARGB_8888)
            .also { column.draw(Canvas(it)) }
        out?.let { dir -> FileOutputStream(File(dir, "$name.png")).use { drawn.compress(PNG, FULL, it) } }
        val recorded = javaClass.classLoader!!.getResourceAsStream("nfts/$name.png")
            ?.use { BitmapFactory.decodeStream(it) } ?: return "$name: not recorded"
        val kept = DrawnPictures.keepIfDifferent("NftLookTest-$name", recorded, drawn)
        return if (kept == null) null else "$name: drawn differently"
    }

    @Test fun everyStateIsDrawnAsRecorded() {
        val out = System.getenv("SCREENS_OUT")?.takeIf { it.isNotEmpty() }?.let(::File)
        val wrong = mutableListOf<String>()
        for ((theme, english) in RUNS) {
            AppLanguage.use(english)
            AuroraTheme.setMode(RuntimeEnvironment.getApplication(), theme)
            kit.setPalette(AuroraTheme.palette(activity))
            val look = "$theme-${if (english) "en" else "ru"}"
            fixture.forget()
            compare("$look-nothing", gallery(), out)?.let { wrong += it }
            fixture.follow(others = true)
            gallery()
            compare("$look-letters", gallery(), out)?.let { wrong += it }
            compare("$look-row", screen.entry()!!, out)?.let { wrong += it }
            container.settings.setNftPictures(true)
            compare("$look-pictures", gallery(), out)?.let { wrong += it }
            compare("$look-apart", apart(), out)?.let { wrong += it }
            compare("$look-item", item(PANTHER), out)?.let { wrong += it }
            compare("$look-bait", item("SOLANA:bait"), out)?.let { wrong += it }
        }
        // A state not recorded yet: run with SCREENS_OUT=<dir> and copy its picture to nfts/.
        assertEquals("States not drawn as recorded", emptyList<String>(), wrong)
    }

    @Test fun theGalleryAsksOnceAndTellsWhatIsThere() {
        fixture.follow(others = true)
        gallery()
        val said = texts(gallery())
        assertEquals("Each address of a network it reads, once", 2, fixture.asked.size)
        assertTrue("It is drawn again as they answer", host.redraws > 0)
        for (text in listOf(
            "4 предмета · 1 коллекция", "Не удалось прочитать: Sui. Оттуда показано только то, что нашлось раньше.",
            "Отложенные: 1", "Пока недоступны: Ethereum и совместимые сети. NFT из этих сетей здесь не показаны.",
            "Возможно, показаны не все: за один раз читается не больше 200 предметов одного адреса.",
            "Panther #9", "Lazy Panther Club", "Без названия", "Solana",
        )) assertTrue("«$text» in $said", text in said)
        assertTrue("By their numbers", said.indexOf("Panther #9") < said.indexOf("Panther #10"))
        assertFalse("Bait is not in the gallery", said.any { "Airdrop" in it })
        assertEquals("No picture is asked for until the user wants them", emptyList<String>(), fixture.pictures)

        compose.onNodeWithText("Прочитать ещё раз").performClick()
        assertEquals(4, fixture.asked.size)
        compose.onNodeWithText("Отложенные: 1").performClick()
        compose.onNodeWithContentDescription("Panther #10. ", substring = true).performClick()
        assertEquals(listOf("nfts_apart", "nft"), host.opened)
        assertEquals(PANTHER, memory.item)
    }

    @Test fun picturesAreShownOnceTheUserWantsThem() {
        fixture.follow()
        gallery()
        show(gallery())
        compose.onNodeWithText("Показывать картинки").performClick()
        assertTrue(container.settings.nftPictures())
        show(gallery())
        show(apart())
        // One of the four has no address to ask, and bait is not looked at.
        assertEquals(3, fixture.pictures.size)
        assertTrue(fixture.pictures.toString(), fixture.pictures.all { it.startsWith("https://wsrv.nl/?url=") })

        val bait = item("SOLANA:bait")
        assertEquals(1, texts(bait).count { it == "Показать картинку" })
        compose.onNodeWithText("Показать картинку").performClick()
        assertEquals(0, texts(screen.item()).count { it == "Показать картинку" })
        assertEquals("This one was asked for by hand", 4, fixture.pictures.size)
        assertEquals(1, texts(item("SOLANA:lonely")).count { it == "Картинку загрузить не удалось." })
        assertEquals("There is no address to ask", 0, texts(item("SOLANA:101Panther")).count { "артинку" in it })
    }

    @Test fun theItemTellsWhatIsKnownAndItsCollectionCanBeMoved() {
        fixture.follow()
        gallery()
        val said = texts(item(PANTHER))
        for (text in listOf(
            "Panther #10", "Сеть", "Solana", "Lazy Panther Club", "BUjZjAS2vbbb65g7Z1Ca9ZRVYoJscURG5L3AkVvHP9ac",
            "Последнее изменение", "14.03.2025", "One of 3,333 panthers that would rather sleep.",
        )) assertTrue("«$text» in $said", text in said)
        assertFalse(said.toString(), "Похоже на приманку" in said)

        compose.onNodeWithText("Отложить").performClick()
        assertEquals("Вы отложили это сами.", texts(screen.item()).single { "сами." in it })
        assertEquals("All three of the collection", 4, run {
            apart()
            texts(apart()).count { it == "Lazy Panther Club" || it == "Drop" }
        })
        show(screen.item())
        compose.onNodeWithText("Вернуть в галерею").performClick()

        val bait = texts(item("SOLANA:bait"))
        for (text in listOf(
            "Похоже на приманку", "Обещает приз, выплату или обмен.", "Передача", "невозможна",
            "Предмет нельзя передать, а в его тексте есть адрес сайта.",
        )) assertTrue("«$text» in $bait", text in bait)
        compose.onNodeWithText("Вернуть в галерею").performClick()
        val shown = texts(gallery())
        assertTrue(shown.toString(), "5000 USDC Airdrop" in shown && shown.none { it.startsWith("Отложенные") })
    }

    @Test fun withoutAWalletItCanReadThereIsNoRow() {
        assertNull(screen.entry())
        fixture.followEthereum()
        assertNull("Nothing free tells of these", screen.entry())
        val said = texts(gallery())
        assertTrue(said.toString(), said.any { it.startsWith("Здесь собираются NFT") })
        assertTrue(said.toString(), said.any { it.startsWith("Пока недоступны: Ethereum") })
        assertEquals(emptyList<String>(), fixture.asked)
        compose.onNodeWithText("Подключить кошелёк").performClick()
        assertEquals(listOf("exchanges"), host.opened)

        fixture.follow()
        assertEquals(1, texts(screen.entry()!!).count { it == "Посмотреть, что есть в кошельках" })
        fixture.told = mapOf(AddressKind.SOLANA to NftFinds(emptyList()))
        gallery()
        val none = texts(gallery())
        assertTrue(none.toString(), none.any { it.startsWith("В ваших кошельках NFT не нашлись.") })
        assertNotNull(screen.entry())
        assertTrue(texts(item("SOLANA:gone")).single().startsWith("Этого предмета сейчас нет"))
    }

    private companion object {
        const val PANTHER = "SOLANA:3Kq1p7Z4n8Gm2LxY6cQvW9sTfRb5HjEuA1dNkMoPzXyV"
        val PNG = Bitmap.CompressFormat.PNG
        const val FULL = 100

        /** The page column's sides, top and bottom in the app (ScreenFrame on a phone). */
        const val SIDE_DP = 16
        const val TOP_DP = 10
        const val BOTTOM_DP = 24

        const val SETTLE_STEPS = 6
        const val STEP_MS = 100L
        const val DRAIN_MS = 500L
        val RUNS = listOf("light" to false, "dark" to false, "light" to true)
    }
}
