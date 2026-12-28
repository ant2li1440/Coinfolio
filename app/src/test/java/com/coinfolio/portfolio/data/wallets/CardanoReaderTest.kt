package com.coinfolio.portfolio.data.wallets

import com.coinfolio.portfolio.data.EarnKind
import java.io.IOException
import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/** What a Cardano account or address holds, read from Koios. The recorded answers are its own, of 2026-12-28. */
class CardanoReaderTest {
    private fun read(address: String, vararg replies: String) =
        CardanoReader(ScriptedNode(*replies), WalletSamples.catalogue).read(address)

    private fun ada(amount: String) = Holding(Network.CARDANO.coin, BigDecimal(amount))

    private fun total(balance: String) = """[{"stake_address":"$ACCOUNT","total_balance":$balance}]"""

    private fun token(policy: String, name: String?, quantity: String): String {
        val written = name?.let { "\"$it\"" }
        return """{"stake_address":"$ACCOUNT","policy_id":"$policy","asset_name":$written,"quantity":$quantity}"""
    }

    /** 35.141949 ADA over all the account's addresses, and four collectibles. */
    @Test fun readsAnAccountWithItsTokens() {
        val recorded = listOf("koios-account.json", "koios-account-assets.json").map { WalletSamples.text(it) }
        val node = ScriptedNode(*recorded.toTypedArray())
        val reading = CardanoReader(node, WalletSamples.catalogue).read(ACCOUNT)

        assertEquals(NetworkReading.Read(Network.CARDANO, listOf(ada("35.141949")), unlisted = 4), reading)
        val asked = """{"_stake_addresses":["$ACCOUNT"]}"""
        assertEquals(
            listOf(
                "POST $KOIOS/account_info?select=stake_address,total_balance,delegated_pool,rewards_available $asked",
                "POST $KOIOS/account_assets?select=stake_address,policy_id,asset_name,quantity" +
                    "&order=policy_id,asset_name&limit=1000&offset=0 $asked",
            ),
            node.asked,
        )
    }

    /** An account that chose a pool is staked in it whole, the rewards it has not taken included. */
    @Test fun anAccountInAPoolIsStakedThere() {
        val pool = "pool1mxqjlrfskhd5kql9kak06fpdh8xjwc76gec76p3taqy2qmfzs5z"
        val staker = "stake1uyj3wgss732jnv02lrf6xtwhlx3t0amxacyw6p8nh5tq2ts0xrhny"
        val reading = read(staker, WalletSamples.text("koios-account-pool.json"), "[]")
        val all = BigDecimal("0.998052")
        val staked = StakeReading(listOf(StakedPart(all, EarnKind.FLEXIBLE, pool, reward = all)), over = false)
        assertEquals(NetworkReading.Read(Network.CARDANO, listOf(ada("0.998052")), stakes = staked), reading)
        assertEquals(listOf(ada("0.998052")), reading.held)

        val without = WalletSamples.text("koios-account-pool.json").replace(""""rewards_available":"998052"""",
            """"rewards_available":"0"""")
        assertEquals(null, read(staker, without, "[]").stakes?.parts?.single()?.reward)
    }

    @Test fun readsASingleAddressThatHasNoAccount() {
        val node = ScriptedNode(WalletSamples.text("koios-address.json"), "[]")
        val reading = CardanoReader(node, WalletSamples.catalogue).read(ALONE)

        assertEquals(NetworkReading.Read(Network.CARDANO, listOf(ada("119.863039"))), reading)
        val asked = """{"_addresses":["$ALONE"]}"""
        assertEquals(
            listOf(
                "POST $KOIOS/address_info?select=address,balance $asked",
                "POST $KOIOS/address_assets?select=address,policy_id,asset_name,quantity" +
                    "&order=policy_id,asset_name&limit=1000&offset=0 $asked",
            ),
            node.asked,
        )
    }

    /** A token is its policy and its name together; a name may be empty, and a policy alone is another token. */
    @Test fun knowsATokenByItsPolicyAndName() {
        val held = listOf(token(SNEK, "534e454b", "\"250\""), token(SNEK, null, "\"9\""), token(SNEK, "00", "\"0\""))
        val reading = read(ACCOUNT, total("\"1\""), held.joinToString(",", "[", "]"))

        val snek = Holding(Coin("SNEK", "snek", 0), BigDecimal("250"), SNEK + "534e454b")
        assertEquals(NetworkReading.Read(Network.CARDANO, listOf(ada("0.000001"), snek), unlisted = 1), reading)
    }

    @Test fun anAccountNeverUsedHoldsNothing() =
        assertEquals(NetworkReading.Read(Network.CARDANO, listOf(ada("0.000000"))), read(ACCOUNT, "[]", "[]"))

    @Test fun anAnswerThatMakesNoSenseIsAnError() {
        val fine = total("\"1\"")
        listOf(
            listOf(total("1"), "[]"),
            listOf(total("\"-1\""), "[]"),
            listOf(fine.replace(ACCOUNT, "stake1another"), "[]"),
            listOf("""{"message":"busy"}""", "[]"),
            listOf(fine, """{"message":"busy"}"""),
            listOf(fine, "[${token(SNEK, "534e454b", "5")}]"),
            listOf(fine, "[${token(SNEK, "534e454b", "\"5\"")}]".replace(ACCOUNT, "stake1another")),
        ).forEach { replies ->
            assertThrows("$replies", IOException::class.java) { read(ACCOUNT, *replies.toTypedArray()) }
        }
    }

    private companion object {
        const val KOIOS = "https://api.koios.rest/api/v1"
        const val ACCOUNT = "stake1u88m78vj7slcj06ehaux88exyaw3ysvqdeh66dwjc7e69xcy4y6ev"
        const val ALONE = "addr1vxzmfg2fqqfu3p24k0lj9ztfs9naqt9esqw9v54wvw5m5vgq420k9"
        const val SNEK = "279c909f348e533da5808898f87f9a14bb2c3dfbbacccd631d927a3f"
    }
}
