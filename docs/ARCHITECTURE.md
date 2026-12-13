# Architecture

Tryphonius is a Kotlin/Compose desktop app plus two vendored protocol layers. This document
describes what runs where, so that a change can be placed in the right module.

```
briar-desktop/            ← the application (this repository's own code, ~22k LOC Kotlin)
briar/                    ← git submodule, code.briarproject.org/briar/briar
├── bramble-api/          transport, database and crypto interfaces
├── bramble-core/         transports (Tor, LAN, mailbox), database, lifecycle
├── bramble-java/         JVM implementations
├── briar-api/            messaging feature interfaces
└── briar-core/           private messages, groups, forums, blogs, identity
buildSrc/                 Gradle plugin generating BuildData (git hash, version, date)
```

## Startup

```
main()                      parses the CLI (Clikt), sets up logging
 └─ Main.getDataDir()       resolves/migrates ~/.tryphonius/desktop
     └─ CrashHandler.install()
         └─ DaggerBriarDesktopApp     Dagger component
             ├─ BrambleCoreModule     transport, DB, lifecycle
             ├─ BriarCoreModule       features
             └─ DesktopModule         platform wiring
                 └─ DesktopCoreModule data dir, Tor ports, window, notifications
                     └─ BriarUi.start()   one Compose Window
```

`DesktopModule` decides which transports exist on this platform: `UnixTorPluginFactory`,
`MacTorPluginFactory` or `WindowsTorPluginFactory`, plus `LanTcpPluginFactory` (duplex) and
`MailboxPluginFactory` (simplex). `FeatureFlags`/`DesktopFeatureFlags` switch features on or
off (private groups, forums, blogs, image attachments on; disappearing messages off).

## UI layer

* `ui/BriarUi.kt` — the single window: screen state (`STARTUP` → `MAIN` → `EXPIRED`),
  window icon/unread badge, notification cool-down, window geometry, update banner.
* `ui/MainScreen.kt` — root of the main tree: sidebar plus a `when (uiMode)` switch over
  `CONTACTS`, `GROUPS`, `FORUMS`, `BLOGS`, `MAILBOX`, `SETTINGS`, `ABOUT`. All state is held
  here or one level below and passed down to stateless composables.
* Feature packages mirror the core features: `conversation/`, `privategroup/`, `forum/`,
  `blog/`, `threadedgroup/`, `mailbox/`, `contact/`, `introduction/`, `settings/`.
* `theme/`, `ui/` — shared widgets and styling; `androidx/compose/material/` holds copied
  material extensions that Compose Desktop does not provide.

## Custom MVVM layer

`viewmodel/` is **not** androidx.lifecycle; it is a small, purpose-built layer:

| Piece | Purpose |
|---|---|
| `ViewModel` | `onEnterComposition()` / `onExitComposition()`; injecting one instance into two composables throws |
| `ViewModelProvider` / `ViewModelFactory` | Dagger multibinding `Class<out ViewModel> → Provider<ViewModel>`; call `viewModel()` inside a composable |
| `DbViewModel` | runs work on the `@DatabaseExecutor` thread, optionally inside a transaction |
| `EventListenerDbViewModel` | same, plus an `EventBus` listener lifecycle |
| `asState()`, `update {}`, `SingleStateEvent` | adapters that keep mutable state out of composables |

## Threading rules

Three executors exist (`threading/BriarExecutors`): UI (Swing), database, and IO.

* Work that touches the database **must** go through `DbViewModel` /
  `BriarExecutors.runOnDbThread*`; these wait for the database to be opened first and
  resume the caller with the result *or the failure*.
* A failing database task must never leave a caller suspended: the suspend helpers resume
  on every path (a regression here used to freeze parts of the UI silently).
* Read composable state into a local variable *before* using it on another thread.
* Prefer `Transaction.attach` for UI updates that depend on a committed transaction.

## Events

Core features publish events on bramble's `EventBus` (new message, transport state change,
lifecycle change, …). ViewModels subscribe in `onInit`/`onCleared`; `ui/BriarUi.kt`
subscribes for lifecycle and unread counters.

## Storage and settings

* Encrypted: everything in the database (identity, contacts, messages, encrypted settings
  such as notification toggles) — unlocked with the user's password at login.
* Unencrypted (`java.util.prefs`): theme, language, UI scale, window geometry and the two
  update preferences. The exact key set is asserted by
  `UnencryptedSettingsImplTest` — nothing else belongs there, because the store is readable
  before the database is unlocked.
* Files: `<data-dir>/logs/` for the rotating log and crash reports.

## Security-relevant modules

| Module | Responsibility |
|---|---|
| `utils/UrlPolicy` | allow-list for links handed to the operating system |
| `blog/BlogHtml` | sanitises remote HTML (Jsoup safelist) and caps its size |
| `utils/DesktopUtils` | the single place that opens URLs/directories |
| `utils/CrashHandler` | reports, rate limits and logs uncaught exceptions |
| `utils/LogUtils` | console plus rotating file appender, owner-only directory |
| `notification/FailsafeVisualNotificationProvider` | isolates native backends (JNA/ObjC/.NET) |
| `updates/UpdateChecker` + `updates/Version` | opt-in release check, never downloads |

## Build data

`buildSrc/` generates `BuildData` (version, git hash/branch/tag, commit time, core version)
into `build/generatedBuildData/`. Deleting that directory is safe; Gradle regenerates it.
`buildData.packageName` also determines the package of the generated file.
