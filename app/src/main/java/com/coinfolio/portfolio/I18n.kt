package com.coinfolio.portfolio

import android.content.Context
import android.os.LocaleList
import android.text.Spanned
import android.util.LruCache
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import java.util.regex.Matcher
import java.util.regex.Pattern

/**
 * Interface language: Russian (the source language of the app) or English.
 *
 * Russian texts are written once in the code; in English mode [tr] looks each one up in
 * [I18nDictionary], first as a whole and then by its fragments, so texts assembled from
 * pieces ("Ежедневная сводка в " + time) translate too. Numbers and user data are left as
 * they are. Texts built from figures (analysis, summaries) choose their wording with [t].
 */
object I18n {
    const val SYSTEM = "system"
    const val RU = "ru"
    const val EN = "en"
    private const val PREFS = "coinfolio_language_v1"

    @JvmStatic
    @Volatile
    var english: Boolean = false
        private set

    private val cache = LruCache<String, String>(2048)
    private val cyrillic = Pattern.compile("[\\u0400-\\u04FF]")
    private val fragments: Pattern by lazy {
        // Short words ("в", "на", "по") translate only as whole texts, never inside user data.
        val keys = I18nDictionary.EN.keys.filter { key ->
            cyrillic.matcher(key).find() && (key.count { it.isLetter() } >= 4 || key.any { it.isDigit() })
        }.sortedByDescending { it.length }
        Pattern.compile(keys.joinToString("|") { key ->
            val start = if (key.first().isLetter()) "(?<!\\p{L})" else ""
            val end = if (key.last().isLetter()) "(?!\\p{L})" else ""
            start + Pattern.quote(key) + end
        })
    }

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @JvmStatic fun mode(c: Context): String = prefs(c).getString("mode", null) ?: SYSTEM

    /**
     * Called before the first screen. Phones already using the app keep Russian; a new
     * install follows the phone language (Russian-speaking locales → Russian, others → English).
     */
    @JvmStatic fun init(c: Context) {
        val p = prefs(c)
        if (!p.contains("mode")) {
            val existing = c.getSharedPreferences("MainActivity", Context.MODE_PRIVATE).all.isNotEmpty()
            p.edit().putString("mode", if (existing) RU else SYSTEM).apply()
        }
        use(resolve(c))
    }

    @JvmStatic fun setMode(c: Context, mode: String) {
        prefs(c).edit().putString("mode", mode).apply()
        use(resolve(c))
    }

    private fun resolve(c: Context) = when (mode(c)) {
        EN -> true
        RU -> false
        else -> LocaleList.getDefault()[0].language !in setOf("ru", "be", "kk", "ky", "tg", "uz")
    }

    /** For tests and the visual harness. */
    @JvmStatic fun use(englishText: Boolean) {
        english = englishText
        Formats.english = englishText
        cache.evictAll()
    }

    /** Picks the wording for the current language. */
    @JvmStatic fun t(ru: String, en: String): String = if (english) en else ru

    @JvmStatic fun tr(text: String?): String? {
        if (text == null || !english || text.isEmpty() || !cyrillic.matcher(text).find()) return text
        cache.get(text)?.let { return it }
        val out = I18nDictionary.EN[text] ?: replaceFragments(text)
        cache.put(text, out)
        return out
    }

    @JvmStatic fun tr(text: CharSequence?): CharSequence? =
        if (text == null || text is Spanned) text else tr(text.toString())

    @JvmStatic fun tr(items: Array<CharSequence>?): Array<CharSequence>? =
        if (!english || items == null) items else Array(items.size) { tr(items[it]) ?: "" }

    private fun replaceFragments(text: String): String {
        val m: Matcher = fragments.matcher(text)
        val out = StringBuffer()
        var any = false
        while (m.find()) {
            any = true
            m.appendReplacement(out, Matcher.quoteReplacement(I18nDictionary.EN[m.group()] ?: m.group()))
        }
        if (!any) return text
        m.appendTail(out)
        return out.toString()
    }

    /** Translates every label, hint and description in a freshly built screen or dialog. */
    @JvmStatic fun translateTree(view: View?) {
        if (!english || view == null) return
        view.contentDescription?.let { d ->
            if (d !is Spanned) tr(d.toString())?.let { if (it != d.toString()) view.contentDescription = it }
        }
        if (view is EditText) {
            view.hint?.let { h -> tr(h)?.let { if (it != h) view.hint = it } }
        } else if (view is TextView) {
            val text = view.text
            if (text != null && text !is Spanned) {
                val done = tr(text.toString())
                if (done != text.toString()) view.text = done
            }
        }
        if (view is ViewGroup) for (i in 0 until view.childCount) translateTree(view.getChildAt(i))
    }
}

/** A TextView whose texts follow the interface language, including ones set later. */
class LocalizedTextView(context: Context) : TextView(context) {
    override fun setText(text: CharSequence?, type: BufferType?) {
        super.setText(I18n.tr(text), type)
    }
}
