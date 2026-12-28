package com.coinfolio.portfolio.data

import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build
import com.coinfolio.portfolio.BuildConfig
import java.security.MessageDigest

/**
 * Whose build this app is, by the certificate it is signed with. It is said on «Безопасность» and stops nobody: a
 * changed copy of the app can leave the check out, so what really keeps one from the user's data is outside the app
 * (Google's sign-in knows the certificate, App Check asks Play Integrity; docs/security.md).
 */
enum class BuildOrigin {
    /** Signed with the developer's own key. */
    DEVELOPER,

    /** Installed by Google Play, which signs with a key of its own and has checked it. */
    STORE,

    /** A build for testing. */
    TEST,

    /** Signed by someone else: changed by them, or built by them. */
    UNKNOWN,
    ;

    companion object {
        private const val PLAY = "com.android.vending"

        /** SHA-256 of the certificates the app is released with (docs/release.md). */
        private val OWN = setOf("9ec4a87db2be4790b892b148b26b489e7c45b753d6ce879b29b84aba45f449ea")

        fun of(context: Context, testing: Boolean = BuildConfig.DEBUG): BuildOrigin = when {
            testing -> TEST
            certificates(context).any { it in OWN } -> DEVELOPER
            installer(context) == PLAY -> STORE
            else -> UNKNOWN
        }

        /** SHA-256 of the certificates this app is signed with now; none when Android does not say. */
        private fun certificates(context: Context): List<String> = try {
            signers(context).map { signer ->
                MessageDigest.getInstance("SHA-256").digest(signer.toByteArray()).joinToString("") { "%02x".format(it) }
            }
        } catch (ignored: PackageManager.NameNotFoundException) {
            emptyList()
        }

        private fun signers(context: Context): List<Signature> {
            val packages = context.packageManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val info = packages.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
                return info.signingInfo?.apkContentsSigners.orEmpty().toList()
            }
            @Suppress("DEPRECATION", "PackageManagerGetSignatures") // the only way before Android 9; all are looked at
            return packages.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES).signatures.orEmpty()
                .toList()
        }

        private fun installer(context: Context): String? = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                context.packageManager.getInstallSourceInfo(context.packageName).installingPackageName
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getInstallerPackageName(context.packageName)
            }
        }.getOrNull()
    }
}
