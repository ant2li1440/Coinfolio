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
import android.view.View
import android.view.animation.DecelerateInterpolator
import java.time.LocalDate
import kotlin.random.Random

/**
 * "Living Art": local WebP artworks (marble, silk, sculpture, columns, architecture) used as
 * quiet accents that dissolve into the page. Never generated at run time, never over charts.
 */
object LivingArt {
    const val MODE_LAUNCH = "launch"
    const val MODE_CARD = "card"
    const val MODE_DAILY = "daily"
    const val MODE_FIXED = "fixed"

    /** Category ids with their Russian names, in settings order. */
    @JvmField val CATEGORIES = linkedMapOf(
        "sculpture" to "Античные скульптуры",
        "column" to "Колонны",
        "architecture" to "Классическая архитектура",
        "marble_white" to "Белый мрамор",
        "granite_black" to "Чёрный гранит",
        "marble_emerald" to "Изумрудный мрамор",
        "marble_burgundy" to "Бордовый мрамор",
        "silk_burgundy" to "Бордовый шёлк",
    )

    class Art(val name: String, val category: String, val res: Int)

    private const val PREFS = "coinfolio_living_art_v1"
    private val catalog: List<Art> by lazy {
        R.drawable::class.java.fields.mapNotNull { field ->
            val name = field.name
            if (!name.startsWith("art_")) return@mapNotNull null
            val category = name.removePrefix("art_").substringBeforeLast('_')
            if (category !in CATEGORIES) null else Art(name, category, field.getInt(null))
        }.sortedBy { it.name }
    }
    private val chosen = HashMap<String, Pair<String?, Art>>()

    @JvmStatic fun all(): List<Art> = catalog

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    @JvmStatic fun enabled(c: Context) = prefs(c).getBoolean("enabled", true)
    @JvmStatic fun setEnabled(c: Context, on: Boolean) { prefs(c).edit().putBoolean("enabled", on).apply(); chosen.clear() }
    @JvmStatic fun mode(c: Context): String = prefs(c).getString("mode", MODE_LAUNCH) ?: MODE_LAUNCH
    @JvmStatic fun setMode(c: Context, mode: String) { prefs(c).edit().putString("mode", mode).apply(); chosen.clear() }
    @JvmStatic fun fixed(c: Context): String? = prefs(c).getString("fixed", null)
    @JvmStatic fun setFixed(c: Context, name: String?) { prefs(c).edit().putString("fixed", name).apply(); chosen.clear() }
    /** 10–80: how strongly the artwork shows through. */
    @JvmStatic fun intensity(c: Context): Int = prefs(c).getInt("intensity", 45)
    @JvmStatic fun setIntensity(c: Context, value: Int) { prefs(c).edit().putInt("intensity", value.coerceIn(10, 80)).apply() }
    @JvmStatic fun categories(c: Context): Set<String> =
        prefs(c).getStringSet("categories", null)?.toSet() ?: CATEGORIES.keys
    @JvmStatic fun setCategories(c: Context, ids: Set<String>) {
        prefs(c).edit().putStringSet("categories", HashSet(ids)).apply(); chosen.clear()
    }

    /** Light pages take the pale works; dark pages also take the dark stones and silk. */
    private fun suits(art: Art, dark: Boolean) =
        if (dark) art.category != "marble_white" else art.category !in setOf("granite_black", "marble_emerald", "marble_burgundy")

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
 * Draws one artwork that fades into the page towards [fadeToStart] and the bottom, at the
 * user's intensity. The faded image is composed once per size and cached, so redrawing the
 * screen costs one bitmap draw; it fades in only the first time this artwork is shown.
 */
class LivingArtView(context: Context, private val art: LivingArt.Art?, private val fadeToStart: Boolean = true) : View(context) {
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val strength = LivingArt.intensity(context)
    private var composed: Bitmap? = null
    private var shown = 1f

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        isClickable = false
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        composed = if (art == null || w <= 0 || h <= 0) null else compose(w, h)
    }

    private fun compose(w: Int, h: Int): Bitmap? {
        val key = "${art!!.res}/$w/$h/$fadeToStart/$strength"
        cache.get(key)?.let { return it }
        val image = LivingArt.bitmap(context, art) ?: return null
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        // Centre-crop the artwork into the view.
        val scale = maxOf(w / image.width.toFloat(), h / image.height.toFloat())
        val sw = (w / scale).toInt(); val sh = (h / scale).toInt()
        val src = Rect((image.width - sw) / 2, (image.height - sh) / 4, (image.width + sw) / 2, (image.height - sh) / 4 + sh)
        val draw = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { alpha = (255 * strength / 100f).toInt().coerceIn(0, 255) }
        canvas.drawBitmap(image, src, RectF(0f, 0f, w.toFloat(), h.toFloat()), draw)
        val mask = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
        fun fade(shader: Shader) { mask.shader = shader; canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), mask) }
        // Dissolve into the page: towards the content, the bottom, the far edge and the top.
        fade(if (fadeToStart) LinearGradient(0f, 0f, w * .85f, 0f, 0x00000000, -0x1000000, Shader.TileMode.CLAMP)
             else LinearGradient(w.toFloat(), 0f, w * .15f, 0f, 0x00000000, -0x1000000, Shader.TileMode.CLAMP))
        fade(LinearGradient(0f, h.toFloat(), 0f, h * .35f, 0x00000000, -0x1000000, Shader.TileMode.CLAMP))
        val edge = w * .12f
        fade(if (fadeToStart) LinearGradient(w.toFloat(), 0f, w - edge, 0f, 0x00000000, -0x1000000, Shader.TileMode.CLAMP)
             else LinearGradient(0f, 0f, edge, 0f, 0x00000000, -0x1000000, Shader.TileMode.CLAMP))
        fade(LinearGradient(0f, 0f, 0f, h * .18f, 0x00000000, -0x1000000, Shader.TileMode.CLAMP))
        cache.put(key, out)
        return out
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        // Screens are rebuilt often (quotes, sync); only a newly chosen artwork fades in.
        if (art == null || !revealed.add(art.name + "/" + fadeToStart) || !ValueAnimator.areAnimatorsEnabled()) return
        shown = 0f
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 320
            interpolator = DecelerateInterpolator()
            addUpdateListener { shown = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        val image = composed ?: return
        paint.alpha = (255 * shown).toInt().coerceIn(0, 255)
        canvas.drawBitmap(image, 0f, 0f, paint)
    }

    companion object {
        private val revealed = HashSet<String>()
        private val cache = object : android.util.LruCache<String, Bitmap>(16 * 1024 * 1024) {
            override fun sizeOf(key: String, value: Bitmap) = value.byteCount
        }
    }
}
