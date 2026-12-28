package com.coinfolio.portfolio.data.wallets.connect

import org.json.JSONArray
import org.json.JSONObject

/**
 * Trezor Suite's answers, written as its library writes them (@trezor/connect-mobile), with the public keys of the
 * wallet of BIP-39's published test words, worked out by another program.
 */
object TrezorSide {
    const val SEGWIT =
        "xpub6CatWdiZiodmUeTDp8LT5or8nmbKNcuyvz7WyksVFkKB4RHwCD3XyuvPEbvqAQY3rAPshWcMLoP2fMFMKHPJ4Z" +
            "eZXYVUhLv1VMrjPC7PW6V"
    const val TAPROOT =
        "xpub6BgBgsespWvERF3LHQu6CnqdvfEvtMcQjYrcRzx53QJjSxarj2afYWcLteoGVky7D3UKDP9QyrLprQ3VCECoY4" +
            "9yfdDEHGCtMMj92pReUsQ"
    const val NESTED =
        "xpub6C6nQwHaWbSrzs5tZ1q7m5R9cPK9eYpNMFesiXsYrgc1P8bvLLAet9JfHjYXKjToD8cBRswJXXbbFpXgwsswVP" +
            "AZzKMa1jUp2kVkGVUaJa7"
    const val LITECOIN =
        "Ltub2ZANw57Fi4JfMGenngwfZMqDrsccTf2m3qEjvLuk8faGXB973sSqGttAdKBvGSCLG9DXh2yxaUB9qpwQUe2zCC" +
            "trZPhjxGuMAWqL6F7Xrpd"
    const val ETHEREUM =
        "xpub6DCoCpSuQZB2jawqnGMEPS63ePKWkwWPH4TU45Q7LPXWuNd8TMtVxRrgjtEshuqpK3mdhaWHPFsBngh5GFZaM6" +
            "si3yZdUsT8ddYM3PwnATt"

    /** The first address of the account [ETHEREUM], as every wallet shows it for the test words. */
    const val ADDRESS = "0x9858EfFD232B4033E47d90003D41EC34EcaEda94"

    /** What is followed of the accounts asked for, in their order. */
    val FOLLOWED = listOf(
        "[00000000/84'/0'/0']$SEGWIT",
        "[00000000/86'/0'/0']$TAPROOT",
        "[00000000/49'/0'/0']$NESTED",
        "[00000000/84'/2'/0']$LITECOIN",
        ADDRESS,
    )

    private val KEYS = listOf(
        "m/84'/0'/0'" to SEGWIT,
        "m/86'/0'/0'" to TAPROOT,
        "m/49'/0'/0'" to NESTED,
        "m/84'/2'/0'" to LITECOIN,
        "m/44'/60'/0'" to ETHEREUM,
    )

    /** Suite's answer with the public [keys], each after its path. */
    fun agreed(keys: List<Pair<String, String>> = KEYS): String {
        val payload = JSONArray()
        for ((path, key) in keys) payload.put(JSONObject().put("serializedPath", path).put("xpub", key).put("depth", 3))
        return JSONObject().put("success", true).put("payload", payload).toString()
    }

    /** The keys Suite shares, with [change] made in them. */
    fun changed(change: MutableList<Pair<String, String>>.() -> Unit): String =
        agreed(KEYS.toMutableList().apply(change))
}
