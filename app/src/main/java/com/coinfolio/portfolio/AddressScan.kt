package com.coinfolio.portfolio

import android.content.Context
import android.content.pm.PackageManager
import com.coinfolio.portfolio.data.wallets.Wallet

/**
 * What the camera is asked to read (ScanActivity) and what it read. It is only ever in memory, not in what one screen
 * hands Android for another: an account's key may be in the code. If the phone closes the app meanwhile, the code is
 * scanned again.
 */
internal class AddressScan {
    /** An address of the connected wallet [owner], one of [kind], or of a new one (null). */
    class Asked(val kind: Wallet, val owner: String?)

    /** What came of [asked]: the [address], or null to type it by hand instead. */
    class Answer(val asked: Asked, val address: String?)

    /** What is being read; null when nothing is. */
    var asked: Asked? = null
        private set
    private var answer: Answer? = null

    fun begin(kind: Wallet, owner: String?) {
        asked = Asked(kind, owner)
        answer = null
    }

    /** The code said [address]; or, for null, its owner chose to type it. */
    fun done(address: String?) {
        answer = asked?.let { Answer(it, address) }
    }

    /** The answer, once; null while there is none. */
    fun take(): Answer? = answer?.also {
        answer = null
        asked = null
    }

    companion object {
        /** Whether this phone has a camera to read a code with. */
        fun possible(context: Context): Boolean =
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)
    }
}
