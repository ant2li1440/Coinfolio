package com.coinfolio.portfolio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import com.coinfolio.portfolio.data.nft.Nft
import com.coinfolio.portfolio.data.nft.NftCollection
import com.coinfolio.portfolio.data.nft.NftEvent
import com.coinfolio.portfolio.data.nft.NftFinds
import com.coinfolio.portfolio.data.nft.NftMoment
import com.coinfolio.portfolio.data.nft.NftSource
import com.coinfolio.portfolio.data.wallets.AddressKind
import com.coinfolio.portfolio.data.wallets.FollowedAddress
import com.coinfolio.portfolio.data.wallets.Network
import com.coinfolio.portfolio.data.wallets.Wallet
import com.coinfolio.portfolio.data.wallets.WalletChoice
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

/** Wallets with collectibles, for the tests of «NFT». */
internal class NftFixture(private val context: Context) {
    /** What the network of an address tells; an address of a network not here does not answer. */
    var told = mapOf(AddressKind.SOLANA to NftFinds(APES + BAIT, more = true))

    /** The addresses asked for, and the pictures, as the app asked for them. */
    val asked = mutableListOf<String>()
    val pictures = mutableListOf<String>()

    /** Takes the place of the networks and of the hosts of pictures, on [io]. */
    fun install(io: CoroutineDispatcher = Dispatchers.Unconfined) {
        val source = object : NftSource {
            override fun reads(address: FollowedAddress) = address.kind in READ

            override fun read(address: FollowedAddress): NftFinds {
                asked += address.address
                return told[address.kind] ?: throw IOException("HTTP 503")
            }
        }
        AppContainer.of(context).replaceNfts(source, { url ->
            pictures += url
            if ("missing" in url) throw IOException("HTTP 404")
            painted(url)
        }, io)
    }

    /** Follows a Solana address in a Phantom and, with [others], a Sui and an Ethereum one in a Trust Wallet. */
    fun follow(others: Boolean = false) {
        val repository = AppContainer.of(context).walletRepository
        repository.follow(SOLANA, "", WalletChoice.New(Wallet.PHANTOM))
        if (!others) return
        repository.follow(SUI, "", WalletChoice.New(Wallet.TRUST), AddressKind.SUI)
        followEthereum()
    }

    fun followEthereum() {
        AppContainer.of(context).walletRepository.follow(ETHEREUM, "", WalletChoice.New(Wallet.METAMASK))
    }

    fun forget() {
        val container = AppContainer.of(context)
        container.walletRepository.forgetAll()
        container.nfts.forgetAll()
        container.nftPictures.forgetAll()
        container.settings.setNftPictures(false)
    }

    /** A picture told from the others by its colours, those of [url]. */
    private fun painted(url: String): ByteArray {
        val bitmap = Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.ARGB_8888)
        val hue = (url.hashCode() and HUES).toFloat()
        Canvas(bitmap).drawColor(Color.HSVToColor(floatArrayOf(hue, 0.45f, 0.7f)))
        for (x in SIDE / 4 until SIDE * 3 / 4) for (y in SIDE / 4 until SIDE * 3 / 4) {
            bitmap.setPixel(x, y, Color.HSVToColor(floatArrayOf(hue, 0.8f, 0.4f)))
        }
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }

    companion object {
        const val SOLANA = "S3yeAvXGu59SKQZDxCVv4mSpLLTDpXYBHFb1x2y97ux"
        private const val SUI = "0x61f4762be57e42c2b7c003a964930e5af46eb144d769012369e91f898c6a824c"
        private const val ETHEREUM = "0xd8dA6BF26964aF9D7eEd9e03E53415D37aA96045"
        private const val SIDE = 64
        private const val HUES = 0xFF
        private val READ =
            setOf(AddressKind.SOLANA, AddressKind.SUI, AddressKind.APTOS, AddressKind.CARDANO, AddressKind.XRP)
        private val CLUB = NftCollection("BUjZjAS2vbbb65g7Z1Ca9ZRVYoJscURG5L3AkVvHP9ac", "Lazy Panther Club")

        /** Three of a collection, one of them without a picture, and one that belongs to nothing and has no name. */
        val APES = listOf(
            Nft(
                Network.SOLANA, "3Kq1p7Z4n8Gm2LxY6cQvW9sTfRb5HjEuA1dNkMoPzXyV", CLUB, "Panther #10",
                "One of 3,333 panthers that would rather sleep.", "https://a.example/10.png",
                NftMoment(NftEvent.CHANGED, StakingFixture.day("2025-03-14")),
            ),
            Nft(Network.SOLANA, "9aPanther", CLUB, "Panther #9", picture = "https://a.example/9.png"),
            Nft(
                Network.SOLANA, "101Panther", CLUB, "Panther #101 of the Very Long Name Its Maker Could Not Do Without",
                picture = "devtools://nowhere",
            ),
            Nft(Network.SOLANA, "lonely", NftCollection(), "", picture = "https://a.example/missing.png"),
        )

        /** Bait, as strangers send it. */
        val BAIT = listOf(
            Nft(
                Network.SOLANA, "bait", NftCollection("baiters", "Drop"), "5000 USDC Airdrop",
                "Claim your reward at https://usdc-claim.example", "https://usdc-claim.example/a.png", bound = true,
            ),
        )
    }
}
