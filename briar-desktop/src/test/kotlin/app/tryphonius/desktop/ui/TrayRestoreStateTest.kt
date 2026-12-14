/*
 * Tryphonius: This file is part of Tryphonius, a desktop client for the Briar protocol.
 * Based on Briar Desktop, Copyright (C) 2018-2024 The Briar Project.
 * Licensed under the GNU Affero General Public License v3.0 or later.
 */

package app.tryphonius.desktop.ui

import java.awt.Frame
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A click on the status area icon has to bring the window back. The part of that which can
 * go wrong quietly is the extended state: clearing the iconified bit must not touch the
 * layout bits, or a maximised window comes back as a small one in the corner.
 */
class TrayRestoreStateTest {

    @Test
    fun testNormalWindowIsLeftAlone() {
        assertEquals(Frame.NORMAL, restoredExtendedState(Frame.NORMAL))
    }

    @Test
    fun testIconifiedWindowBecomesNormal() {
        assertEquals(Frame.NORMAL, restoredExtendedState(Frame.ICONIFIED))
    }

    @Test
    fun testMaximisedWindowKeepsItsSize() {
        val maximisedAndIconified = Frame.MAXIMIZED_BOTH or Frame.ICONIFIED
        assertEquals(Frame.MAXIMIZED_BOTH, restoredExtendedState(maximisedAndIconified))
    }

    @Test
    fun testPlasmaDoesNotHandOverTrayClicks() {
        // measured: the click never reached the app on Plasma 6.3.6 / kwin_x11
        assertFalse(trayClickReachesApp("KDE"))
        assertFalse(trayClickReachesApp("plasma"))
        assertFalse(trayClickReachesApp("KDE:Plasma"))
    }

    @Test
    fun testOtherDesktopsKeepHidingToTheTray() {
        assertTrue(trayClickReachesApp("GNOME"))
        assertTrue(trayClickReachesApp("XFCE"))
        assertTrue(trayClickReachesApp(null))
    }

    @Test
    fun testUnmaximisedHorizontalKeepsItsSize() {
        val maximisedHorizontallyAndIconified = Frame.MAXIMIZED_HORIZ or Frame.ICONIFIED
        assertEquals(Frame.MAXIMIZED_HORIZ, restoredExtendedState(maximisedHorizontallyAndIconified))
    }
}
