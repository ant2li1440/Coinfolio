package com.coinfolio.portfolio

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import java.util.Locale
import org.robolectric.RuntimeEnvironment

/**
 * The app's text that says [russian] in Russian, in the language the app shows now: what a screen shows where the
 * app's resources give that text. A text without Russian letters is shown as it is written (a name, a ticker, a
 * number). A text made of a resource with one name in its place («Подключить OKX» of «Подключить %1$s») is that
 * resource with the same name. Tests know the app's texts by their Russian, and find them so on a screen in either
 * language; a Russian text no resource gives fails the test.
 */
internal fun shownText(russian: String): String {
    if (!russian.isRussian()) return russian
    val app = RuntimeEnvironment.getApplication()
    val config = Configuration(app.resources.configuration).apply { setLocale(Locale.forLanguageTag("ru")) }
    val resources = app.createConfigurationContext(config).resources
    val ids = R.string::class.java.fields.map { it.getInt(null) }
    val exact = ids.firstOrNull { resources.getString(it) == russian }
    return if (exact != null) Texts.get(app, exact) else madeOfAFormat(app, resources, ids, russian)
}

/** [russian] made of one of [ids], a format with one name in its place, as the app says it with the same name. */
private fun madeOfAFormat(app: Context, resources: Resources, ids: List<Int>, russian: String): String {
    for (id in ids) {
        val parts = resources.getString(id).split("%1\$s")
        if (parts.size != 2 || parts.any { '%' in it }) continue
        val made = Regex(Regex.escape(parts[0]) + "(.+)" + Regex.escape(parts[1])).matchEntire(russian)
        val name = made?.groupValues?.get(1)
        if (name != null && !name.isRussian()) return Texts.get(app, id, name)
    }
    throw AssertionError("No text of the app's resources says «$russian»")
}

private fun String.isRussian() = any { it in 'Ѐ'..'ӿ' }
