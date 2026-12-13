/*
 * Tryphonius: This file is part of Tryphonius, a desktop client for the Briar protocol.
 * Based on Briar Desktop, Copyright (C) 2018-2024 The Briar Project.
 * Licensed under the GNU Affero General Public License v3.0 or later.
 */

package app.tryphonius.desktop.ui

import androidx.compose.ui.graphics.ImageBitmap
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.awt.datatransfer.Transferable
import java.awt.datatransfer.UnsupportedFlavorException
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@Suppress("HardCodedStringLiteral")
class ImageDropTargetTest {

    private lateinit var dir: File

    @BeforeTest
    fun setUp() {
        dir = Files.createTempDirectory("image-drop").toFile()
    }

    @AfterTest
    fun tearDown() {
        dir.deleteRecursively()
    }

    private fun pngFile(): File {
        val bytes = Thread.currentThread().contextClassLoader
            .getResourceAsStream("images/voronoi1.png")!!.use { it.readBytes() }
        return File(dir, "diagram.png").also { it.writeBytes(bytes) }
    }

    private fun textFile(extension: String): File =
        File(dir, "notes.$extension").also { it.writeText("this is not an image") }

    @Test
    fun `attaches a dropped image`() {
        val target = ImageDropTarget()
        var received: ImageBitmap? = null
        target.install { received = it }

        assertTrue(target.accept(listOf(pngFile())))

        assertNotNull(received)
        assertTrue(received!!.width > 0)
    }

    @Test
    fun `ignores files that are not images`() {
        val target = ImageDropTarget()
        var called = false
        target.install { called = true }

        assertFalse(target.accept(listOf(textFile("txt"))))
        assertFalse(target.accept(listOf(textFile("pdf"))))
        assertFalse(called)
    }

    @Test
    fun `rejects a renamed non-image`() {
        val target = ImageDropTarget()
        var called = false
        target.install { called = true }

        // The extension says png, the content says otherwise: the decoder decides.
        assertFalse(target.accept(listOf(textFile("png"))))
        assertFalse(called)
    }

    @Test
    fun `takes the first usable image from a drop`() {
        val target = ImageDropTarget()
        var received: ImageBitmap? = null
        target.install { received = it }

        assertTrue(target.accept(listOf(textFile("txt"), pngFile())))

        assertNotNull(received)
    }

    @Test
    fun `ignores drops while no conversation is open`() {
        val target = ImageDropTarget()

        assertFalse(target.isConnected)
        assertFalse(target.accept(listOf(pngFile())))
    }

    @Test
    fun `stops accepting after the composer is gone`() {
        val target = ImageDropTarget()
        val sink: (ImageBitmap?) -> Unit = {}
        target.install(sink)
        assertTrue(target.isConnected)

        target.uninstall(sink)

        assertFalse(target.isConnected)
        assertFalse(target.accept(listOf(pngFile())))
    }

    @Test
    fun `uninstalling an old composer keeps the new one`() {
        val target = ImageDropTarget()
        var received: ImageBitmap? = null
        val old: (ImageBitmap?) -> Unit = {}
        val new: (ImageBitmap?) -> Unit = { received = it }
        target.install(old)
        target.install(new)

        target.uninstall(old)

        assertTrue(target.isConnected)
        assertTrue(target.accept(listOf(pngFile())))
        assertNotNull(received)
    }

    @Test
    fun `reads the files from an AWT transferable`() {
        val image = pngFile()
        val transferable = FileListTransferable(listOf(image))

        assertEquals(listOf(image), ImageDropTransferHandler.filesFrom(transferable))
    }

    @Test
    fun `ignores transferables that carry no files`() {
        assertNull(ImageDropTransferHandler.filesFrom(null))
        assertNull(ImageDropTransferHandler.filesFrom(StringSelection("hello")))
    }

    @Test
    fun `a dropped file list reaches the composer`() {
        val target = ImageDropTarget()
        var received: ImageBitmap? = null
        target.install { received = it }
        val handler = ImageDropTransferHandler(target)

        assertTrue(handler.handle(FileListTransferable(listOf(pngFile()))))
        assertNotNull(received)
        assertFalse(handler.handle(StringSelection("hello")))
    }

    @Test
    fun `nothing is accepted when no composer is open`() {
        val handler = ImageDropTransferHandler(ImageDropTarget())

        assertFalse(handler.handle(FileListTransferable(listOf(pngFile()))))
    }

    /** Minimal stand-in for the transferable the desktop puts on a file drag. */
    private class FileListTransferable(private val files: List<File>) : Transferable {

        override fun getTransferDataFlavors() = arrayOf(DataFlavor.javaFileListFlavor)

        override fun isDataFlavorSupported(flavor: DataFlavor) =
            flavor == DataFlavor.javaFileListFlavor

        override fun getTransferData(flavor: DataFlavor): Any {
            if (!isDataFlavorSupported(flavor)) {
                throw UnsupportedFlavorException(flavor)
            }
            return files
        }
    }
}
