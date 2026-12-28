package com.coinfolio.portfolio

import java.util.Locale

/**
 * A language the app speaks: what it calls itself ([title], never translated, so that everyone finds their own), the
 * [locale] its dates and capitals are written in and how it writes [numbers]. Russian is the app's own (res/values),
 * the others are in res/values-xx; all but Russian and English were translated by a machine ([automatic]).
 */
enum class Language(
    val code: String,
    val title: String,
    val numbers: NumberStyle,
    private val writing: Writing = Writing(),
    tag: String = code,
) {
    EN("en", "English", NumberStyle(',', '.')),
    RU("ru", "Русский", NumberStyle(NumberStyle.THIN, ',')),
    DE("de", "Deutsch", NumberStyle('.', ',', percent = NumberStyle.SPACED)),
    ES("es", "Español", NumberStyle('.', ',', percent = NumberStyle.SPACED)),
    FR("fr", "Français", NumberStyle(NumberStyle.THIN, ',', percent = NumberStyle.SPACED)),
    PT("pt", "Português", NumberStyle('.', ','), tag = "pt-BR"),
    TR("tr", "Türkçe", NumberStyle('.', ',', percent = NumberStyle.BEFORE)),
    UK("uk", "Українська", NumberStyle(NumberStyle.THIN, ',')),

    // Arabic is written with the digits of the amounts, 0 to 9, as finance apps write it.
    AR("ar", "العربية", NumberStyle(',', '.', marked = true), Writing(rtl = true, joined = true, comma = "، "),
        tag = "ar-u-nu-latn"),
    HE("he", "עברית", NumberStyle(',', '.', marked = true), Writing(rtl = true)),
    HI("hi", "हिन्दी", NumberStyle(',', '.', pairs = true), Writing(joined = true, stop = "।")),
    ZH("zh", "中文", NumberStyle(',', '.'), Writing(comma = "、", stop = "。"), tag = "zh-CN"),
    JA("ja", "日本語", NumberStyle(',', '.'), Writing(comma = "、", stop = "。")),
    KO("ko", "한국어", NumberStyle(',', '.')),
    ;

    val locale: Locale = Locale.forLanguageTag(tag)

    /** Written from right to left: the pages are mirrored. */
    val rtl: Boolean get() = writing.rtl

    /** Its letters are joined to each other or drawn into one: a space between them would tear a word. */
    val joined: Boolean get() = writing.joined

    /** What stands between the names of a list. */
    val comma: String get() = writing.comma

    /** What closes a sentence. */
    val stop: String get() = writing.stop

    /** Translated by a machine and not checked by a native speaker yet. */
    val automatic: Boolean get() = this != RU && this != EN

    companion object {
        /** The language chosen as [code]; null for the phone's or for a code this version does not know. */
        @JvmStatic fun of(code: String): Language? = entries.find { it.code == code }

        /**
         * The language of a phone that speaks [spoken] (ISO 639 letters), the preferred one first: the first of them
         * the app speaks, Russian where it is commonly read, English when there is none.
         */
        fun ofPhone(spoken: List<String>): Language =
            spoken.firstNotNullOfOrNull { of(OLD_CODES[it] ?: it) ?: RU.takeIf { _ -> it in READ_RUSSIAN } } ?: EN

        /** How older Androids call Hebrew. */
        private val OLD_CODES = mapOf("iw" to "he")
        private val READ_RUSSIAN = setOf("be", "kk", "ky", "tg", "uz")
    }
}

/** How a language is written, where it differs from Russian: see [Language]'s properties of the same names. */
private class Writing(
    val rtl: Boolean = false,
    val joined: Boolean = false,
    val comma: String = ", ",
    val stop: String = ".",
)
