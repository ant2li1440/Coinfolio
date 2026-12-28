package com.coinfolio.portfolio

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import com.coinfolio.portfolio.ui.kit.PagePart
import com.coinfolio.portfolio.ui.kit.fromStart
import java.time.LocalDate
import kotlin.random.Random

/**
 * "Living Art": local WebP artworks (marble, silk, sculpture, columns, architecture) used as
 * quiet accents that dissolve into the page. Never generated at run time, never over charts.
 */
object LivingArt {
    /** The tag of every artwork drawn (LivingArtPicture's Modifier.testTag), for tests to find it on a page. */
    const val TAG = "living-art"

    const val MODE_LAUNCH = "launch"
    const val MODE_CARD = "card"
    const val MODE_DAILY = "daily"
    const val MODE_FIXED = "fixed"

    /** Category ids with their names (texts in the resources), in settings order. */
    @JvmField val CATEGORIES = linkedMapOf(
        "sculpture" to R.string.art_sculpture,
        "column" to R.string.art_column,
        "architecture" to R.string.art_architecture,
        "marble_white" to R.string.art_marble_white,
        "granite_black" to R.string.art_granite_black,
        "marble_emerald" to R.string.art_marble_emerald,
        "marble_burgundy" to R.string.art_marble_burgundy,
        "silk_burgundy" to R.string.art_silk_burgundy,
    )

    class Art(val name: String, val category: String, val res: Int)

    private const val PREFS = "coinfolio_living_art_v1"

    /**
     * Every artwork (res/drawable-nodpi/art_<category>_<n>), by name. Listed here, not looked up among R.drawable's
     * fields at run time: the release build (R8) drops those fields, and the app then found no artwork at all.
     */
    private val catalog: List<Art> = listOf(
        "art_granite_black_1" to R.drawable.art_granite_black_1,
        "art_marble_burgundy_1" to R.drawable.art_marble_burgundy_1,
        "art_marble_emerald_1" to R.drawable.art_marble_emerald_1,
        "art_marble_white_1" to R.drawable.art_marble_white_1,
        "art_marble_white_2" to R.drawable.art_marble_white_2,
    ).map { (name, res) -> Art(name, name.removePrefix("art_").substringBeforeLast('_'), res) }
    private val chosen = HashMap<String, Pair<String?, Art>>()

    @JvmStatic fun all(): List<Art> = catalog

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @JvmStatic fun enabled(c: Context) = prefs(c).getBoolean("enabled", true)

    @JvmStatic fun setEnabled(c: Context, on: Boolean) {
        prefs(c).edit().putBoolean("enabled", on).apply(); chosen.clear()
    }

    @JvmStatic fun mode(c: Context): String = prefs(c).getString("mode", MODE_LAUNCH) ?: MODE_LAUNCH

    @JvmStatic fun setMode(c: Context, mode: String) {
        prefs(c).edit().putString("mode", mode).apply(); chosen.clear()
    }

    @JvmStatic fun fixed(c: Context): String? = prefs(c).getString("fixed", null)

    @JvmStatic fun setFixed(c: Context, name: String?) {
        prefs(c).edit().putString("fixed", name).apply(); chosen.clear()
    }

    /** 10–80: how strongly the artwork shows through. */
    @JvmStatic fun intensity(c: Context): Int = prefs(c).getInt("intensity", 45)

    @JvmStatic fun setIntensity(c: Context, value: Int) {
        prefs(c).edit().putInt("intensity", value.coerceIn(10, 80)).apply()
    }

    @JvmStatic fun categories(c: Context): Set<String> =
        prefs(c).getStringSet("categories", null)?.toSet() ?: CATEGORIES.keys

    @JvmStatic fun setCategories(c: Context, ids: Set<String>) {
        prefs(c).edit().putStringSet("categories", HashSet(ids)).apply(); chosen.clear()
    }

    /** Light pages take the pale works; dark pages also take the dark stones and silk. */
    private fun suits(art: Art, dark: Boolean) =
        if (dark) art.category != "marble_white"
        else art.category !in setOf("granite_black", "marble_emerald", "marble_burgundy")

    /**
     * The artwork for one place on screen. [card] identifies what is open (for "change when a
     * card opens"); the same place keeps its artwork while it is on screen.
     */
    @JvmStatic fun pick(c: Context, slot: String, card: String?, dark: Boolean): Art? {
        if (!enabled(c)) return null
        val pool = catalog.filter { it.category in categories(c) && suits(it, dark) }
        if (pool.isEmpty()) return null
        val mode = mode(c)
        if (mode == MODE_FIXED) return pool.firstOrNull { it.name == fixed(c) } ?: pool.first()
        val key = "$slot/${if (dark) "d" else "l"}"
        val ref = if (mode == MODE_CARD) card else null
        chosen[key]?.let { (previous, art) -> if (previous == ref && art in pool) return art }
        val art = if (mode == MODE_DAILY) {
            pool[Math.floorMod((LocalDate.now().toEpochDay() * 31 + key.hashCode()).toInt(), pool.size)]
        } else {
            val recent = (prefs(c).getString("recent", "") ?: "").split(',').filter { it.isNotEmpty() }
            val fresh = pool.filter { it.name !in recent }.ifEmpty { pool }
            fresh[Random.nextInt(fresh.size)].also { picked ->
                val keep = (listOf(picked.name) + recent).distinct().take(maxOf(1, pool.size - 1))
                prefs(c).edit().putString("recent", keep.joinToString(",")).apply()
            }
        }
        chosen[key] = ref to art
        return art
    }

    private val bitmaps = object : android.util.LruCache<Int, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: Int, value: Bitmap) = value.byteCount
    }

    @JvmStatic fun bitmap(c: Context, art: Art): Bitmap? =
        bitmaps.get(art.res) ?: BitmapFactory.decodeResource(c.resources, art.res)?.also { bitmaps.put(art.res, it) }
}

/**
 * [art] as a part of a page drawn as one Compose view: as wide as the page, [height] pixels high, faded towards
 * [fadeToStart] as LivingArtPicture says; an empty place of that size without an artwork.
 */
fun artPart(art: LivingArt.Art?, height: Int, fadeToStart: Boolean): PagePart = object : PagePart {
    @Composable
    override fun Content() {
        val size = Modifier.fillMaxWidth().height(with(LocalDensity.current) { height.toDp() })
        if (art != null) LivingArtPicture(art, fadeToStart, size) else Spacer(size)
    }
}

/**
 * [art] in the room [modifier] gives it, faded into the page towards the start ([fadeToStart]) or the end, and
 * towards the bottom, at the user's intensity. The faded image is composed once per size and cached, so redrawing
 * the screen costs one bitmap draw; it fades in only the first time this artwork is shown.
 */
@Composable
fun LivingArtPicture(art: LivingArt.Art, fadeToStart: Boolean, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    // Screens are rebuilt often (quotes, sync); only a newly chosen artwork fades in.
    val fresh = remember { ArtPictures.revealed.add(art.name + "/" + fadeToStart) }
    FadingPicture(fresh, ART_FADE_MS, modifier.testTag(LivingArt.TAG)) { w, h ->
        ArtPictures.faded(context, art, fadeToStart, w, h)
    }
}

/** The artworks shown so far, and their faded images by size, kept from screen to screen. */
private object ArtPictures {
    val revealed = HashSet<String>()

    private const val CACHE_BYTES = 16 * 1024 * 1024

    /** Of the height cut off the artwork to fit, this share is cut off above it (the rest below). */
    private const val CUT_ABOVE = 4
    private const val OPAQUE = 255
    private const val PERCENT = 100f

    /** Towards the text, the artwork is clear from this share of its width on (mirrored: up to the other). */
    private const val CLEAR_FROM = .85f
    private const val CLEAR_TO = .15f

    /** From the bottom, the artwork is clear from this share of its height up. */
    private const val CLEAR_ABOVE = .35f

    /** At the far edge it fades over this share of its width, at the top over this share of its height. */
    private const val EDGE_FADE = .12f
    private const val TOP_FADE = .18f

    private val cache = object : android.util.LruCache<String, Bitmap>(CACHE_BYTES) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    /** [art]'s image for [w] by [h] pixels, faded as LivingArtPicture says, at the user's intensity. */
    fun faded(context: Context, art: LivingArt.Art, fadeToStart: Boolean, w: Int, h: Int): Bitmap? {
        val strength = LivingArt.intensity(context)
        val key = "${art.res}/$w/$h/$fadeToStart/$strength"
        return cache.get(key) ?: LivingArt.bitmap(context, art)?.let { image ->
            fade(image, w, h, fadeToStart, strength).also { cache.put(key, it) }
        }
    }

    private fun fade(image: Bitmap, w: Int, h: Int, fadeToStart: Boolean, strength: Int): Bitmap {
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        // Centre-crop the artwork into the view.
        val scale = maxOf(w / image.width.toFloat(), h / image.height.toFloat())
        val sw = (w / scale).toInt(); val sh = (h / scale).toInt()
        val src = Rect(
            (image.width - sw) / 2, (image.height - sh) / CUT_ABOVE,
            (image.width + sw) / 2, (image.height - sh) / CUT_ABOVE + sh,
        )
        val draw = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            alpha = (OPAQUE * strength / PERCENT).toInt().coerceIn(0, OPAQUE)
        }
        canvas.drawBitmap(image, src, RectF(0f, 0f, w.toFloat(), h.toFloat()), draw)
        val mask = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
        fun fade(shader: Shader) { mask.shader = shader; canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), mask) }

        // Dissolve into the page: towards the content, the bottom, the far edge and the top.
        // Transparent at the first point, opaque from the second one on.
        fun ramp(x0: Float, y0: Float, x1: Float, y1: Float) =
            LinearGradient(x0, y0, x1, y1, 0x00000000, -0x1000000, Shader.TileMode.CLAMP)
        fade(if (fadeToStart) ramp(0f, 0f, w * CLEAR_FROM, 0f) else ramp(w.toFloat(), 0f, w * CLEAR_TO, 0f))
        fade(ramp(0f, h.toFloat(), 0f, h * CLEAR_ABOVE))
        val edge = w * EDGE_FADE
        fade(if (fadeToStart) ramp(w.toFloat(), 0f, w - edge, 0f) else ramp(0f, 0f, edge, 0f))
        fade(ramp(0f, 0f, 0f, h * TOP_FADE))
        return out
    }
}

/** Full-width artworks for the top of the home screen: five for the light theme, five for the dark. */
object HeroArt {
    /** The tag of the home header picture (HeroArtPicture's Modifier.testTag), for tests to find it on a page. */
    const val TAG = "hero-art"

    class Hero(
        val name: String,
        val res: Int,
        /** Where the subject is, 0 = left edge, 1 = right edge. */
        val focus: Float,
    )

    /**
     * Every header picture (res/drawable-nodpi/hero_<theme>_<n>), by name, with where its subject is. Listed here,
     * not looked up among R.drawable's fields at run time: the release build (R8) drops those fields.
     */
    private val catalog: List<Hero> = listOf(
        Hero("hero_dark_1", R.drawable.hero_dark_1, .36f),
        Hero("hero_dark_2", R.drawable.hero_dark_2, .70f),
        Hero("hero_dark_3", R.drawable.hero_dark_3, .50f),
        Hero("hero_dark_4", R.drawable.hero_dark_4, .50f),
        Hero("hero_dark_5", R.drawable.hero_dark_5, .62f),
        Hero("hero_light_1", R.drawable.hero_light_1, .78f),
        Hero("hero_light_2", R.drawable.hero_light_2, .32f),
        Hero("hero_light_3", R.drawable.hero_light_3, .30f),
        Hero("hero_light_4", R.drawable.hero_light_4, .38f),
        Hero("hero_light_5", R.drawable.hero_light_5, .66f),
    )

    /** Every header picture, in name order. */
    @JvmStatic fun all(): List<Hero> = catalog
    private var chosen: Pair<String, Hero>? = null

    /** The artwork for this theme, following the Living Art settings (off, per launch, daily, fixed). */
    @JvmStatic fun pick(c: Context, dark: Boolean): Hero? {
        if (!LivingArt.enabled(c)) return null
        val pool = catalog.filter { it.name.startsWith(if (dark) "hero_dark_" else "hero_light_") }
        if (pool.isEmpty()) return null
        val mode = LivingArt.mode(c)
        val day = if (mode == LivingArt.MODE_DAILY) LocalDate.now().toEpochDay() else 0
        val key = (if (dark) "d" else "l") + "/" + mode + "/" + day
        chosen?.let { (k, hero) -> if (k == key) return hero }
        val prefs = c.applicationContext.getSharedPreferences("coinfolio_living_art_v1", Context.MODE_PRIVATE)
        val hero = when (mode) {
            LivingArt.MODE_FIXED -> pool.first()
            LivingArt.MODE_DAILY -> pool[Math.floorMod(LocalDate.now().toEpochDay().toInt(), pool.size)]
            else -> {
                // A different picture at each launch, never the one shown last time.
                val last = prefs.getString("hero_last_" + (if (dark) "d" else "l"), null)
                val fresh = pool.filter { it.name != last }.ifEmpty { pool }
                fresh[Random.nextInt(fresh.size)].also {
                    prefs.edit().putString("hero_last_" + (if (dark) "d" else "l"), it.name).apply()
                }
            }
        }
        chosen = key to hero
        return hero
    }
}

/**
 * The home header picture in the room [modifier] gives it: centre-cropped around its subject, with a gradient from
 * the [page] colour that is strongest at the bottom (the picture flows into the page) and light at the top. Composed
 * once per size and cached; it fades in only the first time this picture is shown. A screen reader passes over it.
 */
@Composable
fun HeroArtPicture(hero: HeroArt.Hero, page: Int, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val fresh = remember { HeroPictures.revealed.add(hero.name) }
    FadingPicture(fresh, HERO_FADE_MS, modifier.testTag(HeroArt.TAG)) { w, h ->
        HeroPictures.composed(context, hero, page, w, h)
    }
}

/** The home header pictures shown so far, and their images by size and page colour, kept from screen to screen. */
private object HeroPictures {
    val revealed = HashSet<String>()

    private const val CACHE_BYTES = 12 * 1024 * 1024

    /** Of the height cut off the picture to fit, this share is cut off above it (the rest below). */
    private const val CUT_ABOVE = .35f

    /** The veil: this strong at the top, then part way down, lower down and solid at the bottom. */
    private const val VEIL_TOP = .52f
    private const val VEIL_MIDDLE = .64f
    private const val VEIL_LOW = .86f

    /** Where down the picture the veil is as strong as VEIL_MIDDLE and VEIL_LOW. */
    private const val MIDDLE_AT = .45f
    private const val LOW_AT = .8f
    private val VEIL = floatArrayOf(VEIL_TOP, VEIL_MIDDLE, VEIL_LOW, 1f)
    private val VEIL_AT = floatArrayOf(0f, MIDDLE_AT, LOW_AT, 1f)
    private const val OPAQUE = 255
    private const val ALPHA_SHIFT = 24
    private const val RGB = 0x00FFFFFF

    private val cache = object : android.util.LruCache<String, Bitmap>(CACHE_BYTES) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    /** [hero]'s image for [w] by [h] pixels on a page of colour [page], veiled as HeroArtPicture says. */
    fun composed(context: Context, hero: HeroArt.Hero, page: Int, w: Int, h: Int): Bitmap? {
        val key = "${hero.res}/$w/$h/$page"
        return cache.get(key) ?: decoded(context, hero, w, h)?.let { image ->
            veiled(image, hero, page, w, h).also { cache.put(key, it) }
        }
    }

    /** [hero]'s image, decoded at the smallest size that still covers [w] by [h] pixels. */
    private fun decoded(context: Context, hero: HeroArt.Hero, w: Int, h: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeResource(context.resources, hero.res, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= w && bounds.outHeight / (sample * 2) >= h) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeResource(context.resources, hero.res, options)
    }

    /** [image] cropped around the subject into [w] by [h] pixels (then recycled), under a veil of [page]. */
    private fun veiled(image: Bitmap, hero: HeroArt.Hero, page: Int, w: Int, h: Int): Bitmap {
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val scale = maxOf(w / image.width.toFloat(), h / image.height.toFloat())
        val sw = (w / scale).toInt(); val sh = (h / scale).toInt()
        val left = ((image.width - sw) * hero.focus).toInt().coerceIn(0, image.width - sw)
        val top = ((image.height - sh) * CUT_ABOVE).toInt().coerceIn(0, image.height - sh)
        canvas.drawBitmap(image, Rect(left, top, left + sw, top + sh), RectF(0f, 0f, w.toFloat(), h.toFloat()),
            Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        image.recycle()
        // Page-coloured veil: light at the top, stronger lower down, solid at the very bottom.
        fun tone(alpha: Float) = (Math.round(alpha * OPAQUE) shl ALPHA_SHIFT) or (page and RGB)
        val veil = Paint().apply {
            shader = LinearGradient(
                0f, 0f, 0f, h.toFloat(), VEIL.map(::tone).toIntArray(), VEIL_AT, Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), veil)
        return out
    }
}

/** How long a newly shown artwork takes to fade in. */
private const val ART_FADE_MS = 320

/** How long a newly shown home header picture takes to fade in. */
private const val HERO_FADE_MS = 420

/** Quick at first, then slowing down (DecelerateInterpolator). */
private val Decelerate = Easing { 1f - (1f - it) * (1f - it) }

/**
 * A picture filling its place ([modifier]), made by [picture] for its size in pixels (null: nothing to show); turned
 * over in a language read from the right, where the text over its calm side begins at the right.
 * When [fresh] (new to the screen) and animations are on, it fades in over [fadeMillis]; otherwise
 * it is there at once.
 */
@Composable
private fun FadingPicture(
    fresh: Boolean,
    fadeMillis: Int,
    modifier: Modifier = Modifier,
    picture: (Int, Int) -> Bitmap?,
) {
    val fades = fresh && ValueAnimator.areAnimatorsEnabled()
    val shown = remember { Animatable(if (fades) 0f else 1f) }
    LaunchedEffect(fades) { if (fades) shown.animateTo(1f, tween(fadeMillis, easing = Decelerate)) }
    Spacer(
        modifier.fillMaxSize().drawWithCache {
            val w = size.width.toInt()
            val h = size.height.toInt()
            val image = if (w <= 0 || h <= 0) null else picture(w, h)?.asImageBitmap()
            onDrawBehind { if (image != null) fromStart { drawImage(image, alpha = shown.value) } }
        },
    )
}
