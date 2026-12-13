/*
 * Tryphonius: This file is part of Tryphonius, a desktop client for the Briar protocol.
 * Based on Briar Desktop, Copyright (C) 2018-2024 The Briar Project.
 * Licensed under the GNU Affero General Public License v3.0 or later.
 */

package app.tryphonius.desktop.ui

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.ImageBitmap
import app.tryphonius.desktop.utils.ImagePicker
import app.tryphonius.desktop.utils.KLoggerUtils.d
import io.github.oshai.kotlinlogging.KotlinLogging
import java.awt.Window
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.Transferable
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicReference
import javax.swing.JFrame
import javax.swing.TransferHandler

private val LOG = KotlinLogging.logger {}

/**
 * The single drop sink of the window.
 *
 * Exactly one conversation can be on screen, so exactly one composer is interested in
 * files that are dropped anywhere in the window. The composer registers itself here and
 * unregisters when it goes away; the drop handler installed on the window (see
 * [installImageDrop]) asks this object what to do with the files.
 *
 * Keeping the routing out of the AWT handler makes it testable without a display.
 */
class ImageDropTarget {

    private val sink = AtomicReference<((ImageBitmap?) -> Unit)?>(null)

    /** Whether a composer is currently around to accept a drop. */
    val isConnected: Boolean
        get() = sink.get() != null

    fun install(target: (ImageBitmap?) -> Unit) {
        sink.set(target)
    }

    fun uninstall(target: (ImageBitmap?) -> Unit) {
        sink.compareAndSet(target, null)
    }

    /**
     * Offers [files] to the registered composer: the first supported image wins, the
     * rest are ignored. Returns false when nothing could be attached, so the AWT
     * handler can tell the drag source that the drop was refused.
     */
    fun accept(files: List<File>): Boolean {
        val target = sink.get() ?: run {
            LOG.d { "Drop ignored, no conversation is open" }
            return false
        }
        val file = files.firstOrNull { ImagePicker.isSupportedImageFile(it) } ?: run {
            LOG.d { "Drop ignored, none of ${files.size} file(s) is an image we can show" }
            return false
        }
        val image = ImagePicker.loadImageFromFile(file) ?: return false
        LOG.d { "Attaching dropped image '${file.name}'" }
        target(image)
        return true
    }
}

val LocalImageDropTarget = staticCompositionLocalOf<ImageDropTarget?> { null }

/**
 * AWT side of the drop: accepts a list of files from the desktop, everything else
 * (text, URLs, colour swatches from other applications) is left alone so the normal
 * text handling keeps working.
 */
class ImageDropTransferHandler(
    private val target: ImageDropTarget,
) : TransferHandler() {

    override fun canImport(support: TransferSupport): Boolean =
        support.isDrop &&
            target.isConnected &&
            support.isDataFlavorSupported(DataFlavor.javaFileListFlavor)

    override fun importData(support: TransferSupport): Boolean {
        if (!canImport(support)) return false
        return handle(support.transferable)
    }

    /** The part that does not depend on the AWT drag machinery, so it can be tested. */
    fun handle(transferable: Transferable?): Boolean {
        val files = filesFrom(transferable) ?: return false
        return target.accept(files)
    }

    companion object {

        fun filesFrom(transferable: Transferable?): List<File>? {
            if (transferable == null) return null
            return try {
                @Suppress("UNCHECKED_CAST")
                (transferable.getTransferData(DataFlavor.javaFileListFlavor) as? List<File>)
            } catch (e: IOException) {
                LOG.d(e) { "Could not read the dropped files" }
                null
            } catch (e: Throwable) {
                LOG.d(e) { "Unexpected drop flavour" }
                null
            }
        }
    }
}

/**
 * Installs the drop handler on [window] and returns a function that restores the
 * previous one. Windows that are not a [JFrame] (previews) are left untouched.
 */
fun installImageDrop(window: Window, target: ImageDropTarget): () -> Unit {
    val frame = window as? JFrame ?: return {}
    val previous = frame.transferHandler
    frame.transferHandler = ImageDropTransferHandler(target)
    return {
        if (frame.transferHandler is ImageDropTransferHandler) {
            frame.transferHandler = previous
        }
    }
}
