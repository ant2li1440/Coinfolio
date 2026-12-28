package com.coinfolio.portfolio.data

import com.coinfolio.portfolio.R
import com.coinfolio.portfolio.domain.UserTexts
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.text.Normalizer
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters
import org.json.JSONException
import org.json.JSONObject

/**
 * A copy of the portfolio under a password: a JSON file that says how it was made and holds the usual copy
 * ([BackupJson], unchanged) encrypted. The key comes from the password by Argon2id (RFC 9106), slow on purpose, so a
 * file someone got hold of cannot be guessed at quickly; the copy is encrypted by AES-256-GCM, which also tells a
 * wrong password and a changed file. Nothing here is of the app's own making but the names of the fields, so that the
 * same file can be opened on another platform (docs/security.md).
 */
object SealedBackup {
    /** What making a key costs: memory in KiB, passes over it, and lanes. */
    internal data class Cost(val memory: Int, val passes: Int, val lanes: Int)

    /** A key made from a password with its [salt] and [cost]: what encrypts copies, without the password. */
    class Key internal constructor(
        internal val salt: ByteArray,
        internal val cost: Cost,
        internal val secret: ByteArray,
    ) {
        /** Which key this is, for a file's name: from the salt, which every file under it says openly. */
        val name: String get() = salt.take(NAME_BYTES).joinToString("") { "%02x".format(it) }

        /** The key as a text to keep on the phone (encrypted there). */
        fun kept(): String = listOf(text(salt), cost.memory, cost.passes, cost.lanes, text(secret)).joinToString(":")

        companion object {
            private const val PARTS = 5

            /** The key [kept] is; null when it is none. */
            fun from(kept: String): Key? {
                val parts = kept.split(':')
                if (parts.size != PARTS) return null
                return runCatching {
                    val (memory, passes, lanes) = parts.subList(1, PARTS - 1).map { it.toInt() }
                    Key(bytes(parts[0]), Cost(memory, passes, lanes), bytes(parts[PARTS - 1]))
                }.getOrNull()
            }
        }
    }

    /** The file is under a password, and none was given. */
    class PasswordNeeded : IOException()

    /** The password does not open the file: it is another one, or the file was changed. */
    class WrongPassword(message: String) : IOException(message)

    /** The fewest letters of a new password: the file may be guessed at for years. */
    const val SHORTEST = 10

    /** The largest file under a password: the largest copy as Base64, and what is said around it. */
    const val LIMIT = 7_000_000

    private const val KIND = "coinfolio-protected-backup"
    private const val VERSION = 1
    private const val KDF = "argon2id"
    private const val CIPHER = "AES-256-GCM"

    /** Above what OWASP asks for at least (19 MiB, 2 passes); about a second on a phone. */
    private val COST = Cost(memory = 32 * 1024, passes = 3, lanes = 1)

    /** What a file may ask of the phone: one that says more is not of the app's making. */
    private val MOST = Cost(memory = 128 * 1024, passes = 10, lanes = 4)
    private const val LEAST_MEMORY = 8 * 1024
    private const val SALT = 16
    private const val SECRET = 32
    private const val NONCE = 12
    private const val TAG_BITS = 128
    private const val NAME_BYTES = 4

    /** The file says what it is within this many of its first letters. */
    private const val HEAD = 200

    /** A new key from [password]: slow, so never on the main thread. */
    fun key(password: String): Key = random(SALT).let { Key(it, COST, secret(password, it, COST)) }

    /** The copy [text] under [key]. */
    fun seal(text: String, key: Key): String {
        val nonce = random(NONCE)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key.secret, "AES"), GCMParameterSpec(TAG_BITS, nonce))
        cipher.updateAAD(said(key.salt, key.cost))
        val data = cipher.doFinal(text.toByteArray(Charsets.UTF_8))
        // Written by hand, so that what the file is comes first; no value needs escaping.
        return """
            {
              "kind": "$KIND",
              "version": $VERSION,
              "kdf": "$KDF",
              "memoryKiB": ${key.cost.memory},
              "passes": ${key.cost.passes},
              "lanes": ${key.cost.lanes},
              "salt": "${text(key.salt)}",
              "cipher": "$CIPHER",
              "nonce": "${text(nonce)}",
              "data": "${text(data)}"
            }
        """.trimIndent()
    }

    /** Whether the file [text] is a copy under a password. */
    fun isSealed(text: String): Boolean = "\"$KIND\"" in text.take(HEAD)

    /** The copy in the file [text], opened with [password]; slow, as [key] is. */
    fun open(text: String, password: String): String = read(text).run { open(secret(password, salt, cost)) }

    /** The copy in the file [text], opened with the [key] it was made with. */
    fun open(text: String, key: Key): String = read(text).open(key.secret)

    private class Sealed(val salt: ByteArray, val cost: Cost, val nonce: ByteArray, val data: ByteArray) {
        fun open(secret: ByteArray): String = try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(secret, "AES"), GCMParameterSpec(TAG_BITS, nonce))
            cipher.updateAAD(said(salt, cost))
            String(cipher.doFinal(data), Charsets.UTF_8)
        } catch (ignored: GeneralSecurityException) {
            throw WrongPassword(UserTexts.get(R.string.backup_password_wrong))
        }
    }

    /** What the file [text] says of itself; what the app does not know is refused before anything is worked out. */
    private fun read(text: String): Sealed {
        val sealed = try {
            val file = JSONObject(text)
            val known = file.getString("kind") == KIND && file.getInt("version") == VERSION &&
                file.getString("kdf") == KDF && file.getString("cipher") == CIPHER
            val cost = Cost(file.getInt("memoryKiB"), file.getInt("passes"), file.getInt("lanes"))
            Sealed(
                bytes(file.getString("salt")),
                cost,
                bytes(file.getString("nonce")),
                bytes(file.getString("data")),
            ).takeIf { known && fits(cost) && it.salt.size == SALT && it.nonce.size == NONCE }
        } catch (ignored: JSONException) {
            null
        } catch (ignored: IllegalArgumentException) {
            null
        }
        return sealed ?: throw IOException(UserTexts.get(R.string.backup_version_unsupported))
    }

    private fun fits(cost: Cost): Boolean =
        cost.memory in LEAST_MEMORY..MOST.memory && cost.passes in 1..MOST.passes && cost.lanes in 1..MOST.lanes

    /** What the file says of the key, bound to the copy: a file whose words were changed does not open. */
    private fun said(salt: ByteArray, cost: Cost): ByteArray =
        listOf(KIND, VERSION, KDF, cost.memory, cost.passes, cost.lanes, text(salt), CIPHER).joinToString("|")
            .toByteArray(Charsets.UTF_8)

    /** The same letters give the same key whichever keyboard put them together (NFC). */
    private fun secret(password: String, salt: ByteArray, cost: Cost): ByteArray {
        val typed = Normalizer.normalize(password, Normalizer.Form.NFC).toByteArray(Charsets.UTF_8)
        val argon = Argon2Parameters.Builder(Argon2Parameters.ARGON2_id).withVersion(Argon2Parameters.ARGON2_VERSION_13)
            .withMemoryAsKB(cost.memory).withIterations(cost.passes).withParallelism(cost.lanes).withSalt(salt).build()
        val made = ByteArray(SECRET)
        Argon2BytesGenerator().apply { init(argon) }.generateBytes(typed, made)
        typed.fill(0)
        return made
    }
}

private fun random(size: Int) = ByteArray(size).also { SecureRandom().nextBytes(it) }

private fun text(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)

private fun bytes(text: String): ByteArray = Base64.getDecoder().decode(text)
