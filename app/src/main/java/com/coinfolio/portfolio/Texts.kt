package com.coinfolio.portfolio

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import java.lang.ref.WeakReference
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The app's texts kept in its resources, in the language the app shows ([AppLanguage.current]: the phone's language,
 * or the one chosen in the app), whatever language the phone itself is in: Russian, the app's own, from res/values,
 * the others from their own folders.
 */
object Texts {
    /**
     * The resources last asked for: of which application (held weakly, so a static field keeps no context), in which
     * language.
     */
    private class Held(app: Context, val language: Language, val resources: Resources) {
        val app = WeakReference(app)
    }

    @Volatile private var held: Held? = null

    /**
     * The app's resources in the language it shows now. Lint asks an app that changes its language to keep every
     * language in an App Bundle: app/build.gradle does (bundle.language.enableSplit = false), though lint does not
     * read it there.
     */
    @SuppressLint("AppBundleLocaleChanges")
    @JvmStatic
    fun resources(context: Context): Resources {
        val app = context.applicationContext ?: context
        val language = AppLanguage.current
        held?.let { if (it.app.get() === app && it.language == language) return it.resources }
        val config = Configuration(app.resources.configuration)
        config.setLocale(locale())
        val resources = app.createConfigurationContext(config).resources
        held = Held(app, language, resources)
        return resources
    }

    /** The text [id] in the language the app shows. */
    @JvmStatic fun get(context: Context, @StringRes id: Int): String = resources(context).getString(id)

    /**
     * The text [id] in the language the app shows, with [args] in its places (%1$s, …). Given no [args], the text as
     * it is: a text that is not a format («Доходность, %») is never read as one.
     */
    @JvmStatic fun get(context: Context, @StringRes id: Int, vararg args: Any): String =
        if (args.isEmpty()) get(context, id) else resources(context).getString(id, *args)

    /**
     * The text [id] for [count] in the language the app shows, in the form that language gives that count («1 монета»,
     * «2 монеты», «5 монет»; "1 coin", "2 coins"), with [args] in its places.
     */
    @JvmStatic fun plural(context: Context, @PluralsRes id: Int, count: Int, vararg args: Any): String =
        resources(context).getQuantityString(id, count, *args)

    /** The language the app shows, as a Locale: the one its dates and capitals are written in. */
    @JvmStatic fun locale(): Locale = AppLanguage.current.locale

    /** [text], a phrase without its full stop, closed as the language closes a sentence. */
    @JvmStatic fun sentence(text: String): String = text + AppLanguage.current.stop

    /** [items] one after another, as the language lists them. */
    @JvmStatic fun list(items: Iterable<String>): String = items.listed()

    /** Dates written by the pattern [pattern] (a text of the resources) in the language the app shows. */
    @JvmStatic fun dates(context: Context, @StringRes pattern: Int): DateTimeFormatter =
        DateTimeFormatter.ofPattern(get(context, pattern), locale())

    /**
     * The moment [at] as a clock in [zone] tells it, written by [pattern] in the language the app shows, with
     * no-break spaces: a line wraps before or after the date, never inside it («1» at the end of one line and
     * «Jan 12:00» on the next).
     */
    @JvmStatic fun date(context: Context, @StringRes pattern: Int, at: Long, zone: ZoneId): String =
        dates(context, pattern).withZone(zone).format(Instant.ofEpochMilli(at)).replace(' ', NO_BREAK)

    /** The no-break space that keeps a date in one piece. */
    private const val NO_BREAK = '\u00A0'
}

/** These one after another, each as [say] says it, with the mark the app's language puts between names in a list. */
fun <T> Iterable<T>.listed(say: (T) -> CharSequence = { it.toString() }): String =
    joinToString(AppLanguage.current.comma, transform = say)
