@file:JvmName("SavedStates")

package com.coinfolio.portfolio

import android.os.Bundle
import android.os.Parcel

/** [state] written out and read back, as the system keeps an activity's saved state while its process is gone. */
fun parcelled(state: Bundle): Bundle {
    val parcel = Parcel.obtain()
    try {
        parcel.writeBundle(state)
        parcel.setDataPosition(0)
        return checkNotNull(parcel.readBundle(FormMemory::class.java.classLoader))
    } finally {
        parcel.recycle()
    }
}
