/*
 * Briar Desktop
 * Copyright (C) 2021-2025 The Briar Project
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package app.tryphonius.desktop.utils

import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.graphics.ImageBitmap
import app.tryphonius.desktop.utils.ImageUtils.loadImageBitmap
import app.tryphonius.desktop.utils.KLoggerUtils.d
import app.tryphonius.desktop.utils.KLoggerUtils.w
import io.github.oshai.kotlinlogging.KotlinLogging
import java.io.File
import java.io.FileInputStream

object ImagePicker {

    private val LOG = KotlinLogging.logger {}

    val SUPPORTED_EXTENSIONS = setOf("png", "jpg", "jpeg")

    /**
     * Whether [file] is a regular file with an extension we can decode. This is the
     * cheap check used for the file dialog filter and for deciding whether a dropped
     * file is worth handing to the decoder.
     */
    fun isSupportedImageFile(file: File): Boolean {
        if (!file.isFile) return false
        val extension = file.extension.lowercase()
        return SUPPORTED_EXTENSIONS.contains(extension)
    }

    /**
     * Decodes [file]. The extension is only a hint: the bitmap is always really
     * decoded, so a renamed text file is rejected with `null` rather than uploaded.
     */
    fun loadImageFromFile(file: File): ImageBitmap? {
        if (!isSupportedImageFile(file)) {
            LOG.w { "Rejecting '${file.name}': not a supported image file" }
            return null
        }
        return try {
            FileInputStream(file).use { loadImageBitmap(it) }
        } catch (e: Throwable) {
            LOG.w(e) { "Error while loading image" }
            null
        }
    }

    fun pickImageUsingDialog(window: ComposeWindow, updateImage: (ImageBitmap?) -> Unit) {
        val dialog = java.awt.FileDialog(window)
        dialog.isMultipleMode = false
        dialog.setFilenameFilter { _, name ->
            val parts = name.split(".")
            if (parts.size < 2) {
                false
            } else {
                SUPPORTED_EXTENSIONS.contains(parts[parts.size - 1].lowercase())
            }
        }
        dialog.isVisible = true
        val files = dialog.files
        val file = if (files == null || files.isEmpty()) null else files[0]
        LOG.d { "Loading image from file '$file'" }
        if (file == null) {
            updateImage(null)
        } else {
            updateImage(loadImageFromFile(file))
        }
    }
}
