package com.coinfolio.portfolio.data.nft

import android.graphics.Bitmap
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The items' pictures: asked for once, kept for a while, and nothing but plain pictures taken for one. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NftPicturesTest {
    @get:Rule val folder = TemporaryFolder()

    private var now = 10_000_000_000L
    private val asked = mutableListOf<String>()
    private var answer: () -> ByteArray = { picture(64, 32) }
    private val cache by lazy { File(folder.root, "pictures") }

    private fun pictures() = NftPictures(
        { url -> asked += url; answer() }, PictureFiles(cache) { now }, Dispatchers.Unconfined,
    ) { now }

    private fun picture(width: Int, height: Int, kind: Bitmap.CompressFormat = Bitmap.CompressFormat.PNG) =
        ByteArrayOutputStream().also {
            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).compress(kind, 90, it)
        }.toByteArray()

    private fun NftPictures.get(picture: String = PICTURE) = runBlocking { load(picture) }

    @Test fun aPictureIsAskedForOnceAndKept() {
        val pictures = pictures()
        assertNull(pictures.cached(PICTURE))
        assertEquals(64 to 32, pictures.get()?.run { width to height })
        assertNotNull(pictures.cached(PICTURE))
        pictures.get()
        assertNotNull("the next start finds it among the files", pictures().get())
        assertEquals(1, asked.size)
        assertTrue(asked.single().startsWith("https://wsrv.nl/?url="))

        now += PictureFiles.KEPT_MILLIS + 1
        pictures().get()
        assertEquals("asked for again after a month", 2, asked.size)
    }

    @Test fun aPictureThatCannotBeHadIsLeftAloneForAWhile() {
        val pictures = pictures()
        answer = { throw IOException("HTTP 404") }
        assertNull(pictures.get())
        assertNull(pictures.get())
        assertEquals(1, asked.size)
        now += NftPictures.REST_MILLIS
        answer = { picture(8, 8) }
        assertNotNull(pictures.get())
        assertEquals(2, asked.size)
    }

    @Test fun onlyPlainPicturesOfASaneSizeAreTaken() {
        val kinds = listOf(
            Bitmap.CompressFormat.PNG, Bitmap.CompressFormat.JPEG, Bitmap.CompressFormat.WEBP_LOSSLESS,
        )
        kinds.forEach { assertNotNull(it.name, PictureDecoder.decode(picture(10, 10, it), 512)) }
        assertEquals(500, PictureDecoder.decode(picture(1_000, 10), 512)?.width)
        listOf(
            "<svg xmlns='http://www.w3.org/2000/svg'/>".toByteArray(), "<html>".toByteArray(), ByteArray(0),
            byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte()), picture(4_097, 1),
        ).forEach { assertNull(PictureDecoder.decode(it, 512)) }
        answer = { "<html>".toByteArray() }
        assertNull(pictures().get())
        assertEquals("what is no picture is not kept", 0, cache.listFiles().orEmpty().size)
    }

    @Test fun aPictureWrittenInTheItemAsksNobody() {
        val written = "data:image/png;base64," + java.util.Base64.getEncoder().encodeToString(picture(16, 16))
        assertEquals(16, pictures().get(written)?.width)
        assertNull(pictures().get("devtools://x"))
        assertEquals(0, asked.size)
    }

    @Test fun theOldestFilesAreDroppedFirstAndAllWithTheAccount() {
        val files = PictureFiles(cache, mostBytes = 250) { now }
        listOf("a", "b", "c").forEach { files.write(it, ByteArray(100) { 1 }); now += 5_000 }
        assertNull(files.read("a"))
        assertArrayEquals(ByteArray(100) { 1 }, files.read("c"))
        assertEquals(2, cache.listFiles().orEmpty().size)

        val pictures = pictures()
        pictures.get()
        pictures.forgetAll()
        assertNull(pictures.cached(PICTURE))
        assertEquals(0, cache.listFiles().orEmpty().size)
    }

    /** The app says that pictures are kept for 30 days at most, also when their page is not opened again. */
    @Test fun oldFilesAreDeletedAndNotOnlyLeftUnread() {
        val files = PictureFiles(cache) { now }
        files.write("a", byteArrayOf(1))
        now += PictureFiles.KEPT_MILLIS / 2
        files.write("b", byteArrayOf(2))
        now += PictureFiles.KEPT_MILLIS / 2 + 1_000
        pictures().dropOld()
        assertEquals(1, cache.listFiles().orEmpty().size)
        assertArrayEquals(byteArrayOf(2), files.read("b"))

        now += PictureFiles.KEPT_MILLIS
        files.write("c", byteArrayOf(3))
        assertEquals("a new one drops them too", 1, cache.listFiles().orEmpty().size)
    }

    /** Another account signs in while a picture of the last one is on its way. */
    @Test fun aPictureThatComesAfterAllWereForgottenIsNotKept() {
        val pictures = pictures()
        answer = { pictures.forgetAll(); picture(8, 8) }
        pictures.get()
        assertNull(pictures.cached(PICTURE))
        assertEquals(0, cache.listFiles().orEmpty().size)

        answer = { pictures.forgetAll(); throw IOException("HTTP 404") }
        pictures.get()
        answer = { picture(8, 8) }
        assertNotNull("nor that it could not be had", pictures.get())
    }

    private companion object {
        const val PICTURE = "https://a.example/1.png"
    }
}
