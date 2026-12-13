package com.coinfolio.portfolio.data

import android.content.Context
import com.coinfolio.portfolio.data.imports.ColumnMemory

/** One text kept on this device, in the app's preferences file [file] under [key]. */
class PreferenceText(
    private val context: Context,
    private val file: String,
    private val key: String,
) : ColumnMemory.Store {
    private val preferences get() = context.getSharedPreferences(file, Context.MODE_PRIVATE)

    override fun read(): String? = preferences.getString(key, null)

    override fun write(text: String) {
        preferences.edit().putString(key, text).apply()
    }
}
