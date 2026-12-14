# Briar Desktop — Stability, Security & Usability Proposal

Status: **draft for discussion** · Scope: `briar-desktop` module (v0.6.5, briar core 1.5.17)
Author: analysis pass over the current `main` working tree.

---

## 0. Implementation status

The week-1 batch below is **implemented** on top of `main`, verified with
`./gradlew briar-desktop:check` (ktlint + 33 unit tests, all green) and a real
`pinpitRun --version` run:

| Item | State | Evidence |
|------|-------|----------|
| A1 DB executor hang | done | `threading/BriarExecutorsImpl.kt`, `BriarExecutorsImplTest` (6 tests) |
| A2 crash containment | done | `utils/CrashHandler.kt` (crash report 0600 next to the logs, Swing dialog with *copy details* / *quit*, rate limited), `CrashHandlerTest` |
| A3 rotating file log | done | `utils/LogUtils.kt` (`logs/briar.log`, 5×2 MB, dir 0700), `LogUtilsTest`, Settings → Actions → *Open Log Folder* |
| A4 data-dir permissions | done | `utils/FileUtils.kt` (POSIX → fallback, no startup crash) |
| A5 native notification failures | done | `notification/FailsafeVisualNotificationProvider.kt`, hardened `SoundNotificationProvider` |
| A6 window geometry | done | `ui/BriarUi.kt` + `UnencryptedSettings(.Impl)` |
| B1 URL scheme allow-list | done | `utils/UrlPolicy.kt`, `DesktopUtils`, `HtmlText`, `LinkClickedDialog`, `UrlPolicyTest` (8 tests) |
| B2 HTML sanitising + size cap | done | `blog/BlogHtml.kt` (Jsoup safelist, 64 KiB cap), `BlogHtmlTest` |
| B6 unencrypted-settings contract | done | doc comment + key-contract test in `UnencryptedSettingsImplTest` |
| B8 update notice (minimal) | done | `updates/Version.kt` + `updates/UpdateChecker.kt`, `ui/UpdateBanner.kt`, opt-in toggle in Settings → Actions, `VersionTest`. Inert until the project publishes `https://briarproject.org/briar-desktop/latest-version.txt` |
| A7 expiry as policy, not a lock | done | `expiration/ExpirationUtils.kt`: snapshot builds never expire, release builds warn 60 days ahead and afterwards show a permanent banner with a download button — no forced stop any more (`expiration/ExpirationBanner.kt`, `ui/BriarUi.kt`) |
| B3 clipboard hygiene | done | handshake links are cleared from the clipboard after 60 s unless something else was copied (`contact/add/remote/AddContactDialog.kt`); the clipboard is only read when the user presses *paste* |
| B4 password lifecycle | done | the password is dropped from the view-model state as soon as the database is unlocked (`login/LoginSubViewModel.kt`); the show/hide toggle exists in `androidx/compose/material/OutlinedTextFieldExt.kt` |
| B7 dependency verification | done | `gradle/verification-metadata.xml`: 368 components / 658 artifacts pinned by SHA-256, including the bundled Tor and lyrebird binaries; a tampered artifact fails the build (verified by flipping a checksum) |
| C1 connection panel | done | Settings → Connections shows Tor, local network and mailbox state live, with a *Reconnect* action for Tor (`settings/SettingsViewModel.kt`, `settings/SettingDetails.kt`) |
| C3 non-blocking transport hint | done | `ui/TransportStatusBanner.kt` above the content area when Tor is inactive (silent while connecting or deliberately disabled) |
| C4 keyboard shortcuts | done | `Ctrl+Q`/`Ctrl+W` close, `F11` toggles maximised (`ui/BriarUi.kt`) |
| B5 Tor posture fix (F1) | done | `patches/bramble-desktop-connection-padding.patch` + `TorPluginTest`: connection padding is on for non-Android platforms (it was off forever because `isWifi()` is always false outside Android), applied automatically to the submodule |
| B5 Tor posture audit | done (report) | `docs/analysis/tor-teardown.md`: torrc, cookie auth, ports 59050/59051 loopback-only, baked bridge lists, locale-based country, both binaries unmodified upstream. Follow-ups F1/F2/F5 need a bramble/onionwrapper patch |
| C2 runs in the background | done | `ui/AppTray.kt`: status-area icon with the unread badge, *Show*/*Quit* menu, Ctrl+W hides, Ctrl+Q quits, and the window close button hides instead of quitting unless the user turns it off (setting only offered when the desktop has a tray). Notification click-through is still open |
| C6 drag-and-drop attachments | done | `ui/ImageDropTarget.kt`: files dropped anywhere in the window reach the composer that is on screen (one window-level `TransferHandler`, the sink is registered by `ConversationInput`); only png/jpg/jpeg that really decode are accepted, everything else is refused with the normal "no drop" cursor. `ImageDropTargetTest` (11 tests) |

Two additional bugs were found while implementing:

* writing an unencrypted setting **before** reading it crashed with
  `UninitializedPropertyAccessException` (`UnencryptedSettingsImpl.Entry.setValue`) — this
  would have hit the very first window-close after this change, and also affects
  theme/language writes in edge cases. Fixed.
* `DesktopUtils.browseLinkIfSupported` let exceptions from `Desktop.browse()` escape into
  the UI; now caught and logged.

Verified beyond unit tests: the app was started twice against `pinpitRun` with a throwaway
data directory on a real display — window renders (800×600 default), `logs/briar.log` is
written with the directory at 0700, no uncaught exceptions, no update banner while the
check is disabled.

Still open after the second batch: A8 (only Linux CI exists — macOS packaging and signing need
a real Mac to validate), the bramble/onionwrapper side of B5 (the audit is done and documented,
but F1/F2/F5 need a patch in those two upstream components), and the product work in WS-C: C2 (tray icon and notification
click-through), C5 (search inside conversations), C8 (full accessibility audit), C9 (backup/export needs
core changes). Signal that B8 needs a decision: the endpoint does not exist yet, so treat it as
inert until someone publishes the version file.

---

## 1. How this was analysed

Read-only review of the desktop module (~21.8k LOC Kotlin in 205 files) plus its build,
CI and test setup:

* entry points & DI graph: `Main.kt`, `BriarDesktopApp.kt`, `DesktopModule.kt`, `DesktopCoreModule.kt`
* UI shell & state: `ui/BriarUi.kt`, `ui/MainScreen.kt`, `viewmodel/*`, `threading/*`
* untrusted-input paths: `blog/HtmlText.kt`, `blog/LinkClickedDialog.kt`, `utils/DesktopUtils.kt`,
  `conversation/AttachmentItem.kt`, `utils/ImagePicker.kt`, `notification/*`
* secrets/settings: `settings/UnencryptedSettingsImpl.kt`, `login/*`, `utils/FileUtils.kt`
* delivery: `build.gradle.kts`, `.gitlab-ci.yml`, `briar-desktop/src/main/resources/logback.xml`
* UX surfaces: `navigation/BriarSidebar.kt`, `login/StartupScreen.kt`, `settings/SettingsOptionList.kt`

No behaviour was changed. Nothing below is a "rewrite"; every item is incremental and
independently mergeable.

**Method note:** findings are marked with file:line evidence so they can be verified in a
review. Effort is S (<1 day), M (1–3 days), L (>3 days).

---

## 2. Executive summary — the five changes that matter most

| # | Change | Why |
|---|--------|-----|
| 1 | **Scheme allow-list before opening links** (`DesktopUtils.browseLinkIfSupported`) | Remote content (a contact's blog) currently reaches `Desktop.browse(URI(href))` unfiltered. `file:`, `data:` and OS-registered schemes can open local files or hand off to arbitrary handlers; on Windows a `file://` UNC path can leak NTLM hashes. One-file fix. |
| 2 | **Never lose a coroutine on the DB executor** (`threading/BriarExecutorsImpl.kt`) | `onDbThread` catches and logs exceptions, but the suspend wrappers only `cont.resume()` on success — a failing DB task leaves the caller suspended **forever** (silent UI hang, no error). |
| 3 | **Visible connection state + retry** (Tor is the product) | Tor status is today a 12 dp coloured dot in the sidebar avatar (`BriarSidebar.kt:125`). Bootstrap failure is the #1 support topic and is currently indistinguishable from "no new messages". |
| 4 | **Diagnostics: rotating log file + one-click export** (`utils/LogUtils.kt`, `logback.xml`) | Logs go to stdout only. A user with a bug has literally nothing to send, so support is guesswork. |
| 5 | **Update / expiry path** (`expiration/*`, no update check anywhere) | Builds expire by design (`Screen.EXPIRED`) and there is no in-app update check; users run stale Tor/lyrebird until the app refuses to start. |

---

## 3. Findings

### 3.1 Stability / correctness

| ID | Finding | Evidence |
|----|---------|----------|
| S1 | Suspend DB helpers hang on failure: `onDbThread` swallows `Exception`; `runOnDbThread`/`runOnDbThreadWithTransaction` resume only in the happy path, so the caller coroutine is never resumed (and cannot be cancelled). | `threading/BriarExecutorsImpl.kt:52-101` |
| S2 | Only a logging uncaught-exception handler; no crash dialog, no crash file, no "copy details" path. A failure on the EDT silently closes/breaks the window. | `Main.kt:134-136` |
| S3 | No file logging: console-only appender; `--debug` → `Level.ALL` on stdout. Nothing survives the session. | `resources/logback.xml`, `LogUtils.kt` |
| S4 | `FileUtils.setRWX` uses `Files.setPosixFilePermissions`, which throws `UnsupportedOperationException` on FAT/exFAT/some network mounts → startup crash in `Main.getDataDir()` with a stack trace only. | `utils/FileUtils.kt:27-40`, `Main.kt:147` |
| S5 | Native notification providers (JNA/libnotify, jfa, toast4j) can throw `UnsatisfiedLinkError`/`NoClassDefFoundError` on minimal distros; no degradation boundary around `init()`. | `notification/*` |
| S6 | Window size/maximised/position not persisted — every start resets to 800×600 (`window.preferredSize`), although UI scale is persisted. | `ui/BriarUi.kt:245-246`, `settings/UnencryptedSettingsImpl.kt` |
| S7 | No DB-task cancellation on ViewModel teardown: work started in `onInit` keeps emitting into a cleared ViewModel. | `viewmodel/ViewModel.kt:33-48`, `DbViewModel.kt` |
| S8 | Build expiry is compiled in and is currently disabled by hand-editing two files in the working tree — a foot-gun that can ship, and a hard lock when it does fire. | `expiration/ExpirationUtils.kt:45`, `expiration/ExpirationBanner.kt:79`, `git diff` |
| S9 | Test entry points are `fun main()` harnesses; no headless UI smoke test; macOS is never built in CI though it is a supported target. | `src/test/.../TestStartupWithAccount.kt:22`, `.gitlab-ci.yml` |
| S10 | No desktop-module dependency verification (briar-core pins via `gradle-witness`; the desktop module does not), and tor/lyrebird binaries arrive via Maven with no checksum gate. | `build.gradle.kts:32`, `briar-desktop/build.gradle.kts:100-118` |

### 3.2 Security

| ID | Finding | Evidence |
|----|---------|----------|
| SEC1 | **No URL scheme allow-list.** `href` from remote HTML is passed through `handleLink` → dialog → `Desktop.browse(URI(link))`. Only `http(s)`/`mailto` should ever be opened. | `blog/HtmlText.kt:229-231, 361`, `blog/LinkClickedDialog.kt:66`, `utils/DesktopUtils.kt:27` |
| SEC2 | **HTML is parsed, never sanitised**: `Jsoup.parse(html)` walks whatever a contact sends. Harmless today because only text nodes are rendered, but unbounded size/nesting is a jank/DoS vector, and the parser is one feature away (images, spans) from becoming an injection surface. | `blog/HtmlText.kt:311`, comment at `:99-101` |
| SEC3 | Clipboard: handshake links and pasted content persist indefinitely; the add-contact dialog **reads the clipboard automatically** on open (covert read / clipboard-hijack assist). | `contact/add/remote/AddContactDialog.kt:403-405`, `:328` |
| SEC4 | Password held as `String` in a Compose state that is not cleared after successful login. | `login/LoginSubViewModel.kt:49-60` |
| SEC5 | Tor control port: **reviewed, see `docs/analysis/tor-teardown.md`**. It is `59051` (SOCKS `59050`, override via `--control-port`), both bound to `127.0.0.1` only, with `CookieAuthentication 1` and a `0600` cookie in a `0700` directory — plain COOKIE auth, no password, no `SAFECOOKIE`. Residual risk is a same-user process, which could read the cookie either way. Remaining gap: the chosen ports are not logged or shown, so support cannot see them. | `AbstractTorWrapper` (onionwrapper 0.1.4), `bramble-api/.../TorConstants.java:12-13` |
| SEC6 | Unencrypted `java.util.prefs` store is *correct today* (theme/lang/scale only) but undocumented and untested — a future "remember last view" key silently downgrades privacy. | `settings/UnencryptedSettingsImpl.kt:41-52`, `HACKING.md` |
| SEC7 | No integrity check on the DB file permissions at startup (group/world-readable DB after a botched restore or a permissive umask). | `Main.kt:147`, `utils/FileUtils.kt` |
| SEC8 | No auto-update and no security-advisory surface: stale Tor/lyrebird with known CVEs is the dominant real-world risk for a Tor app distributed as semi-official `.deb`/AppImage/MSI. | `README.md` (download section), `expiration/*` |

Positive findings worth keeping (and covering with tests): notifications contain only
aggregate counts, never message text (`notification/AbstractNotificationProvider.kt`), and
external links already show a warning dialog with the URL (`blog/LinkClickedDialog.kt`).

### 3.3 User-friendliness

| ID | Finding |
|----|---------|
| UX1 | Connection state is a coloured dot with a tooltip; no bootstrap progress, no retry, no "why am I offline" panel. The mailbox troubleshooting wizard shows the pattern to reuse. |
| UX2 | No keyboard shortcuts at all (`onKeyEvent`/`KeyShortcut` absent): no Ctrl+Q/W, Ctrl+F, Ctrl+N, Esc-to-close, Tab-order audit. |
| UX3 | No search inside a conversation (search exists only in `ContactList`/`ThreadedGroupList`). |
| UX4 | No drag-and-drop of images into a conversation; only an AWT `FileDialog`. |
| UX5 | No notification click-through: clicking a notification cannot raise the window on the relevant conversation. |
| UX6 | No tray icon / "close to tray" with unread badge — for a desktop messenger this is the single most requested behaviour; closing the window quits and stops receiving. |
| UX7 | No password reveal toggle, no Caps-Lock hint; auth errors are boolean flags (`passwordInvalidError`). |
| UX8 | Accessibility is one helper (`Modifier.description`) with a "workaround" comment; no systematic content descriptions, no focus indicators. |
| UX9 | Error surfaces are modal or terminal (`ErrorScreen`), no persistent non-blocking banner for degraded states (transport, mailbox, expiry-soon). |
| UX10 | No backup/restore or "export my identity/contacts" path — losing `~/.briar` loses the account (`README` FAQ only offers delete). |

---

## 4. Proposed work

### WS-A — Stability (in order)

**A1. Make the DB executor total (S, high value)**
Rework `BriarExecutorsImpl` so every path resumes the continuation exactly once:

```kotlin
override suspend fun <T> runOnDbThread(@DatabaseExecutor task: () -> T): T =
    suspendCancellableCoroutine { cont ->
        onDbThread {
            try { cont.resume(task()) }
            catch (e: Throwable) { cont.resumeWithException(e) }
        }
    }
```
plus a bounded wait (`withTimeoutOrNull`) at the `DbViewModel` layer, and
`ensureActive()` before resuming so cancellation is honoured. Same treatment for
`runOnDbThreadWithTransaction` (transfer the exception out of `transactionWithResult`).
*Acceptance:* a test that makes the DB task throw, asserting the caller receives the
exception and the app stays responsive; no `cont` left suspended.

**A2. Crash containment (M).**
* Keep the logging handler, add a `Thread` handler for the EDT that shows a
  non-destructive "Something went wrong / Copy details / Quit" dialog.
* Write `crash-<timestamp>.log` next to the data dir (mode 0600) and link it from the dialog.
* Add an opt-in, off-by-default crash-report submission (no content, only stack + version);
  never send anything by default.

**A3. Diagnostics bundle (S).**
Add a `RollingFileAppender` (`~/.briar/desktop/logs/briar.log`, 5×2 MB, 0600) plus a
Settings → Actions entry "Export diagnostics" that zips: build data (`BuildData`),
OS/JVM, Tor plugin state log, the last log files, and a scrubbed redacted settings dump.
Redaction: no message text, no contact names, no onion addresses (hash them).

**A4. Hardening around the data dir (S).**
Wrap `setRWX` in a capability check with fallback (`Files.isPosixFileSupported`, else
`File.setReadable(false, false)`), and refuse to start only when the directory is genuinely
unusable. Add the SEC7 permission check as a warning, not a crash.

**A5. Degrade native integrations (S).**
Guard each notification provider `init()`/`sendNotification` behind `NoClassDefFoundError` /
`UnsatisfiedLinkError` / `Exception` and fall back through `VisualNotificationProvider`
chain (already abstracted). Log once, not per event.

**A6. Persist window geometry (S).**
Store size/maximised in `UnencryptedSettings` (non-sensitive) and clamp to screen bounds.
Also fixes UX annoyance.

**A7. Kill the source-editing expiry hack (S).**
Replace the working-tree edit with a build property (`-PdisableExpiry=true`) and a
`DesktopFeatureFlags.shouldEnforceExpiry()`; when expiry is near, degrade to a
non-blocking banner + read-only mode instead of a hard lock (see UX9/C3).

**A8. Test & CI uplift (M).**
* Headless Compose UI smoke test in CI (`TestStartupWithoutAccount`, `TestStartupWithAccount`
  already exist — wire them to a JUnit/TestNG runner task instead of `fun main()`).
* Add a macOS job (build only) since `macosArm64`/`macosX64` ship.
* Add `ktlintCheck` to the local pre-push hook (or `check` already covers it — document it).
* Add `gradle/verification-metadata.xml` (`--write-verification-metadata sha256`) for the
  desktop module and a checksum assertion for the tor/lyrebird artifacts (see SEC/S10).

### WS-B — Security (in order)

**B1. Central `UrlPolicy` + allow-list (S, highest value).**
New `utils/UrlPolicy.kt`:

```kotlin
private val allowed = setOf("http", "https", "mailto")
fun Uri.safeToOpen(): Boolean =
    scheme?.lowercase() in allowed && !isOpaque
```
Call it in `DesktopUtils.browseLinkIfSupported` (single choke point) **and** filter
non-safe hrefs out of `HtmlText` so they render as plain text. Reject userinfo and
punycode-lookalike hosts in the warning dialog display (show the full, untruncated URL).
*Acceptance:* unit tests for `javascript:`, `data:`, `file:`, `file://attacker/share`,
`http://user:pass@host`, mixed-case schemes, and a regression test that the dialog is
never bypassed.

**B2. Sanitise rendered HTML at the boundary (S).**
`Jsoup.clean(html, Safelist.basic())` before `Jsoup.parse`, plus a hard size cap
(e.g. 64 KiB, truncate with a "post too long" notice) and a nesting depth cap in the
`NodeVisitor`. Keeps the renderer's supported-tag list as the single source of truth.

**B3. Clipboard hygiene (S).**
* Add-contact dialog: read the clipboard only on explicit user action ("Paste link"),
  not on open.
* Clear clipboard after N seconds (default 60) for handshake links and for
  `ChangePasswordDialog` fields; show a one-line toast that it will be cleared.

**B4. Password lifecycle (S).**
Clear `_password` on successful login and on dialog dismissal; add a
"show password" toggle on the login and change-password screens (helps UX7 too);
prefer `CharArray` in the dialog-to-manager handoff where the API allows.

**B5. Tor/config posture review (M) — cross-repo with briar — AUDIT DONE, see `docs/analysis/tor-teardown.md`.**
The torrc, the control channel, the bridge data and both native binaries were read end to
end. The posture is sound (loopback-only, cookie auth, `DisableNetwork 1`, `SafeSocks 1`,
unmodified upstream tor/lyrebird). Three follow-ups came out of it: connection padding is
permanently off on desktop (F1, needs a bramble patch), `torrc`/`done` are written `0664`
(F2), and tor's own log lines never reach the log file (F5, needs an onionwrapper fork).
Original task text:
Verify and, if needed, patch in `bramble-core`: cookie authentication on the control port,
prefer an ephemeral control port, no world-writable torrc, log the chosen ports at INFO.
Document the default ports in Settings → Connections, with a warning when a control port is
reachable from another local user.

**B6. Unencrypted-settings guard (S).**
Add a unit test asserting the exact set of keys written to `java.util.prefs`
(`theme`, `language`, `uiScale`, + new window geometry) and a comment block in
`UnencryptedSettingsImpl` stating the contract. On Linux also create the prefs node with
owner-only permissions where the JDK allows it.

**B7. Supply chain (M).**
Gradle dependency verification for `briar-desktop`, SHA-256 allow-list for
`org.briarproject:tor-*`/`lyrebird-*`, and a CI step that fails on an unverified artifact.
Document how to update (`update-dependency-pinning.sh` exists in the submodule only).

**B8. Update & advisory channel (L, product decision).**
Minimum viable: signed `version.json` on briarproject.org checked once per start (via Tor or
direct, user-configurable), a non-blocking banner "Update available (0.6.6) — security
fixes", and a "What's new" screen. Never auto-install. This is the highest-leverage
security measure that does not touch the crypto.

### WS-C — Usability

**C1. Connection panel (M).** Replace the dot with a status area that shows:
`Tor bootstrap % → Connecting → Connected`, last error (`TransportStateEvent` +
plugin state), "Retry now", "Open logs", "Troubleshooting" (reuse the mailbox wizard
structure). Keep the dot as the collapsed form.

**C2. Notification click-through & tray (M).**
* On notification click: raise/focus the window and open the related conversation.
* Tray icon with unread count; "Close to tray" and start-minimised options in
  Settings → General. Respect `XDG_CURRENT_DESKTOP`/libappindicator availability and
  degrade gracefully.

**C3. Non-blocking status banners (S).** One banner component, priority-ordered:
security update > expiry soon > transport down > mailbox problem. Replaces the
terminal expiry screen with "read-only + banner" and keeps the app usable.

**C4. Keyboard & focus (S/M).** Ctrl+Q/W close, Ctrl+F search (context-scoped),
Ctrl+N new conversation/post, Esc closes dialogs/drawers, Ctrl+, settings, plus
documented Tab-order and visible focus rings. One `KeyShortcut` map per screen.

**C5. Search inside conversations and forums (M).** Reuse `SearchTextField` +
`briar-core` query APIs if available; otherwise client-side filter over loaded messages
with an explicit "only loaded messages" hint.

**C6. Drag-and-drop attachments (S/M).** `dropTarget` on the conversation input → the
existing image-compression pipeline (`attachment/media/ImageCompressor`). Same validation
as `ImagePicker` (extension + real decode).

**C7. Password & auth UX (S).** Reveal toggle, Caps-Lock indicator, distinct messages for
`INVALID_PASSWORD` vs `KEY_STRENGTHENER_ERROR` vs `DB_ERROR` (already modelled — surface it),
and a "forgot password" path that explains the delete-account trade-off before it happens.

**C8. Accessibility pass (M).** Content descriptions for all icon-only buttons, focus
order audit of the sidebar/main switch, contrast check of `theme/Colors.kt` in both themes,
and a screen-reader smoke test on the three main flows.

**C9. Backup/export identity (L, cross-repo).** At minimum: export an encrypted archive of
the account + contact list, and a restore path; if core support is missing, ship
"export contacts as text" plus prominent documentation.

---

## 5. Sequencing

**Week 1 — quick wins (all S, no product decisions needed)**
A1, A3, A4, A5, A6, B1, B2, B3, B6, C3 (banner component only). Delivers the hang fix,
the link allow-list, diagnostics, and the first stability wins in one merge window.

**Sprint 2 — hardening**
A2, A7, A8, B4, B5, B7, C1, C4, C7.

**Sprint 3 — desktop feel**
C2, C5, C6, C8, B8 (if approved), A8 macOS CI.

**Later / needs cross-repo work**
B8 auto-update plumbing, C9 backup, B5 bramble patch if the audit finds gaps.

---

## 6. Measurement (so "more stable" is falsifiable)

* **Stability:** crash-free session ratio and count of `runOnDbThread` hangs, both
  measurable once A2/A3 exist; target 0 silent hangs (assert: no unresolved continuations
  in logs), <0.5% crash-free-session loss.
* **Security:** URL policy unit tests at 100% branch coverage on the allow-list;
  dependency verification green; zero 0600 violations at startup.
* **Usability:** time-to-first-message for a fresh install (target: visible Tor progress
  within 2 s, actionable error within 60 s), keyboard-only completion of the three core
  flows, and support requests referencing "cannot connect" as a tracked baseline.

---

## 7. Risks & constraints

* **Upstream:** `briar/` is a submodule; B5/B8-part-2/C9 changes must land upstream as MRs.
  Everything in WS-A/WS-B (B1–B4, B6, B7) is contained in `briar-desktop`.
* **AGPLv3:** all new files keep the existing header; a diagnostics export tool is fine
  (local only, opt-in).
* **No silent telemetry:** A2/A3 are local-only; any crash reporting must be explicit opt-in,
  content-free, and documented — this is a privacy product.
* **i18n:** every new string goes through `strings/Tryphonius.properties` + Transifex
  (`.tx/config`); do not hardcode.
* **Compose quirks:** threading rule from `HACKING.md` (no composable `State` in other
  threads) must be respected in A1/A7; use local snapshots.

---

## 8. Out of scope (explicitly)

Multi-account, sync between desktop and Android, disappearing messages
(`shouldEnableDisappearingMessages = false` today — product decision), E2E voice/video,
and any change to Briar's cryptographic protocols.
