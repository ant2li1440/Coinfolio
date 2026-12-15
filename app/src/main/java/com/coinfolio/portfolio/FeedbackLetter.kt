package com.coinfolio.portfolio

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build

/**
 * «Отзыв и предложения»: a letter to the developer, written in the phone's mail app. Its subject says it is about
 * Coinfolio; under the place for the text are the app's version and build, Android and the phone, which a reply to
 * a fault needs. Nothing else of the user's goes in it, and nothing is sent until the user sends it.
 */
object FeedbackLetter {
    /** The developer's address: the one on the privacy policy page. */
    const val ADDRESS = "ant2li1440@gmail.com"

    /**
     * The letter's text: the place to write, then the app's version and build, Android and its API level, and the
     * phone's maker and model.
     */
    @JvmStatic
    fun body(context: Context): String {
        val phone = Texts.get(context, R.string.feedback_phone, "${Build.MANUFACTURER} ${Build.MODEL}")
        return Texts.get(context, R.string.feedback_prompt) + "\n\n—\n" +
            "Coinfolio ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})\n" +
            "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n" + phone
    }

    /**
     * The letter for a mail app (ACTION_SENDTO, so only mail apps answer): the address, subject and text in the
     * mailto address and again as extras, as mail apps read one or the other.
     */
    @JvmStatic
    fun intent(context: Context): Intent {
        val subject = Texts.get(context, R.string.feedback_subject)
        val body = body(context)
        val mailto = "mailto:$ADDRESS?subject=${Uri.encode(subject)}&body=${Uri.encode(body)}"
        return Intent(Intent.ACTION_SENDTO, Uri.parse(mailto))
            .putExtra(Intent.EXTRA_EMAIL, arrayOf(ADDRESS))
            .putExtra(Intent.EXTRA_SUBJECT, subject)
            .putExtra(Intent.EXTRA_TEXT, body)
    }
}
