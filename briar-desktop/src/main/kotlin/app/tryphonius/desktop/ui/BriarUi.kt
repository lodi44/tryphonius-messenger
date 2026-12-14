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

package app.tryphonius.desktop.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.LocalTextContextMenu
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.FrameWindowScope
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowState
import androidx.compose.ui.window.rememberWindowState
import app.tryphonius.desktop.BuildData
import app.tryphonius.desktop.Strings
import app.tryphonius.desktop.attachment.media.AvatarManager
import app.tryphonius.desktop.expiration.ExpirationBanner
import app.tryphonius.desktop.login.ErrorScreen
import app.tryphonius.desktop.login.StartupScreen
import app.tryphonius.desktop.notification.NotificationProvider
import app.tryphonius.desktop.notification.SoundNotificationProvider
import app.tryphonius.desktop.notification.VisualNotificationProvider
import app.tryphonius.desktop.settings.Configuration
import app.tryphonius.desktop.settings.UnencryptedSettings
import app.tryphonius.desktop.settings.UnencryptedSettings.Theme.AUTO
import app.tryphonius.desktop.settings.UnencryptedSettings.Theme.DARK
import app.tryphonius.desktop.theme.BriarTheme
import app.tryphonius.desktop.ui.MessageCounterDataType.Blog
import app.tryphonius.desktop.ui.MessageCounterDataType.Forum
import app.tryphonius.desktop.ui.MessageCounterDataType.PrivateGroup
import app.tryphonius.desktop.ui.MessageCounterDataType.PrivateMessage
import app.tryphonius.desktop.ui.Screen.EXPIRED
import app.tryphonius.desktop.ui.Screen.MAIN
import app.tryphonius.desktop.ui.Screen.STARTUP
import app.tryphonius.desktop.updates.UpdateChecker
import app.tryphonius.desktop.utils.DesktopUtils.browseLinkIfSupported
import app.tryphonius.desktop.utils.InternationalizationUtils.i18n
import app.tryphonius.desktop.utils.KLoggerUtils.i
import app.tryphonius.desktop.utils.KLoggerUtils.w
import app.tryphonius.desktop.utils.UiUtils.DensityDimension
import app.tryphonius.desktop.viewmodel.ViewModelProvider
import io.github.oshai.kotlinlogging.KotlinLogging
import org.briarproject.bramble.api.event.EventBus
import org.briarproject.bramble.api.event.EventListener
import org.briarproject.bramble.api.lifecycle.LifecycleManager
import org.briarproject.bramble.api.lifecycle.LifecycleManager.LifecycleState.RUNNING
import org.briarproject.bramble.api.lifecycle.event.LifecycleEvent
import java.awt.EventQueue
import java.awt.Frame
import java.awt.event.WindowEvent
import java.awt.event.WindowFocusListener
import javax.annotation.concurrent.Immutable
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.seconds

enum class Screen {
    STARTUP,
    MAIN,
    EXPIRED,
}

interface BriarUi {

    @Composable
    fun start(onClose: () -> Unit)

    fun stop()
}

val LocalWindowScope = staticCompositionLocalOf<FrameWindowScope?> { null }
val LocalViewModelProvider = staticCompositionLocalOf<ViewModelProvider?> { null }
val LocalAvatarManager = staticCompositionLocalOf<AvatarManager?> { null }
val LocalConfiguration = staticCompositionLocalOf<Configuration?> { null }

@Immutable
@Singleton
internal class BriarUiImpl
@Inject
constructor(
    private val lifecycleManager: LifecycleManager,
    private val eventBus: EventBus,
    private val viewModelProvider: ViewModelProvider,
    private val avatarManager: AvatarManager,
    private val configuration: Configuration,
    private val unencryptedSettings: UnencryptedSettings,
    private val updateChecker: UpdateChecker,
    private val visualNotificationProvider: VisualNotificationProvider,
    private val soundNotificationProvider: SoundNotificationProvider,
    private val messageCounter: MessageCounter,
) : BriarUi {

    private var screenState by mutableStateOf(
        if (lifecycleManager.lifecycleState == RUNNING) MAIN
        else STARTUP
    )

    override fun stop() {
        if (lifecycleManager.lifecycleState == RUNNING) {
            lifecycleManager.stopServices()
            lifecycleManager.waitForShutdown()
        }
    }

    @OptIn(ExperimentalFoundationApi::class)
    @Composable
    override fun start(onClose: () -> Unit) {
        val focusState = remember { WindowFocusState() }
        val imageDropTarget = remember { ImageDropTarget() }

        // Restore the window geometry of the last session. Sizes are stored in dp so
        // that a change of the UI scale (or of the display density) keeps them sane.
        val windowState = rememberWindowState(
            width = (configuration.windowWidth ?: DEFAULT_WINDOW_WIDTH).coerceAtLeast(DEFAULT_WINDOW_WIDTH).dp,
            height = (configuration.windowHeight ?: DEFAULT_WINDOW_HEIGHT).coerceAtLeast(DEFAULT_WINDOW_HEIGHT).dp,
            placement = if (configuration.windowMaximized) WindowPlacement.Maximized
            else WindowPlacement.Floating,
        )

        // The window is only reachable inside the content lambda, but closing and Ctrl+W are
        // handled outside of it, so the reference is kept here.
        val windowHolder = remember { mutableStateOf<ComposeWindow?>(null) }

        Window(
            title = Strings.APP_NAME,
            onCloseRequest = {
                saveWindowGeometry(windowState)
                // Closing the window is not "stop being reachable": hide to the status
                // area and keep receiving, unless the user turned that off or the desktop
                // has no tray to hide into.
                if (AppTray.isInstalled && unencryptedSettings.closeToTray) {
                    dismissWindow(windowHolder.value)
                } else {
                    onClose()
                }
            },
            state = windowState,
            // Window-level shortcuts. Compose Desktop handles text fields and dialogs
            // itself, so these only fire when they are not consumed by a focused control.
            onPreviewKeyEvent = { event ->
                if (event.type != KeyEventType.KeyDown) false
                else when {
                    // Ctrl+Q ends the app, Ctrl+W only closes the window into the tray.
                    event.isCtrlPressed && event.key == Key.Q -> {
                        saveWindowGeometry(windowState)
                        onClose()
                        true
                    }
                    event.isCtrlPressed && event.key == Key.W -> {
                        saveWindowGeometry(windowState)
                        if (AppTray.isInstalled && unencryptedSettings.closeToTray) {
                            dismissWindow(windowHolder.value)
                        } else {
                            onClose()
                        }
                        true
                    }
                    event.key == Key.F11 -> {
                        windowState.placement = when (windowState.placement) {
                            WindowPlacement.Maximized -> WindowPlacement.Floating
                            WindowPlacement.Fullscreen -> WindowPlacement.Floating
                            else -> WindowPlacement.Maximized
                        }
                        true
                    }
                    else -> false
                }
            },
        ) {
            // Files dropped anywhere in the window go to the composer that is on screen.
            DisposableEffect(window) {
                val restore = installImageDrop(window, imageDropTarget)
                onDispose { restore() }
            }

            // changing the icon in the Composable itself automatically brings the window to front
            // see https://github.com/JetBrains/compose-jb/issues/1861
            // therefore the icon is set here on the AWT Window
            val iconNormal = painterResource("images/tryphonius_icon.png") // NON-NLS
                .toAwtImage(LocalDensity.current, LocalLayoutDirection.current, Size(32f, 32f))
            val iconBadge = painterResource("images/tryphonius_icon_badge.png") // NON-NLS
                .toAwtImage(LocalDensity.current, LocalLayoutDirection.current, Size(32f, 32f))

            windowHolder.value = window

            // Status area icon: lets the app keep running with no window open.
            DisposableEffect(window) {
                AppTray.install(
                    normal = iconNormal,
                    badge = iconBadge,
                    onShow = { raiseToFront(window) },
                    onQuit = {
                        saveWindowGeometry(windowState)
                        onClose()
                    },
                )
                onDispose {
                    AppTray.dispose()
                    windowHolder.value = null
                }
            }

            DisposableEffect(Unit) {

                val notificationCoolDown = 5.seconds.inWholeMilliseconds
                var lastNotificationPrivateMessage = 0L
                var lastNotificationForum = 0L
                var lastNotificationPrivateGroup = 0L
                var lastNotificationBlog = 0L

                val eventListener = EventListener { e ->
                    when (e) {
                        is LifecycleEvent ->
                            if (e.lifecycleState == RUNNING) screenState = MAIN
                    }
                }
                val focusListener = object : WindowFocusListener {
                    override fun windowGainedFocus(e: WindowEvent?) {
                        focusState.focused = true
                        window.iconImage = iconNormal
                        AppTray.setUnread(false)
                    }

                    override fun windowLostFocus(e: WindowEvent?) {
                        focusState.focused = false
                        // reset notification cool-down
                        lastNotificationPrivateMessage = 0
                        lastNotificationForum = 0
                        lastNotificationPrivateGroup = 0
                        lastNotificationBlog = 0
                    }
                }
                val messageCounterListener: MessageCounterListener = { (type, total, groups, inc) ->
                    if (inc && total > 0 && !focusState.focused) {
                        val callback: NotificationProvider.() -> Unit = when (type) {
                            PrivateMessage -> {
                                { notifyPrivateMessages(total, groups) }
                            }

                            Forum -> {
                                { notifyForumPosts(total, groups) }
                            }

                            PrivateGroup -> {
                                { notifyPrivateGroupMessages(total, groups) }
                            }

                            Blog -> {
                                { notifyBlogPosts(total) }
                            }
                        }
                        val (lastNotification, setLastNotification) = when (type) {
                            PrivateMessage -> lastNotificationPrivateMessage to { v: Long ->
                                lastNotificationPrivateMessage = v
                            }

                            Forum -> lastNotificationForum to { v: Long -> lastNotificationForum = v }

                            PrivateGroup -> lastNotificationPrivateGroup to { v: Long ->
                                lastNotificationPrivateGroup = v
                            }

                            Blog -> lastNotificationBlog to { v: Long ->
                                lastNotificationBlog = v
                            }
                        }

                        window.iconImage = iconBadge
                        AppTray.setUnread(true)
                        val currentTime = System.currentTimeMillis()
                        if (currentTime - lastNotification > notificationCoolDown) {
                            if (configuration.visualNotifications)
                                visualNotificationProvider.apply(callback)
                            if (configuration.soundNotifications)
                                soundNotificationProvider.apply(callback)
                            setLastNotification(currentTime)
                        }
                    }
                }

                visualNotificationProvider.init()
                soundNotificationProvider.init()
                eventBus.addListener(eventListener)
                window.addWindowFocusListener(focusListener)
                messageCounter.addListener(messageCounterListener)

                onDispose {
                    messageCounter.removeListener(messageCounterListener)
                    eventBus.removeListener(eventListener)
                    window.removeWindowFocusListener(focusListener)
                    visualNotificationProvider.uninit()
                    soundNotificationProvider.uninit()
                }
            }

            CompositionLocalProvider(
                LocalWindowScope provides this,
                LocalImageDropTarget provides imageDropTarget,
                LocalWindowFocusState provides focusState,
                LocalViewModelProvider provides viewModelProvider,
                LocalAvatarManager provides avatarManager,
                LocalConfiguration provides configuration,
                LocalTextContextMenu provides BriarTextContextMenu,
            ) {
                // invalidate whole application window in case the theme, language or UI scale
                // setting is changed
                configuration.invalidateScreen.react {
                    return@CompositionLocalProvider
                }

                window.minimumSize = DensityDimension(DEFAULT_WINDOW_WIDTH, DEFAULT_WINDOW_HEIGHT, configuration)

                val isDarkTheme = configuration.theme == DARK ||
                    (configuration.theme == AUTO && isSystemInDarkTheme())
                BriarTheme(isDarkTheme, configuration.uiScale) {
                    Column(Modifier.fillMaxSize()) {
                        // Only set when the user opted in and a newer release exists.
                        var availableUpdate by remember { mutableStateOf<String?>(null) }
                        LaunchedEffect(Unit) {
                            // Belt and braces: the update check must never be able to take
                            // the window down (it already swallows its own errors).
                            availableUpdate = runCatching {
                                updateChecker.findUpdate(BuildData.VERSION)
                            }.getOrNull()
                        }
                        availableUpdate?.let { version ->
                            UpdateBanner(
                                version = version,
                                onDownload = { browseLinkIfSupported(UpdateChecker.DOWNLOAD_URL) },
                                onDismiss = {
                                    unencryptedSettings.skippedUpdateVersion = version
                                    availableUpdate = null
                                },
                            )
                        }
                        ExpirationBanner()
                        when (screenState) {
                            STARTUP -> StartupScreen()
                            MAIN -> MainScreen()
                            EXPIRED -> ErrorScreen(i18n("startup.failed.expired"))
                        }
                    }
                }
            }
        }
    }

    /**
     * Remembers the current window geometry, so that the next start feels like a
     * continuation rather than a reset. Called when the window is closed; the values are
     * non-sensitive and therefore stored in the unencrypted settings.
     */
    private fun saveWindowGeometry(state: WindowState) {
        try {
            val maximized = state.placement == WindowPlacement.Maximized
            if (!maximized) {
                // While maximized the size is the size of the screen, which is not what
                // the user would expect after un-maximizing the window next time.
                unencryptedSettings.windowWidth = state.size.width.value.roundToInt()
                unencryptedSettings.windowHeight = state.size.height.value.roundToInt()
            }
            unencryptedSettings.windowMaximized = maximized
        } catch (e: Exception) {
            // Never let a settings write prevent the app from closing.
            LOG.w(e) { "Could not save window geometry" }
        }
    }

    private companion object {
        private val LOG = KotlinLogging.logger {}
        const val DEFAULT_WINDOW_WIDTH = 800
        const val DEFAULT_WINDOW_HEIGHT = 600
    }
}

private val TRAY_LOG = KotlinLogging.logger("app.tryphonius.desktop.ui.AppTray")

/**
 * The extended state a window should have after being raised from the tray: the same state
 * with the iconified bit cleared. Written as its own function because the bit has to go while
 * the layout bits stay - un-minimising a maximised window must not silently un-maximise it.
 */
internal fun restoredExtendedState(extendedState: Int): Int =
    extendedState and Frame.ICONIFIED.inv()

/**
 * Whether a desktop hands a click on a legacy XEmbed tray icon to the application.
 *
 * Plasma 6 does not: measured on Plasma 6.3.6 / kwin_x11, a left click on the icon reached
 * the window manager's panel only and a right click opened the panel's own menu - no mouse
 * event ever arrived in the app. See [dismissWindow] for the consequence.
 */
internal fun trayClickReachesApp(desktop: String?): Boolean {
    val d = desktop?.uppercase() ?: return true
    return !d.contains("KDE") && !d.contains("PLASMA")
}

/**
 * Gets the window out of the way when the user closes it with "close to tray" enabled.
 *
 * Unmapping it is the nicer behaviour and stays the default, but it is only safe where a
 * click on the tray icon can bring it back. A StatusNotifierItem always can, because the
 * host calls `Activate` on it; a legacy XEmbed icon on Plasma cannot. Where the click is
 * swallowed, hiding the window would leave a running messenger that nothing on screen
 * points at, so the window is minimised instead: the taskbar entry stays and the window
 * manager restores it itself.
 */
private fun dismissWindow(window: ComposeWindow?) {
    window ?: return
    if (AppTray.usesStatusNotifier || trayClickReachesApp(System.getenv("XDG_CURRENT_DESKTOP"))) {
        window.isVisible = false
    } else {
        window.extendedState = window.extendedState or Frame.ICONIFIED
        TRAY_LOG.i { "Closed to the taskbar instead of the tray (desktop swallows tray clicks)" }
    }
}

/**
 * Brings the window back after a click on the status area icon.
 *
 * `toFront()` on its own is not enough on most Linux window managers: for a window that does
 * not hold focus it only marks the taskbar entry as urgent, and for an iconified window it
 * does nothing at all. That is why clicking the icon looked like the click had been
 * swallowed. Restoring the iconified state first and then briefly taking the window
 * always-on-top is the sequence window managers reliably react to by raising the window; the
 * flag is given up again on the next event queue turn, so the user's stacking is unchanged.
 */
private fun raiseToFront(window: ComposeWindow) {
    TRAY_LOG.i {
        "Raising window: visible=${window.isVisible} showing=${window.isShowing} " +
            "active=${window.isActive} extendedState=${window.extendedState}"
    }
    val restored = restoredExtendedState(window.extendedState)
    if (restored != window.extendedState) window.extendedState = restored
    window.isVisible = true
    window.toFront()
    window.requestFocus()
    val wasOnTop = window.isAlwaysOnTop
    if (!wasOnTop) window.isAlwaysOnTop = true
    // setVisible(true) is asynchronous on X11: the map request is still in flight when the
    // next lines run, so a toFront() issued here can be applied to a window that is not on
    // screen yet and is then lost. Doing it once more from the event queue - after the map
    // request had its turn - is what actually raises the window under KWin.
    EventQueue.invokeLater {
        window.toFront()
        window.requestFocus()
        if (!wasOnTop) window.isAlwaysOnTop = false
        TRAY_LOG.i {
            "Window after raise: visible=${window.isVisible} showing=${window.isShowing} " +
                "active=${window.isActive}"
        }
    }
}
