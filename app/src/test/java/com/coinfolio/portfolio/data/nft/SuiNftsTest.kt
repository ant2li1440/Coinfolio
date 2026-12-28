package com.coinfolio.portfolio.data.nft

import java.io.IOException
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** The collectibles of a Sui address, its own and those in its kiosks. */
class SuiNftsTest {
    private fun page(nodes: String, before: String?, first: Boolean = false) = """{"data":{"address":{"address":"$OWNER",
        ${if (first) """"caps":{"nodes":[]},"personal":{"nodes":[]},""" else ""}
        "page":{"pageInfo":{"hasPreviousPage":${before != null},"startCursor":"$before"},"nodes":[$nodes]}}}}"""

    private fun node(id: String, type: String = "0x9::art::Art", shown: String = """{"image_url":"$PICTURE"}""") =
        """{"address":"$id","contents":{"type":{"repr":"$type"},"display":{"output":$shown}}}"""

    @Test fun readsTheAddresssOwnItemsAndThoseInItsKiosks() {
        val service = AnsweringNode {
            NftSamples.text(if ("k0:" in it.getString("query")) "sui-kiosks.json" else "sui-objects.json")
        }
        val finds = SuiNfts(service).read(OWNER)

        assertEquals(
            listOf("\$Sui TICKET", "Kriya Reward Ticket", "Scallop Obligation Key", "zz", "mmmm"),
            finds.items.map { it.name },
        )
        assertEquals(false, finds.more)
        val ticket = finds.items[1]
        assertTrue(ticket.collection.id.endsWith("::KRIYA_REWARD_W::KRIYA_REWARD_TICKET"))
        val changed = Instant.parse("2024-06-03T15:35:58.251Z").toEpochMilli()
        assertEquals(NftMoment(NftEvent.CHANGED, changed), ticket.moment)
        assertEquals("a kiosk's item has no time of its own", null, finds.items[3].moment)
        assertEquals("Poem NFT", finds.items[3].text)
        assertEquals(2, service.asked.size)
        assertTrue(KIOSK in service.asked[1].getString("query"))
    }

    /** From the end back to the coins, which are told first; what does not say how it looks is no collectible. */
    @Test fun readsBackwardsUntilTheCoins() {
        val last = listOf(node("0x3"), node("0x4", shown = """{"name":"A receipt"}"""), node("0x5", shown = "null"))
        val replies = mutableListOf(
            page(last.joinToString(","), before = "c1", first = true),
            page(node("0x1", type = COIN, shown = "null") + "," + node("0x2"), before = "c2"),
        )
        val service = AnsweringNode { replies.removeAt(0) }
        val finds = SuiNfts(service).read(OWNER)
        assertEquals(listOf("0x3", "0x2"), finds.items.map { it.id })
        assertEquals(false, finds.more)
        assertEquals("c1", service.asked[1].getJSONObject("variables").getString("c"))
        assertFalse("the kiosks are asked for once", "caps:" in service.asked[1].getString("query"))
    }

    @Test fun anotherAddresssAnswerIsRefused() {
        val other = page("", null, first = true).replace(OWNER, "0x" + "1".repeat(64))
        assertThrows(IOException::class.java) { SuiNfts(AnsweringNode { other }).read(OWNER) }
    }

    /** The id of a kiosk goes into the question as it is, so it has to be one. */
    @Test fun aKiosksIdThatIsNoneIsRefused() {
        val odd = NftSamples.text("sui-objects.json").replace(KIOSK, "0x1\\\"){x}")
        assertThrows(IOException::class.java) { SuiNfts(AnsweringNode { odd }).read(OWNER) }
    }

    private companion object {
        const val OWNER = "0x7b2b3d0354c04e126a9faedd8becc8d02853b491060bd145b8964951dc99c4fc"
        const val PICTURE = "https://a.example/1.png"
        const val KIOSK = "0x993ca6e7e5dba21b613f7e5df86ab65d75552150a59dd29e181e7ce87a9074d9"
        const val COIN = "0x0000000000000000000000000000000000000000000000000000000000000002::coin::Coin<0x5::a::A>"
    }
}
