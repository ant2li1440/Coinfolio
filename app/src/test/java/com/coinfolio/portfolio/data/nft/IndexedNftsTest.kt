package com.coinfolio.portfolio.data.nft

import com.coinfolio.portfolio.data.wallets.ScriptedNode
import java.io.IOException
import java.time.Instant
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** The collectibles of an address on Aptos, Cardano and the XRP Ledger. */
class IndexedNftsTest {
    @Test fun aptosTellsTimesPicturesAndWhatCannotBeGivenAway() {
        val node = ScriptedNode(NftSamples.text("aptos-tokens.json"))
        val finds = AptosNfts(node).read(APTOS)

        assertEquals(
            listOf("Amnis Rewards Voucher 756 #479", "\$AMI Claim", "Aptos Monkey #899"),
            finds.items.map { it.name },
        )
        assertEquals(listOf(true, false, null), finds.items.map { it.bound })
        assertEquals("Claim 3,000 APT at\nhttps://damnis.com", finds.items[0].text.substringBefore("\nPlease"))
        val monkey = finds.items[2]
        assertEquals("Aptos Monkeys", monkey.collection.name)
        val changed = Instant.parse("2022-10-26T01:01:09.090Z").toEpochMilli()
        assertEquals(NftMoment(NftEvent.CHANGED, changed), monkey.moment)
        assertTrue(monkey.picture.orEmpty().startsWith("https://nft-metadata.mainnet.aptoslabs.com/cdn/"))
        assertEquals(false, finds.more)
        assertTrue(""""o":"$APTOS"""" in node.asked.single())
        assertThrows(IOException::class.java) {
            AptosNfts(ScriptedNode(NftSamples.text("aptos-tokens.json"))).read(APTOS.replace('5', '6'))
        }
    }

    /** One with others like it is no collectible, and what a transaction says of other tokens is not this one's. */
    @Test fun cardanoTellsWhatWasWrittenOfEachToken() {
        val node = ScriptedNode(NftSamples.text("koios-single-tokens.json"), NftSamples.text("koios-collectibles.json"))
        val items = CardanoNfts(node).read(CARDANO).items

        assertEquals(listOf("Cardano Fighters #2217", "AdaIdiot696", "$---bitcoin---"), items.map { it.name })
        assertEquals(
            listOf(
                "ipfs://QmRRrfr4p9VHjv9Bqns8YuH7ZM7aTCufwKvXZSVCqaaZDp", null,
                "ipfs://zb2rhoFZe3ddUNUHdBzzL7eZJVT879p1ekLLsQ6AVQi1i2i2E",
            ),
            items.map { it.picture },
        )
        assertEquals(NftMoment(NftEvent.MADE, 1_633_437_560_000), items[0].moment)
        assertEquals("6262bf5e4444415eb579212d67c071db9449f0059251019d06be25d0", items[0].collection.id)
        assertTrue("quantity=eq.1&decimals=eq.0" in node.asked[0])
        val pairs = JSONArray(node.asked[1].substringAfter("""{"_asset_list":""").dropLast(1))
        assertEquals("43617264616e6f4669676874657232323137", pairs.getJSONArray(0).getString(1))
    }

    @Test fun aCardanoTokenOfTwoIsNoCollectible() {
        val one = """"total_supply": "1""""
        val two = NftSamples.text("koios-collectibles.json").replaceFirst(one, one.replace('1', '2'))
        val node = ScriptedNode(NftSamples.text("koios-single-tokens.json"), two)
        assertEquals(2, CardanoNfts(node).read(CARDANO).items.size)
    }

    /** Long texts, and pictures written as texts, come in pieces; the names may be told in letters or in bytes. */
    @Test fun aCardanoTextInPiecesIsPutTogether() {
        val info = """[{"policy_id":"aa","asset_name":"4142","asset_name_ascii":"AB","total_supply":"1","creation_time":1,
            "cip68_metadata":null,"minting_tx_metadata":{"721":{"aa":{"AB":{"name":"Two","description":["one","two"],
            "image":["data:image/png;base64,iVBO","Rw0K"],"collection":"Pair"}}}}}]"""
        val single = """[{"stake_address":"$CARDANO","policy_id":"aa","asset_name":"4142"}]"""
        val item = CardanoNfts(ScriptedNode(single, info)).read(CARDANO).items.single()
        assertEquals("data:image/png;base64,iVBORw0K", item.picture)
        assertEquals("one two", item.text)
        assertEquals("Pair", item.collection.name)
    }

    @Test fun theXrpLedgerTellsNumbersAlone() {
        val node = ScriptedNode(NftSamples.text("xrpl-collectibles.json"))
        val finds = XrpNfts(node).read(XRP)

        assertEquals(listOf("#107916171", "#107915042", "#76172345"), finds.items.map { it.name })
        assertEquals("rhtt8Xz7saSyb2Kty8zH5DP3NUwEdm1Xij:0", finds.items[0].collection.id)
        assertEquals(listOf(false, false, false), finds.items.map { it.bound })
        assertEquals(listOf(null, null, null), finds.items.map { it.picture })
        assertEquals(false, finds.more)
        val unknown = """{"result":{"error":"actNotFound","account":"$XRP"}}"""
        assertEquals(NftFinds(emptyList()), XrpNfts(ScriptedNode(unknown)).read(XRP))
    }

    @Test fun theXrpLedgersNextPageIsAskedForByItsMarker() {
        val last = NftSamples.text("xrpl-collectibles.json")
        val node = ScriptedNode(last.replaceFirst(""""account_nfts"""", """"marker":"M1","account_nfts""""), last)
        assertEquals(6, XrpNfts(node).read(XRP).items.size)
        assertTrue(""""marker":"M1"""" in node.asked[1])
    }

    private companion object {
        const val APTOS = "0x0549f61104a3a75745d3d4a51ab628b795ea1ad9468cfd0ed11715b9b7b20e2b"
        const val CARDANO = "stake1u99vfppvcqcdqz42keclt5khyqmhur004w0l90f0ec5qwcq406gfw"
        const val XRP = "r33SNW2rSBkXGmn84FSKSY4RG4FJ7fUVhk"
    }
}
