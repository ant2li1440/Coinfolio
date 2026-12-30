package com.coinfolio.portfolio

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.coinfolio.portfolio.data.wallets.AddressCheck
import com.coinfolio.portfolio.data.wallets.AddressCode
import com.coinfolio.portfolio.data.wallets.Refusal
import com.coinfolio.portfolio.data.wallets.WalletAddresses
import com.coinfolio.portfolio.ui.wallets.ScanActions
import com.coinfolio.portfolio.ui.wallets.ScanScreen
import com.coinfolio.portfolio.ui.wallets.ScanState

/**
 * Reads a wallet's address from the QR code that the wallet shows on a computer or another phone. It closes with the
 * first address it reads (AddressScan); of a code that says anything else it tells what that is and goes on looking.
 * Nothing read is kept or sent, and a secret code least of all.
 *
 * Android is asked for the camera here, once its owner wants to scan, and not before. No other app can start this
 * screen (the manifest does not export it), and it shows nothing of the portfolio; over a locked app it closes.
 */
class ScanActivity : ComponentActivity() {
    private val scan: AddressScan get() = AppContainer.of(this).addressScan
    private var state by mutableStateOf(ScanState())

    /** Android asks for the camera no more: only the phone's settings can still allow it. */
    private var settled = false
    private var over = false

    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        settled = !allowed && !shouldShowRequestPermissionRationale(CAMERA)
        state = state.copy(allowed = allowed)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        AuroraTheme.applyThemeResource(this)
        super.onCreate(savedInstanceState)
        val bars = SystemBarStyle.dark(Color.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        AppLanguage.direct(window)
        lifecycle.addObserver(ScreenWatch(this, AppContainer.of(this).appLock))
        val camera = AppContainer.of(this).codeCamera
        val actions = ScanActions(::finish, { close(null) }, ::allow)
        setContent {
            ScanScreen(state, actions) { camera.view(this, ::read) { state = state.copy(failed = true) } }
        }
        // Made again by Android after the app was closed: what was to be read is not known any more.
        if (scan.asked == null) finish() else if (savedInstanceState == null && !allowed()) allow()
    }

    override fun onStart() {
        super.onStart()
        ScreenGuard.protect(this)
    }

    override fun onResume() {
        super.onResume()
        if (AppContainer.of(this).appLock.locked()) finish()
        state = state.copy(allowed = allowed())
    }

    /** A code in sight says [code]: an address ends the scan, anything else is told. */
    internal fun read(code: String) {
        if (over) return
        val address = AddressCode.address(code)
        val refusal = (WalletAddresses.check(address) as? AddressCheck.Refused)?.refusal
        when {
            AddressCode.isLink(code) -> state = state.copy(refused = R.string.scan_a_link)
            // Of three networks only the owner can tell it: asked once this screen is closed.
            refusal == null || refusal == Refusal.UNCLEAR -> close(address)
            refusal in Refusal.SECRETS -> state = state.copy(refused = R.string.scan_a_secret)
            else -> state = state.copy(refused = refusal.said())
        }
    }

    private fun close(address: String?) {
        over = true
        scan.done(address)
        finish()
    }

    private fun allowed() = checkSelfPermission(CAMERA) == PackageManager.PERMISSION_GRANTED

    private fun allow() {
        if (settled) {
            startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)),
            )
        } else {
            permission.launch(CAMERA)
        }
    }

    companion object {
        private const val CAMERA = Manifest.permission.CAMERA

        fun intent(context: Context): Intent = Intent(context, ScanActivity::class.java)
    }
}
