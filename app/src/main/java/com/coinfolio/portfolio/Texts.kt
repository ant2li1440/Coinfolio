package com.coinfolio.portfolio

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import java.lang.ref.WeakReference
import java.util.Locale

/**
 * The app's texts kept in its resources, in the language the app shows ([I18n.english]: the phone's language, or the
 * one chosen in the app), whatever language the phone itself is in: Russian, the app's own, from res/values, English
 * from res/values-en. A text moved here from the code says in English what [I18n.tr] made of its Russian.
 */
object Texts {
    private val russian = Locale.forLanguageTag("ru")

    /**
     * The resources last asked for: of which application (held weakly, so a static field keeps no context), in which
     * language.
     */
    private class Held(app: Context, val english: Boolean, val resources: Resources) {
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
        val english = I18n.english
        held?.let { if (it.app.get() === app && it.english == english) return it.resources }
        val config = Configuration(app.resources.configuration)
        config.setLocale(if (english) Locale.ENGLISH else russian)
        val resources = app.createConfigurationContext(config).resources
        held = Held(app, english, resources)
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
}
