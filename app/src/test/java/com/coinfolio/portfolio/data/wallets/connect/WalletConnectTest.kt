package com.coinfolio.portfolio.data.wallets.connect

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * WalletConnect: what a wallet is asked and what is read of its answers. The keys, the topic, the sealed message and
 * the link are as the protocol's own library (@walletconnect/utils 2.26.2) makes them of the same values.
 */
class WalletConnectTest {
    private val keys = ConnectionKeys(ByteArray(32) { 1 })
    private val asking = WalletConnect(keys, BEGAN)
    private val session = asking.session(THEIRS)!!

    /** Seals [text] under the topic of the question. */
    private fun answer(text: String) = asking.agreed(asking.pairing.seal(text))
    private fun told(params: String, method: String = "wc_sessionSettle") =
        asking.told(session, THEIRS, session.seal("""{"id":5,"method":"$method","params":$params}"""))

    private fun accounts(kind: String, vararg listed: String) =
        told("""{"namespaces":{"$kind":{"accounts":[${listed.joinToString { "\"$it\"" }}]}}}""")!!.answer

    @Test fun theTopicOfTheTwoIsAsTheLibraryMakesIt() {
        assertEquals("a4e09292b651c278b9772c569f5fa9bb13d906b46ab68c9df9dc2b4409f8a209", hex(keys.public))
        assertEquals(KEY, session.key())
        assertEquals(TOPIC, session.name)
        val back = WalletConnect(ConnectionKeys(ByteArray(32) { 2 }), BEGAN).session(hex(keys.public))
        assertEquals("The wallet comes to the same", KEY, back!!.key())
        assertNull("No key", asking.session("00".repeat(32)))
        assertNull(asking.session("key"))
        assertNull(asking.session("ab".repeat(31)))
    }

    @Test fun aMessageIsSealedAsTheLibraryDoes() {
        assertEquals(SEALED, session.seal("{\"id\":1}", ByteArray(12) { 3 }))
        assertEquals("{\"id\":1}", session.open(SEALED))
        val text = "Привет, 🙂"
        assertEquals(text, session.open(session.seal(text)))
        assertTrue("Each has a start of its own", session.seal(text) != session.seal(text))
    }

    @Test fun aMessageOfOthersIsNotRead() {
        assertNull("Of another topic", asking.pairing.open(SEALED))
        assertNull("Changed", session.open(SEALED.replace("GMuOU", "GMuOV")))
        assertNull("Of another kind", session.open("AQ" + SEALED.drop(2)))
        assertNull("Cut", session.open(SEALED.take(16)))
        assertNull("Cut in the seal", session.open(SEALED.take(24)))
        assertNull(session.open(""))
        assertNull(session.open("?!"))
    }

    @Test fun theLinkTellsTheTopicItsKeyAndItsEnd() {
        val pairing = asking.pairing
        val told = "expiryTimestamp=1700000300&relay-protocol=irn&symKey=${pairing.key()}"
        assertEquals("wc:${pairing.name}@2?$told", asking.uri())
        assertEquals("The same after a restart", asking.uri(), WalletConnect(keys, BEGAN).uri())
        assertTrue("Not the key of the answer", pairing.key() != hex(keys.secret()))
        assertTrue("Nor the name at the relay", pairing.key() != hex(asking.side()))
    }

    /** The security of it: no way to ask the wallet to sign or send anything is requested. */
    @Test fun theWalletIsAskedForAddressesAlone() {
        val question = JSONObject(asking.pairing.open(asking.proposal(WalletSide.CARD, "app.test://w"))!!)
        assertEquals("wc_sessionPropose", question.getString("method"))
        assertEquals(BEGAN * 1000, question.getLong("id"))
        val params = question.getJSONObject("params")
        assertEquals("{}", params.getJSONObject("requiredNamespaces").toString())
        val networks = params.getJSONObject("optionalNamespaces")
        assertEquals(setOf("eip155", "solana", "tron"), networks.keySet())
        for (kind in networks.keySet()) {
            val asked = networks.getJSONObject(kind)
            assertEquals(kind, 0, asked.getJSONArray("methods").length())
            assertEquals(kind, 0, asked.getJSONArray("events").length())
        }
        val chains = networks.getJSONObject("eip155").getJSONArray("chains").map { it.toString() }
        val ours = listOf(1, 56, 137, 42161, 10, 8453, 43114, 59144, 324).map { "eip155:$it" }
        assertEquals(ours, chains)
        assertEquals(1700000300L, params.getLong("expiryTimestamp"))
        assertEquals(asking.pairing.name, params.getString("pairingTopic"))
        assertEquals("irn", params.getJSONArray("relays").getJSONObject(0).getString("protocol"))
        val proposer = params.getJSONObject("proposer")
        assertEquals(hex(keys.public), proposer.getString("publicKey"))
        val about = proposer.getJSONObject("metadata")
        assertEquals(listOf("The app", "An app", "https://app.test/"), LOOK.map { about.getString(it) })
        assertEquals("https://app.test/icon.png", about.getJSONArray("icons").getString(0))
        assertEquals("app.test://w", about.getJSONObject("redirect").getString("native"))
    }

    @Test fun theOwnersWordIsRead() {
        val id = BEGAN * 1000
        val yes = answer("""{"id":$id,"result":{"responderPublicKey":"$THEIRS"}}""")
        assertEquals(WalletConnect.Agreed.Yes(THEIRS), yes)
        for (code in listOf(5000, 4001)) {
            val no = answer("""{"id":$id,"error":{"code":$code}}""")
            assertEquals("$code", WalletConnect.Agreed.No(WalletAnswer.Refused), no)
        }
        val failed = WalletConnect.Agreed.No(WalletAnswer.Failed("the wallet answered 5100"))
        assertEquals("No network of ours", failed, answer("""{"id":$id,"error":{"code":5100}}"""))
        val unsaid = WalletConnect.Agreed.No(WalletAnswer.Failed("the wallet answered 0"))
        assertEquals(unsaid, answer("""{"id":$id,"error":1}"""))

        assertNull("To another question", answer("""{"id":1,"result":{"responderPublicKey":"$THEIRS"}}"""))
        assertNull("Without a key", answer("""{"id":$id,"result":{}}"""))
        assertNull(answer("""{"id":$id,"result":true}"""))
        assertNull("The question itself", asking.agreed(asking.proposal(WalletSide.CARD, "")))
        assertNull("Not JSON", answer("hello"))
        assertNull("Not of this topic", asking.agreed(SEALED))
    }

    @Test fun theAddressesAreReadEachOnce() {
        val shown = accounts("eip155", "eip155:1:$EVM", "eip155:137:${EVM.lowercase()}", "eip155:10:$OTHER")
        assertEquals(WalletAnswer.Shown(listOf(EVM, OTHER)), shown)
        val solana = accounts("solana", "solana:$SOLANA_CHAIN:Abc", "solana:$SOLANA_CHAIN:abc")
        assertEquals("Letters matter there", WalletAnswer.Shown(listOf("Abc", "abc")), solana)
        val evm = """"eip155":{"accounts":["eip155:1:$EVM"]}"""
        val both = """{"namespaces":{"tron":{"accounts":["tron:0x2b6653dc:T1"]},$evm}}"""
        assertEquals(WalletAnswer.Shown(listOf(EVM, "T1")), told(both)!!.answer)
        assertEquals(5L, told(both)!!.id)
    }

    @Test fun accountsOfOtherNetworksAreLeftOut() {
        val none = WalletAnswer.Failed("the wallet answered without an address")
        assertEquals("A test network", none, accounts("eip155", "eip155:11155111:$EVM"))
        assertEquals("Under another's name", none, accounts("eip155", "solana:$SOLANA_CHAIN:$EVM"))
        assertEquals("Another's network of the same number", none, accounts("eip155", "cosmos:1:$EVM"))
        assertEquals("Not an account", none, accounts("eip155", "eip155:1", "eip155:1:a:b", ""))
        assertEquals("Not asked about", none, accounts("bip122", "bip122:000000000019d6689c085ae165831e93:bc1q"))
        assertEquals(none, told("{}")!!.answer)
        assertEquals(none, told("""{"namespaces":{"eip155":{"accounts":[1]}}}""")!!.answer)
        assertNull("Something else a wallet says", told("{}", "wc_sessionPing"))
        val elsewhere = asking.pairing.seal("""{"method":"wc_sessionSettle"}""")
        assertNull("Of another topic", asking.told(session, THEIRS, elsewhere))
    }

    /** The session names the wallet that settles it: it must be the one whose owner agreed. */
    @Test fun addressesOfAnotherWalletAreNotTaken() {
        fun by(key: String) = told(
            """{"controller":{"publicKey":"$key"},"namespaces":{"eip155":{"accounts":["eip155:1:$EVM"]}}}""",
        )
        assertEquals(WalletAnswer.Shown(listOf(EVM)), by(THEIRS)!!.answer)
        assertEquals(WalletAnswer.Shown(listOf(EVM)), by(THEIRS.uppercase())!!.answer)
        assertNull(by(hex(keys.public)))
        assertNull(by("ab".repeat(32)))
    }

    /** What the relay hands back of this app's own words is no answer of the wallet's. */
    @Test fun ourOwnWordsHandedBackAreNoAnswer() {
        assertNull(asking.told(session, THEIRS, asking.goodbye(session)))
        assertNull(asking.told(session, THEIRS, asking.thanks(session, told("{}")!!)))
        assertNull(asking.agreed(asking.proposal(WalletSide.CARD, "app.test://w")))
    }

    @Test fun theWalletIsThankedAndTheConnectionEnded() {
        val thanks = JSONObject(session.open(asking.thanks(session, told("{}")!!))!!)
        assertEquals(5L, thanks.getLong("id"))
        assertTrue(thanks.getBoolean("result"))
        val goodbye = JSONObject(session.open(asking.goodbye(session))!!)
        assertEquals("wc_sessionDelete", goodbye.getString("method"))
        assertEquals(6000, goodbye.getJSONObject("params").getInt("code"))
        assertEquals(BEGAN * 1000 + 1, goodbye.getLong("id"))
    }

    private companion object {
        const val BEGAN = 1_700_000_000_000L
        const val THEIRS = "ce8d3ad1ccb633ec7b70c17814a5c76ecd029685050d344745ba05870e587d59"
        const val KEY = "cfe64b3a58371451aa931b549552ee76ba01b9e87e196eb7fe91ad4594913244"
        const val TOPIC = "7ea0d8e3085cce12bf0ce3d9f6e832632dce2a10232d8b950c3ff9fee3fd9732"
        const val SEALED = "AAMDAwMDAwMDAwMDAyGMuOUygiKLPKPo4z7rcx0ZPEEyELJf3w=="
        const val EVM = "0x9858EfFD232B4033E47d90003D41EC34EcaEda94"
        const val OTHER = "0x6Fac4D18c912343BF86fa7049364Dd4E424Ab9C0"
        const val SOLANA_CHAIN = "5eykt4UsFv8P8NJdTREpY1vzqKqZKvdp"
        val LOOK = listOf("name", "description", "url")
    }
}
