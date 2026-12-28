package com.coinfolio.portfolio

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What the app's code never does, whoever writes it next (docs/security.md): write the user's data to the phone's log
 * or to a crash report, talk without encryption, show pages of others inside the app, weaken the check of a server's
 * certificate, make up secrets from ordinary random numbers, or ask a wallet to sign or send.
 */
class CodeRulesTest {
    @Test fun nothingIsLoggedButTwoFailuresOfTheHistory() {
        // The two say that a chart or a recording failed: no amounts, addresses or keys are in them.
        val known = listOf("BalanceRecorder.java", "HistoryCharts.java")
        val logs = found(
            """\bLog\.[a-z]+\(|\bprintln\(|printStackTrace\(|System\.(out|err)|recordException\(|setCustomKey\(""",
        )
        assertEquals(known, logs.map { it.substringBefore(':') }.sorted())
        assertTrue(logs.toString(), logs.all { "Log.w(\"AuroraHistory\"" in it })
    }

    @Test fun nothingGoesUnencryptedOrUnchecked() {
        // The address by which Excel knows its own format is a name; nothing is fetched from it.
        nothing("""["'](http|ws)://""", except = "http://schemas.openxmlformats.org")
        nothing("X509TrustManager|HostnameVerifier|SSLSocketFactory|hostnameVerifier")
        nothing("""getInstance\("(MD5|SHA-?1|DES|RC4|AES")|/ECB/|HmacMD5""")
    }

    @Test fun noPageOrCodeOfOthersRunsInTheApp() {
        nothing("WebView|addJavascriptInterface|DexClassLoader|PathClassLoader|Runtime\\.getRuntime")
    }

    @Test fun secretsComeFromTheSecureRandomAlone() {
        // The home page's living picture is the one place for ordinary random numbers.
        val ordinary = found("""java\.util\.Random|kotlin\.random|Math\.random|ThreadLocalRandom""")
        assertEquals(listOf("LivingArt.kt"), ordinary.map { it.substringBefore(':') })
    }

    /** What an exchange may be asked is a list of its own (data/ReadOnlyRequests). */
    @Test fun noWalletIsAskedToSignOrSend() {
        nothing("eth_send|eth_sign|personal_sign|wallet_send|[sS]ignTransaction|[sS]ignMessage|sendTransaction\"")
        nothing("signAndSend|wallet_grantPermissions|solana_sign|/capital/withdraw/apply|/0/private/Withdraw\"")
    }

    /** The check itself: a line of code is found, a comment is not. */
    @Test fun aCommentIsNoCode() {
        val code = "/** Never Log.d(it). */\n * Log.d(it)\nval a = 1 // Log.d(it)\nLog.d(\"tag\", it)"
        assertEquals(listOf("""Log.d("tag", it)"""), code.lines().map(::spoken).filter { "Log.d" in it })
    }

    private fun nothing(pattern: String, except: String? = null) =
        assertEquals(emptyList<String>(), found(pattern).filter { except == null || except !in it })

    /** The lines of the app's code that hold [pattern], as "File.kt: the line". */
    private fun found(pattern: String): List<String> {
        val files = File(MAIN).walkTopDown().filter { it.extension == "kt" || it.extension == "java" }.toList()
        assertTrue("The check reads the app's code", files.size > MANY)
        val looked = Regex(pattern)
        return files.flatMap { file ->
            file.readLines().map(::spoken).filter(looked::containsMatchIn).map { "${file.name}: ${it.trim()}" }
        }
    }

    private companion object {
        const val MAIN = "src/main/java/com/coinfolio/portfolio"
        const val MANY = 300

        /** The line without its comment; a link's "//" starts none. */
        fun spoken(line: String): String {
            val start = line.trimStart()
            if (start.startsWith("*") || start.startsWith("/*") || start.startsWith("//")) return ""
            return line.replace(Regex("(?<=\\s)//\\s.*$"), "")
        }
    }
}
