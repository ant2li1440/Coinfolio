package com.coinfolio.portfolio.data.nft

import com.coinfolio.portfolio.data.wallets.Network
import java.io.IOException
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** The collectibles of a Solana address, read from Solana's public node. */
class SolanaNftsTest {
    private fun items(range: IntRange) = range.joinToString(",", """{"result":{"items":[""", "]}}") {
        """{"id":"I$it","content":{"metadata":{"name":"No $it"},"links":{}},"grouping":[],"burnt":false}"""
    }

    private fun JSONObject.page() = getJSONObject("params").run { getInt("page") to getInt("limit") }

    @Test fun readsItemsAsTheirMakersDescribeThem() {
        val node = AnsweringNode { NftSamples.text("solana-assets.json") }
        val finds = SolanaNfts(node).read(OWNER)

        assertEquals(false, finds.more)
        assertEquals(listOf("Generations #272163", "Fellas #2232", "<Player> #1"), finds.items.map { it.name })
        assertEquals(listOf("", "Fellas", "Play Solana"), finds.items.map { it.collection.name })
        val first = finds.items.first()
        assertEquals("J34NUrkuDTxa1C6E9MrT9VH26xdpr8jqVUhDJPxRnrwN", first.id)
        assertEquals("3KZvEg2VpCXL2PK3tWcfyjxczDumXMwP6Qxj9rRZqBfX", first.collection.id)
        assertEquals("https://content.honey.land/images/bees/Honeyland Generations/272163.png", first.picture)
        assertTrue(first.text.startsWith("Send your Bees on missions"))
        assertEquals(Network.SOLANA, first.network)
        val asked = node.asked.single()
        assertEquals("getAssetsByOwner", asked.getString("method"))
        assertEquals(OWNER, asked.getJSONObject("params").getString("ownerAddress"))
        assertEquals(1 to 10, asked.page())
    }

    /** What an item only claims to belong to is not told; a burnt one is not there any more. */
    @Test fun anUnconfirmedCollectionIsNoneAndABurntItemIsLeftOut() {
        val node = AnsweringNode {
            """{"result":{"items":[
            {"id":"A","grouping":[{"group_key":"collection","group_value":"C","verified":false,
            "collection_metadata":{"name":"DeGods"}}],"content":{"metadata":{"name":7}}},
            {"id":"B","burnt":true}]}}"""
        }
        val item = SolanaNfts(node).read(OWNER).items.single()
        assertEquals(NftCollection(), item.collection)
        assertEquals("", item.name)
        assertEquals("SOLANA:A", item.group)
    }

    @Test fun readsPageAfterPageUpToTheMost() {
        val node = AnsweringNode { val (page, _) = it.page(); items((page - 1) * 10 until page * 10) }
        val finds = SolanaNfts(node).read(OWNER)
        assertEquals(NftReader.MOST, finds.items.map { it.id }.distinct().size)
        assertEquals(true, finds.more)
        assertEquals(20, node.asked.size)
    }

    /** The second ten are too large together: they are asked for one by one, and the one that is too large is left. */
    @Test fun itemsTooLargeTogetherAreReadOneByOne() {
        val node = AnsweringNode {
            when (it.page()) {
                1 to 10 -> items(1..10)
                2 to 10, 13 to 1 -> AnsweringNode.tooLarge()
                3 to 10 -> items(21..22)
                else -> it.page().let { (number, size) -> check(size == 1); items(number..number) }
            }
        }
        val finds = SolanaNfts(node).read(OWNER)
        assertEquals((1..22).filter { it != 13 }.map { "I$it" }, finds.items.map { it.id })
        assertEquals("one is left out", true, finds.more)
    }

    /** Whoever sent many such items does not make the phone read them all. */
    @Test fun afterAFewAnswersTooLargeNoMoreAreAskedFor() {
        val node = AnsweringNode { AnsweringNode.tooLarge() }
        val finds = SolanaNfts(node).read(OWNER)
        assertEquals(emptyList<Nft>(), finds.items)
        assertEquals(true, finds.more)
        assertEquals(5, node.asked.size)
    }

    @Test fun whatWasFoundBeforeAFailureIsKept() {
        val node = AnsweringNode { if (it.page().first == 1) items(1..10) else AnsweringNode.silent() }
        assertEquals(10 to true, SolanaNfts(node).read(OWNER).run { items.size to more })
        assertThrows(IOException::class.java) { SolanaNfts(AnsweringNode { AnsweringNode.silent() }).read(OWNER) }
        assertThrows(IOException::class.java) { SolanaNfts(AnsweringNode { """{"error":{}}""" }).read(OWNER) }
    }

    private companion object {
        const val OWNER = "86xCnPeV69n6t3DnyGvkKobf9FdN2H9oiVDdaMpo2MMY"
    }
}
