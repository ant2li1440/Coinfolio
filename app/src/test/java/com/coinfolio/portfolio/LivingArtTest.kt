package com.coinfolio.portfolio

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The pictures behind the pages' headers, as the screen and a screen reader meet them: an artwork
 * that dissolves into the page (LivingArtView) and the home header picture (HeroArtView) are drawn
 * exactly as recorded in art/pictures.png, a newly shown picture fades in once, a screen reader
 * passes over them, and an artwork never makes its frame taller than the text in it (ArtFrame).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real drawing, so the pixels can be compared
class LivingArtTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    private val activity = controller.get()

    /** Lets Compose finish what the test started, then closes the activity (see InsightsScreenTest). */
    @After fun close() {
        compose.waitForIdle()
        shadowOf(Looper.getMainLooper()).idle()
        controller.pause().stop().destroy()
    }

    /** [pictures] side by side on screen, CELL_WIDTH by CELL_HEIGHT pixels each. */
    private fun shown(vararg pictures: View): LinearLayout {
        val row = LinearLayout(activity)
        for (picture in pictures) row.addView(picture, LinearLayout.LayoutParams(CELL_WIDTH, CELL_HEIGHT))
        activity.setContentView(FrameLayout(activity).apply { addView(row, FrameLayout.LayoutParams(-2, -2)) })
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdle()
        return row
    }

    /** Lets [millis] pass on the clock, so fades run their course. */
    private fun after(millis: Long) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis))
        compose.waitForIdle()
    }

    /**
     * [picture] put on screen and laid out at CELL_WIDTH by CELL_HEIGHT pixels before the clock moves
     * on (Robolectric plays a whole animation through when the main looper idles).
     */
    private fun placed(picture: View): View {
        activity.setContentView(
            FrameLayout(activity).apply { addView(picture, FrameLayout.LayoutParams(CELL_WIDTH, CELL_HEIGHT)) },
        )
        picture.measure(exactly(CELL_WIDTH), exactly(CELL_HEIGHT))
        picture.layout(0, 0, CELL_WIDTH, CELL_HEIGHT)
        return picture
    }

    private fun exactly(size: Int) = View.MeasureSpec.makeMeasureSpec(size, View.MeasureSpec.EXACTLY)

    /** How opaque [picture] is drawn a quarter of the way in from its end, a third of the way down. */
    private fun alpha(picture: View) = drawn(picture).getPixel(CELL_WIDTH * 3 / 4, CELL_HEIGHT / 3) ushr ALPHA_SHIFT

    private fun drawn(view: View): Bitmap =
        Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }

    private fun pixels(bitmap: Bitmap) = IntArray(bitmap.width * bitmap.height).also {
        bitmap.getPixels(it, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
    }

    /** The home header picture of the light theme when the artwork is fixed: the first one. */
    private fun hero(): HeroArt.Hero {
        LivingArt.setMode(activity, LivingArt.MODE_FIXED)
        return HeroArt.pick(activity, false)!!
    }

    @Test fun eachPictureIsDrawnAsRecorded() {
        val art = LivingArt.all().first()
        val row = shown(
            LivingArtView(activity, art, true),
            LivingArtView(activity, art, false),
            HeroArtView(activity, hero(), PAGE),
        )
        after(SETTLED_MS)
        val drawn = drawn(row)
        System.getenv("SCREENS_OUT")?.takeIf { it.isNotEmpty() }?.let { dir ->
            FileOutputStream(File(dir, "pictures.png")).use { drawn.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        val stream = javaClass.classLoader!!.getResourceAsStream(RECORDED)
        assertNotNull("$RECORDED is missing: run with SCREENS_OUT=<dir> and copy pictures.png", stream)
        val recorded = stream.use { BitmapFactory.decodeStream(it) }
        DrawnPictures.keepIfDifferent("LivingArtTest", recorded, drawn)
        assertEquals(recorded.width, drawn.width)
        assertEquals(recorded.height, drawn.height)
        val expected = pixels(recorded)
        val actual = pixels(drawn)
        val wrong = NAMES.indices.filter { index ->
            (0 until CELL_HEIGHT).any { y ->
                (index * CELL_WIDTH until (index + 1) * CELL_WIDTH).any { x ->
                    expected[y * drawn.width + x] != actual[y * drawn.width + x]
                }
            }
        }.map { NAMES[it] }
        assertEquals("Pictures drawn differently", emptyList<String>(), wrong)
    }

    @Test fun anArtworkDissolvesTowardsTheTextAndTheBottom() {
        val art = LivingArt.all().first()
        val towardsStart = LivingArtView(activity, art, true)
        val towardsEnd = LivingArtView(activity, art, false)
        shown(towardsStart, towardsEnd)
        after(SETTLED_MS)
        fun alphaAt(view: View, x: Int, y: Int) = drawn(view).getPixel(x, y) ushr ALPHA_SHIFT
        val middle = CELL_HEIGHT / 3
        val inner = CELL_WIDTH * 3 / 4
        val solid = alphaAt(towardsStart, inner, middle)
        // Faded towards the start (the text) and the bottom; stronger further in.
        assertTrue("Faded at the start", alphaAt(towardsStart, 0, middle) * FADED < solid)
        assertTrue("Stronger further in", solid > alphaAt(towardsStart, CELL_WIDTH / 4, middle))
        assertTrue("Faded at the bottom", alphaAt(towardsStart, inner, CELL_HEIGHT - 1) * FADED < solid)
        // The mirror image: faded towards the end.
        val mirrored = alphaAt(towardsEnd, CELL_WIDTH / 4, middle)
        assertTrue("Faded at the end", alphaAt(towardsEnd, CELL_WIDTH - 1, middle) * FADED < mirrored)
        assertTrue("Stronger towards the start", mirrored > alphaAt(towardsEnd, inner, middle))
    }

    @Test fun aNewPictureFadesInOnceAndIsThenShownAtOnce() {
        // Names no page uses, so each picture is new to the screen whatever ran before.
        val first = LivingArt.all().first()
        val art = LivingArt.Art(NEW, first.category, first.res)
        val hero = hero().let { HeroArt.Hero(NEW, it.res, it.focus) }
        val pictures = listOf<Pair<String, () -> View>>(
            "artwork" to { LivingArtView(activity, art, true) },
            "home header picture" to { HeroArtView(activity, hero, PAGE) },
        )
        for ((name, make) in pictures) {
            val appearing = placed(make())
            assertEquals("The $name is not there yet as it appears", 0, alpha(appearing))
            after(SETTLED_MS)
            val settled = alpha(appearing)
            assertTrue("Then the $name is drawn: $settled", settled > 0)
            assertEquals("Shown again, the $name is there at once", settled, alpha(placed(make())))
        }
    }

    @Test fun aScreenReaderPassesOverThePictures() {
        val pictures = listOf<View>(
            LivingArtView(activity, LivingArt.all().first(), true),
            HeroArtView(activity, hero(), PAGE),
        )
        val row = shown(*pictures.toTypedArray())
        assertEquals(emptyList<String>(), UiNodes.all(row).map { it.description })
        for (picture in pictures) {
            assertTrue(
                "Not for screen readers: ${picture.importantForAccessibility}",
                picture.importantForAccessibility == View.IMPORTANT_FOR_ACCESSIBILITY_NO ||
                    picture.importantForAccessibility == View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS,
            )
            assertTrue(!picture.isClickable)
        }
    }

    @Test fun anArtworkNeverMakesItsFrameTallerThanItsText() {
        val text = View(activity).apply { minimumHeight = TEXT_HEIGHT }
        val frame = ArtFrame(activity, text)
        frame.addView(LivingArtView(activity, LivingArt.all().first(), true), FrameLayout.LayoutParams(-1, -1))
        frame.addView(text, FrameLayout.LayoutParams(-1, -2))
        activity.setContentView(FrameLayout(activity).apply { addView(frame, FrameLayout.LayoutParams(-1, -2)) })
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdle()
        assertEquals(TEXT_HEIGHT, frame.height)
        assertEquals(TEXT_HEIGHT, frame.getChildAt(0).height)
    }

    private companion object {
        const val RECORDED = "art/pictures.png"
        const val NEW = "new-to-the-screen"
        const val CELL_WIDTH = 240
        const val CELL_HEIGHT = 160
        const val TEXT_HEIGHT = 120
        const val SETTLED_MS = 1000L
        const val ALPHA_SHIFT = 24

        /** A faded edge is at most a tenth as strong as the artwork further in. */
        const val FADED = 10
        const val PAGE = 0xfff5efe6.toInt()
        val NAMES = listOf("artwork towards the start", "artwork towards the end", "home header picture")
    }
}
