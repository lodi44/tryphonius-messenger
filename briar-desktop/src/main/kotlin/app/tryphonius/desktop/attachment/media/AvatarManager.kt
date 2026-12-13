/*
 * Briar Desktop
 * Copyright (C) 2021-2022 The Briar Project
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

package app.tryphonius.desktop.attachment.media

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import app.tryphonius.desktop.threading.BriarExecutors
import app.tryphonius.desktop.threading.UiExecutor
import app.tryphonius.desktop.ui.LocalAvatarManager
import app.tryphonius.desktop.utils.ImageUtils.loadImageBitmap
import app.tryphonius.desktop.utils.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.swing.Swing
import kotlinx.coroutines.withContext
import org.briarproject.bramble.api.sync.MessageId
import org.briarproject.briar.api.attachment.AttachmentHeader
import org.briarproject.briar.api.attachment.AttachmentReader
import org.briarproject.briar.api.identity.AuthorInfo
import javax.inject.Inject

class AvatarManager @Inject constructor(
    private val attachmentReader: AttachmentReader,
    private val executors: BriarExecutors,
) {

    companion object {
        /**
         * Enough avatars to avoid re-decoding while scrolling a long contact list, few
         * enough that the cache stays irrelevant for memory use.
         */
        const val MAX_CACHED_AVATARS = 256
    }

    /**
     * Decoded avatars, bounded so that scrolling past a thousand contacts cannot grow
     * this without limit; an evicted avatar is simply decoded again on its next use.
     */
    @UiExecutor // access only on Dispatchers.Swing
    private val cache = LruCache<MessageId, ImageBitmap>(MAX_CACHED_AVATARS)

    @UiExecutor
    fun getAvatarFromCache(attachmentHeader: AttachmentHeader): ImageBitmap? {
        return cache[attachmentHeader.messageId]
    }

    suspend fun loadAvatar(
        attachmentHeader: AttachmentHeader,
    ): ImageBitmap = withContext(Dispatchers.Swing) {
        val imageBitmap = cache[attachmentHeader.messageId]
        if (imageBitmap != null) return@withContext imageBitmap
        executors.runOnDbThreadWithTransaction(true) { txn ->
            attachmentReader.getAttachment(txn, attachmentHeader).stream.use { inputStream ->
                loadImageBitmap(inputStream)
            }.also {
                txn.attach {
                    cache[attachmentHeader.messageId] = it
                }
            }
        }
    }
}

/**
 * Produces a state with an [ImageBitmap] representing the avatar of the given [authorInfo].
 * While loading, the value of the state is null.
 * When no state, but null is returned, the given [authorInfo] has no avatar.
 */
@Composable
fun AvatarProducer(authorInfo: AuthorInfo): State<ImageBitmap?>? {
    val avatarHeader = authorInfo.avatarHeader
    return if (avatarHeader == null) {
        null
    } else {
        val avatarManager = checkNotNull(LocalAvatarManager.current)
        // if avatar is cached, return it directly to avoid recomposition with produceState
        avatarManager.getAvatarFromCache(avatarHeader)?.let {
            return mutableStateOf(it)
        }
        // avatar is not cached, so load it
        produceState<ImageBitmap?>(null, avatarHeader.messageId) {
            value = avatarManager.loadAvatar(avatarHeader)
        }
    }
}
