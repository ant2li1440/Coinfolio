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
 * user's intensity, and appears with a soft fade the first time it is attached.
 */
class LivingArtView(context: Context, private val art: LivingArt.Art?, private val fadeToStart: Boolean = true) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val mask = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
    private val bitmap: Bitmap? = art?.let { LivingArt.bitmap(context, it) }
    private val strength = LivingArt.intensity(context) / 100f
    private var shown = 1f

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        isClickable = false
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (bitmap == null || !ValueAnimator.areAnimatorsEnabled()) return
        shown = 0f
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 320
            interpolator = DecelerateInterpolator()
            addUpdateListener { shown = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        val image = bitmap ?: return
        if (width == 0 || height == 0) return
        val layer = canvas.saveLayer(0f, 0f, width.toFloat(), height.toFloat(), null)
        // Centre-crop the artwork into the view.
        val scale = maxOf(width / image.width.toFloat(), height / image.height.toFloat())
        val w = (width / scale).toInt(); val h = (height / scale).toInt()
        val src = Rect((image.width - w) / 2, (image.height - h) / 4, (image.width + w) / 2, (image.height - h) / 4 + h)
        paint.alpha = (255 * strength * shown).toInt().coerceIn(0, 255)
        canvas.drawBitmap(image, src, RectF(0f, 0f, width.toFloat(), height.toFloat()), paint)
        // Dissolve into the page: horizontally towards the content, and towards the bottom.
        val fx = if (fadeToStart) LinearGradient(0f, 0f, width * .85f, 0f, 0x00000000, -0x1000000, Shader.TileMode.CLAMP)
                 else LinearGradient(width.toFloat(), 0f, width * .15f, 0f, 0x00000000, -0x1000000, Shader.TileMode.CLAMP)
        mask.shader = fx
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), mask)
        mask.shader = LinearGradient(0f, height.toFloat(), 0f, height * .35f, 0x00000000, -0x1000000, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), mask)
        // A short fade on the far edge too, so the artwork never ends on a hard line.
        val edge = width * .12f
        mask.shader = if (fadeToStart) LinearGradient(width.toFloat(), 0f, width - edge, 0f, 0x00000000, -0x1000000, Shader.TileMode.CLAMP)
                      else LinearGradient(0f, 0f, edge, 0f, 0x00000000, -0x1000000, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), mask)
        mask.shader = LinearGradient(0f, 0f, 0f, height * .18f, 0x00000000, -0x1000000, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), mask)
        canvas.restoreToCount(layer)
    }
}
