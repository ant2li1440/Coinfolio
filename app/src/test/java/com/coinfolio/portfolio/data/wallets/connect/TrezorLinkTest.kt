package com.coinfolio.portfolio.data.wallets.connect

import com.coinfolio.portfolio.data.wallets.AddressCheck
import com.coinfolio.portfolio.data.wallets.AddressKind
import com.coinfolio.portfolio.data.wallets.WalletAddresses
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Trezor Suite's links: which public keys it is asked for, and what is followed of its answers. */
class TrezorLinkTest {
    private val link = TrezorLink(ConnectionKeys(ByteArray(32) { (5 + it * 3).toByte() }))
    private val asked = WalletSide.parameters(link.request("The app", "coinfolio.test://wallet/trezor"))
    private val id = WalletSide.parameters(asked.getValue("callback")).getValue("id")

    private fun answer(response: String?, id: String? = this.id) =
        link.answer(mapOf("id" to id, "response" to response)::get)

    /** The link opened by Suite as its library writes it: /10/, as the ninth version's links end with 2026. */
    @Test fun suiteIsAskedForPublicKeysAlone() {
        val request = link.request("The app", "coinfolio.test://wallet/trezor")
        val start = "https://connect.trezor.io/10/deeplink/1/?method=getPublicKey&params=%7B"
        assertTrue(request, request.startsWith(start))
        assertEquals(setOf("method", "params", "callback", "appName"), asked.keys)
        assertEquals("The app", asked["appName"])
        assertTrue("A space as every reader reads it", request.endsWith("&appName=The%20app"))
        assertEquals("coinfolio.test://wallet/trezor?id=$id", asked["callback"])
        assertEquals(64, id.length)

        val accounts = JSONObject(asked.getValue("params")).getJSONArray("bundle")
        val said = (0 until accounts.length()).map { accounts.getJSONObject(it) }
        assertEquals(
            listOf("btc m/84'/0'/0'", "btc m/86'/0'/0'", "btc m/49'/0'/0'", "ltc m/84'/2'/0'", "eth m/44'/60'/0'"),
            said.map { "${it.getString("coin")} ${it.getString("path")}" },
        )
        assertTrue("Nothing else is said of them", said.all { it.length() == 2 })
    }

    @Test fun theAccountsAreFollowedByTheirKeysAndEthereumByItsAddress() {
        val shown = answer(TrezorSide.agreed()) as WalletAnswer.Shown
        assertEquals(TrezorSide.FOLLOWED, shown.addresses)
        val names = listOf("Bitcoin", "Bitcoin Taproot", "Bitcoin Legacy SegWit", "Litecoin", "Ethereum")
        assertEquals(names, shown.addresses.map { shown.names[it] })

        val checked = shown.addresses.map { WalletAddresses.check(it) as AddressCheck.Valid }
        val bitcoin = AddressKind.BITCOIN
        assertEquals(listOf(bitcoin, bitcoin, bitcoin, AddressKind.LITECOIN, AddressKind.EVM), checked.map { it.kind })
        val written = listOf("zpub6rFR7y4", "tr(xpub6BgB", "ypub6Ww3ibx", "wpkh(Ltub2Z", "0x9858EfFD2")
        assertEquals("Each as its path tells", written, checked.map { it.text.take(11) })
    }

    @Test fun aRefusalIsToldFromAFailure() {
        val refused = listOf(
            """{"success":false,"error":{"code":"Method_Cancel","message":"Canceled"}}""",
            """{"success":false,"payload":{"error":"Permissions not granted","code":"Method_PermissionsNotGranted"}}""",
            """{"success":false,"error":{"code":"Failure_ActionCancelled","message":"Action cancelled by user"}}""",
        )
        for (one in refused) assertEquals(one, WalletAnswer.Refused, answer(one))
        val failed = """{"success":false,"error":{"code":"Device_NotFound","message":"Device not found"}}"""
        assertEquals(WalletAnswer.Failed("Trezor Suite answered «Device_NotFound»"), answer(failed))
        assertEquals(WalletAnswer.Failed("Trezor Suite answered «»"), answer("""{"success":false,"error":"no"}"""))
    }

    /** Another app can open the link back too: what it says is not taken for the answer. */
    @Test fun aLinkNobodyAskedForIsNoAnswer() {
        assertNull(answer(TrezorSide.agreed(), id = "0".repeat(64)))
        assertNull(answer(TrezorSide.agreed(), id = null))
        val another = TrezorLink(ConnectionKeys(ByteArray(32) { it.toByte() }))
        assertNull(another.answer(mapOf("id" to id, "response" to TrezorSide.agreed())::get))
    }

    @Test fun anAnswerThatCannotBeReadIsAFailure() {
        val eth = TrezorSide.ETHEREUM.dropLast(1)
        val answers = mapOf(
            "missing" to null,
            "not JSON" to "none",
            "without the keys" to """{"success":true}""",
            "with fewer accounts" to TrezorSide.changed { removeAt(4) },
            "with another account" to TrezorSide.changed { this[0] = "m/84'/0'/1'" to TrezorSide.SEGWIT },
            "in another order" to TrezorSide.changed { reverse() },
            "with no key of Ethereum" to TrezorSide.changed { this[4] = "m/44'/60'/0'" to eth },
            "too long" to TrezorSide.agreed().dropLast(1) + " ".repeat(40_000) + "}",
        )
        for ((which, answer) in answers) assertTrue("$which: ${answer(answer)}", answer(answer) is WalletAnswer.Failed)
    }
}
