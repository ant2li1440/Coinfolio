package com.coinfolio.portfolio.data

import android.content.Context

/** The address a sign-in link was last sent to, kept until the link signs in; a fake replaces it in tests. */
interface SignInLinkEmail {
    var email: String?
}

/** Kept in its own preferences file: the link still signs in when Android closed the app while the mail was read. */
class StoredSignInLinkEmail(context: Context) : SignInLinkEmail {
    private val prefs = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    override var email: String?
        get() = prefs.getString(KEY, null)
        set(value) {
            prefs.edit().apply { if (value == null) remove(KEY) else putString(KEY, value) }.apply()
        }

    private companion object {
        const val FILE = "coinfolio_sign_in_link_v1"
        const val KEY = "email"
    }
}
