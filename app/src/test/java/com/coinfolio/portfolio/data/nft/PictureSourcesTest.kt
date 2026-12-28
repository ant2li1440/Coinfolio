package com.coinfolio.portfolio.data.nft

import java.io.IOException
import java.net.URLDecoder
import java.util.Base64
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Where pictures are taken from: never from where their maker says. */
class PictureSourcesTest {
    /** What the proxy is asked for instead of [picture]; null when nothing is. */
    private fun proxied(picture: String): String? {
        val url = (PictureSources.of(picture) as PictureSource.Web?)?.url ?: return null
        assertTrue(url, url.startsWith("https://wsrv.nl/?url=") && url.endsWith(SHAPE))
        return URLDecoder.decode(url.removePrefix("https://wsrv.nl/?url=").removeSuffix(SHAPE), "UTF-8")
    }

    @Test fun theProxyIsAskedForPicturesOnTheOpenWeb() {
        val address = "https://i.example.com/a.png?x=1&w=9#top"
        assertEquals(address, proxied(address))
        assertEquals("http://nft.example.io/1", proxied("http://nft.example.io/1"))
        assertEquals("https://a.example/two%20words.png", proxied("https://a.example/two words.png"))
    }

    @Test fun filesOfIpfsAreAskedOfOneGatewayHoweverTheyAreWritten() {
        val written = listOf(
            "ipfs://$V0", "ipfs://ipfs/$V0", "ipfs/$V0", V0, "https://ipfs.io/ipfs/$V0",
            "https://gateway.pinata.cloud/ipfs/$V0?pinataGatewayToken=abc", "http://$V0.ipfs.dweb.link",
        )
        written.forEach { assertEquals(it, "https://ipfs.blockfrost.dev/ipfs/$V0", proxied(it)) }
        assertEquals("https://ipfs.blockfrost.dev/ipfs/$V1/38.png", proxied("https://$V1.ipfs.nftstorage.link/38.png"))
    }

    @Test fun arweavesFilesHaveOneHost() {
        val id = "jXXT6HAbVFU56i9a5xPwkwSUd-znbFhwTz4Tkt2jAAA"
        assertEquals("https://arweave.net/$id", proxied("ar://$id"))
    }

    @Test fun aptosLabsCopiesAreTakenAsTheyAre() {
        val copy = "https://nft-metadata.mainnet.aptoslabs.com/cdn/b3f7.jpeg"
        assertEquals(PictureSource.Web(copy), PictureSources.of(copy))
        val alike = "https://nft-metadata.mainnet.aptoslabs.com.evil.example/cdn/b3f7.jpeg"
        assertEquals(alike, proxied(alike))
    }

    /** Odd addresses that were seen, and those that would make the proxy look where it should not. */
    @Test fun whatIsNoAddressOnTheOpenWebIsNotAskedFor() {
        listOf(
            "", "nothing", "devtools://devtools/bundled/x", "javascript:alert(1)", "file:///etc/hosts",
            "https://localhost/a.png", "https://192.168.1.1/a.png", "https://[::1]/a.png", "https://router.local/a.png",
            "https://name:word@a.example/a.png", "https://a.example:8080/a.png", "walrus://KVbPius3gLIR0emwgqElKs",
            "data:image/svg+xml;base64,PHN2Zz4=", "data:text/html,<script>", "https://xn--/",
        ).forEach {
            assertNull(it, PictureSources.of(it))
            assertFalse(it, PictureSources.known(it))
        }
    }

    @Test fun aPictureWrittenInTheItemIsReadFromIt() {
        val source = PictureSources.of("data:image/png;base64,iVBO\nRw0K") as PictureSource.Written
        assertArrayEquals(byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte()), source.bytes.copyOf(3))
    }

    /** Nobody made it anew on its way here, and older phones have a WebP reader a crafted picture can break. */
    @Test fun aWebPictureWrittenInTheItemIsNotRead() {
        val webp = Base64.getEncoder().encodeToString("RIFF1234WEBPVP8L".toByteArray())
        assertFalse(PictureSources.known("data:image/webp;base64,$webp"))
        listOf("webp", "png", "jpeg").forEach { assertNull(it, PictureSources.of("data:image/$it;base64,$webp")) }
        val gif = Base64.getEncoder().encodeToString("GIF89a".toByteArray())
        assertNull(PictureSources.of("data:image/png;base64,$gif"))
    }

    @Test fun nobodyButTheHostsOfPicturesIsAsked() {
        listOf("https://a.example/1.png", "http://wsrv.nl/?url=a", "https://wsrv.nl.evil.example/").forEach {
            assertThrows(it, IOException::class.java) { HttpPictureWeb.get(it) }
        }
    }

    private companion object {
        const val V0 = "QmRRrfr4p9VHjv9Bqns8YuH7ZM7aTCufwKvXZSVCqaaZDp"
        const val V1 = "bafybeieedt3dpqevemd3s5k5fyqan2koa4albyadg24aby56bcbrovvyga"
        const val SHAPE = "&w=512&h=512&fit=inside&output=webp&n=1"
    }
}
