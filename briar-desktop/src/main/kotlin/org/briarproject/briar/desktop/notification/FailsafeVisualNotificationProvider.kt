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

package org.briarproject.briar.desktop.notification

import io.github.oshai.kotlinlogging.KotlinLogging
import org.briarproject.briar.desktop.utils.InternationalizationUtils.i18n
import org.briarproject.briar.desktop.utils.KLoggerUtils.e

/**
 * Wraps a [VisualNotificationProvider] so that a failure inside a platform specific
 * implementation (JNA/ObjC/.NET interop, a missing library, a broken notification daemon)
 * can never propagate into the app. Native notification backends are a classic source of
 * [UnsatisfiedLinkError], [NoClassDefFoundError] and assorted runtime exceptions, and none
 * of those are worth crashing or spamming a user for.
 *
 * Once the delegate fails, it is disabled for the rest of the session and reported as
 * unavailable, so the UI can explain what happened.
 */
internal class FailsafeVisualNotificationProvider(
    private val delegate: VisualNotificationProvider,
) : VisualNotificationProvider {

    companion object {
        private val LOG = KotlinLogging.logger {}
    }

    private var failed = false

    override val available: Boolean
        get() = !failed && delegate.available

    override val errorMessage: String
        get() = if (failed) i18n("settings.notifications.visual.error.unsupported")
        else delegate.errorMessage

    override fun init() = guard("init") { delegate.init() }

    override fun uninit() = guard("uninit") { delegate.uninit() }

    override fun notifyPrivateMessages(num: Int, contacts: Int) =
        guard("notifyPrivateMessages") { delegate.notifyPrivateMessages(num, contacts) }

    override fun notifyForumPosts(num: Int, forums: Int) =
        guard("notifyForumPosts") { delegate.notifyForumPosts(num, forums) }

    override fun notifyPrivateGroupMessages(num: Int, groups: Int) =
        guard("notifyPrivateGroupMessages") { delegate.notifyPrivateGroupMessages(num, groups) }

    override fun notifyBlogPosts(num: Int) =
        guard("notifyBlogPosts") { delegate.notifyBlogPosts(num) }

    private inline fun guard(action: String, block: () -> Unit) {
        if (failed) return
        try {
            block()
        } catch (t: Throwable) {
            // Deliberately catches Throwable: a LinkageError from a native backend would
            // otherwise escape into the composition and take the window down.
            failed = true
            LOG.e(t) {
                "Notification provider ${delegate::class.simpleName} failed during $action, " +
                    "disabling visual notifications for this session"
            }
        }
    }
}
