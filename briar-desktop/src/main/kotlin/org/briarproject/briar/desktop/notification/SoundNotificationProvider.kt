/*
 * Briar Desktop
 * Copyright (C) 2021-2023 The Briar Project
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
package org.briarproject.briar.desktop.notification

import io.github.oshai.kotlinlogging.KotlinLogging
import org.briarproject.briar.desktop.utils.AudioUtils.loadAudioFromResource
import org.briarproject.briar.desktop.utils.AudioUtils.play
import org.briarproject.briar.desktop.utils.KLoggerUtils.e
import javax.sound.sampled.Clip

object SoundNotificationProvider : NotificationProvider {

    private val LOG = KotlinLogging.logger {}

    private lateinit var sound: Clip

    override var available: Boolean = false
        private set

    override val errorMessage: String
        get() = ""

    override fun init() {
        try {
            sound = loadAudioFromResource("/audio/notification.wav") ?: throw Exception() // NON-NLS
            available = true
        } catch (ex: Throwable) {
            // Audio backends are frequently unavailable on servers, in containers and on
            // systems without a sound card. A missing notification sound must never be
            // fatal, so this catches Throwable (e.g. UnsatisfiedLinkError) as well.
            available = false
            LOG.e(ex) { "Error while loading notification sound" }
        }
    }

    override fun uninit() {
        if (available) {
            try {
                sound.close()
            } catch (ex: Throwable) {
                LOG.e(ex) { "Error while closing notification sound" }
            } finally {
                available = false
            }
        }
    }

    private fun playSound() {
        if (!available) return
        try {
            sound.play()
        } catch (ex: Throwable) {
            // Don't retry a broken clip on every message, just switch sound off.
            available = false
            LOG.e(ex) { "Error while playing notification sound" }
        }
    }

    override fun notifyPrivateMessages(num: Int, contacts: Int) = playSound()
    override fun notifyForumPosts(num: Int, forums: Int) = playSound()
    override fun notifyPrivateGroupMessages(num: Int, groups: Int) = playSound()
    override fun notifyBlogPosts(num: Int) = playSound()
}
