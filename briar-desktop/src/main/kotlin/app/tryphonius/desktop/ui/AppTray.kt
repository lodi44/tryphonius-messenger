/*
 * Tryphonius: This file is part of Tryphonius, a desktop client for the Briar protocol.
 * Based on Briar Desktop, Copyright (C) 2018-2024 The Briar Project.
 * Licensed under the GNU Affero General Public License v3.0 or later.
 */

package app.tryphonius.desktop.ui

import app.tryphonius.desktop.utils.InternationalizationUtils.i18n
import app.tryphonius.desktop.utils.KLoggerUtils.i
import app.tryphonius.desktop.utils.KLoggerUtils.w
import io.github.oshai.kotlinlogging.KotlinLogging
import java.awt.AWTException
import java.awt.Image
import java.awt.MenuItem
import java.awt.PopupMenu
import java.awt.SystemTray
import java.awt.TrayIcon
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent

/**
 * The status area icon that lets the app keep running with no window open.
 *
 * A messenger that stops receiving when its window is closed is a messenger that is
 * either always on top of everything or useless, so closing the window puts the app into
 * the tray instead of ending it. The icon carries the same unread badge as the window
 * title, nothing else: no counts in the tooltip, no contact names.
 *
 * Every call is defensive - `SystemTray` is missing on some minimal X sessions and throws
 * on others, and that must never take the app down. If the tray cannot be installed,
 * closing the window keeps its old meaning (quit), which [isAvailable] reports.
 */
object AppTray {

    private val LOG = KotlinLogging.logger {}

    private var trayIcon: TrayIcon? = null
    private var iconNormal: Image? = null
    private var iconBadge: Image? = null
    private var unread = false

    /** Whether this desktop offers a system tray at all. */
    val isSupported: Boolean
        get() = SystemTray.isSupported()

    /** Whether the icon is installed right now. */
    val isInstalled: Boolean
        get() = trayIcon != null

    /**
     * Installs the icon. Returns true when the tray really carries an icon afterwards;
     * callers must only hide the window when this returns true.
     */
    fun install(
        normal: Image,
        badge: Image,
        onShow: () -> Unit,
        onQuit: () -> Unit,
    ): Boolean {
        if (!isSupported) {
            LOG.w { "No system tray on this desktop, closing the window will quit" }
            return false
        }
        if (trayIcon != null) return true
        return try {
            iconNormal = normal
            iconBadge = badge
            val menu = PopupMenu()
            MenuItem(i18n("tray.show"))
                .apply { addActionListener { LOG.i { "Status area menu: show selected" }; onShow() } }
                .also(menu::add)
            menu.addSeparator()
            MenuItem(i18n("tray.quit")).apply { addActionListener { onQuit() } }.also(menu::add)

            val icon = TrayIcon(normal, i18n("tray.tooltip"), menu)
            icon.isImageAutoSize = true
            icon.addMouseListener(object : MouseAdapter() {
                override fun mouseClicked(e: MouseEvent) {
                    // Logged because whether a desktop tray forwards clicks at all is not
                    // something this code can find out on its own - Plasma, for one, shows
                    // legacy XEmbed icons but does not always hand the click to the app.
                    LOG.i { "Status area icon clicked: button=${e.button} count=${e.clickCount}" }
                    if (e.button == MouseEvent.BUTTON1) onShow()
                }
            })
            SystemTray.getSystemTray().add(icon)
            trayIcon = icon
            LOG.i { "Status area icon installed" }
            true
        } catch (e: AWTException) {
            LOG.w(e) { "Could not install the tray icon" }
            false
        } catch (e: UnsupportedOperationException) {
            LOG.w(e) { "Could not install the tray icon" }
            false
        } catch (e: SecurityException) {
            LOG.w(e) { "Could not install the tray icon" }
            false
        }
    }

    /** Swaps between the plain and the badged icon; carries no text about the messages. */
    fun setUnread(hasUnread: Boolean) {
        if (unread == hasUnread) return
        unread = hasUnread
        val icon = trayIcon ?: return
        val image = if (hasUnread) iconBadge else iconNormal
        if (image != null) {
            try {
                icon.image = image
            } catch (e: RuntimeException) {
                LOG.w(e) { "Could not update the tray icon" }
            }
        }
    }

    fun dispose() {
        val icon = trayIcon ?: return
        trayIcon = null
        try {
            SystemTray.getSystemTray().remove(icon)
        } catch (e: RuntimeException) {
            LOG.w(e) { "Could not remove the tray icon" }
        }
    }
}
