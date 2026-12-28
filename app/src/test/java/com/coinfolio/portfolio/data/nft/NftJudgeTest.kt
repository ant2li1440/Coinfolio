package com.coinfolio.portfolio.data.nft

import com.coinfolio.portfolio.data.nft.NftSuspicion.BOUND_WITH_LINK
import com.coinfolio.portfolio.data.nft.NftSuspicion.LINK_IN_NAME
import com.coinfolio.portfolio.data.nft.NftSuspicion.LOOKALIKE
import com.coinfolio.portfolio.data.nft.NftSuspicion.PROMISE
import com.coinfolio.portfolio.data.wallets.Network
import org.junit.Assert.assertEquals
import org.junit.Test

/** What looks like bait. Most of the texts were found in ordinary wallets on 2026-12-28. */
class NftJudgeTest {
    private fun why(name: String, text: String = "", collection: String = "", bound: Boolean? = null) =
        NftJudge.suspicions(Nft(Network.SUI, "1", NftCollection("c", collection), name, text, bound = bound))

    @Test fun baitIsToldByItsTexts() {
        assertEquals(
            setOf(PROMISE, BOUND_WITH_LINK),
            why("Amnis Rewards Voucher 756 #479", "Claim 3,000 APT at\nhttps://damnis.com", bound = true),
        )
        assertEquals(setOf(LINK_IN_NAME, PROMISE), why("100K NAVX Gift", collection = "GIFTNAVX.COM"))
        assertEquals(setOf(PROMISE), why("Suilend Reward Voucher $10,000"))
        assertEquals(setOf(PROMISE), why("FREE 1000 SUI", "Win your \$SUI ticket: https://get-sui.pages.dev"))
        assertEquals(setOf(PROMISE), why("Kriya Reward Ticket", "$10,000 Exclusive Rewards are ready at kriyafi.com."))
        assertEquals(setOf(PROMISE), why("7.158 SUI offer for your NFT", "Hi, I want to buy it."))
        assertEquals(setOf(PROMISE), why("\$AMI Claim", "Visit the claim portal to get your season 2 airdrop"))
        assertEquals(setOf(PROMISE), why("Подарок", "Получите 500 USDT на сайте"))
        assertEquals(setOf(LINK_IN_NAME), why("t.me/freecoins"))
        assertEquals(setOf(LINK_IN_NAME), why("Open www.example"))
    }

    /** Things to be claimed go apart by their name alone: the real ones cannot be told from their copies. */
    @Test fun whatIsToBeClaimedGoesApartByItsName() {
        assertEquals(setOf(PROMISE), why("NS Claim NFT", "This exclusive NFT is your claim to NS tokens."))
        assertEquals(setOf(PROMISE), why("Walrus Airdrop NFT"))
        assertEquals(emptySet<NftSuspicion>(), why("Exclaimer", "Claims nothing"))
    }

    @Test fun lettersOfAnotherAlphabetInALatinWordAreToldApart() {
        assertEquals(setOf(LOOKALIKE), why("Βored Αpe"))
        assertEquals(setOf(LOOKALIKE), why("Azuki", collection = "Аzuki"))
        assertEquals("a Russian word is one", emptySet<NftSuspicion>(), why("Кот №5"))
        assertEquals("not to be taken for a Latin word", emptySet<NftSuspicion>(), why("NFTшка"))
    }

    /** Fancy letters and joiners put between letters do not hide a word. */
    @Test fun aWordIsReadThroughItsDisguise() {
        assertEquals(setOf(PROMISE), why("𝗖𝗹𝗮𝗶𝗺 𝘆𝗼𝘂𝗿 𝗦𝗢𝗟"))
        assertEquals(setOf(PROMISE), why("Cla\u200Dim"))
        assertEquals(setOf(LINK_IN_NAME), why("ｆｒｅｅ．ｃｏｍ"))
    }

    @Test fun ordinaryItemsAreLeftAlone() {
        val ordinary = listOf(
            "Aptos Monkey #899" to "A group of skilled monkeys working together to build a civilized jungle.",
            "Generations #272163" to "Send your Bees on missions to earn Honey tokens. For rarity download our app.",
            "suiforever.sui" to "SuiNS - Sculpt Your Identity",
            "vitalik.eth" to "",
            "Martian Sui wallet" to "Buy SUI, transfer tokens, manage NFTs. https://martianwallet.xyz",
            "The Ark Ticket #103" to "Our personal digital Ark for the eternity of the digital soul.",
            "Sui 1000 Days #92215" to "Sui 1000 Days anniversary",
            "Poseidon #878" to "A collection with rewards allocated to the holders by Triad Markets!",
            "Mr. Fox No.12" to "",
            "" to "",
        )
        ordinary.forEach { (name, text) -> assertEquals(name, emptySet<NftSuspicion>(), why(name, text)) }
        assertEquals("bound alone is no sign", emptySet<NftSuspicion>(), why("Badge", "For being there", bound = true))
    }

    /** The texts are strangers': the longest of the worst shape is judged at once. */
    @Test(timeout = 5_000)
    fun aTextMadeToBeSlowIsJudgedAtOnce() {
        listOf("a-".repeat(500), "a.".repeat(500), "1,".repeat(500), "aA".repeat(500), " ".repeat(1_000)).forEach {
            repeat(20) { _ -> why(it.take(100), it) }
        }
    }
}
