# Tryphonius

Tryphonius is a desktop messenger for people who do not want a server in the middle.
Messages are exchanged directly between devices — over the Tor network when the internet
is available, and over the local network when it is not. There is no account on a server,
no phone number, no e-mail address and no contact list in the cloud.

The application is built on top of the [Briar](https://briarproject.org) protocol
libraries (AGPLv3, © The Briar Project) and is a rebranded, independently packaged build of
Briar Desktop. See [Licence and attribution](#licence-and-attribution).

|  |  |
|---|---|
| **Platform** | Linux (x86_64), with the same source building for Windows and macOS |
| **Runtime** | Ships its own Java 17 runtime — no JRE needed |
| **Network** | Tor (bundled), local Wi-Fi/LAN, optional Mailbox for offline delivery |
| **Storage** | One encrypted database per device, `<data-dir>` protected by a password |

## Features

* **Private messages** — one-to-one chats with delivery status, images and disappearing
  messages
* **Private groups** — invitation-only group chats
* **Forums** — public discussion boards shared between contacts, with threaded topics
* **Blogs** — long-form posts with RSS-style feeds, HTML formatting and sharing controls
* **Contacts** — added in person by exchanging a handshake link; no directory lookup
* **Mailbox** — optional relay so messages arrive while both devices are offline
* **Two transports** — Tor for the internet, LAN for the same network; automatic failover
* **Localisation** — 35 languages

## Install

### Debian / Ubuntu

```bash
sudo apt install ./tryphonius-ubuntu-24.04-x64-0.6.5-snapshot.deb
```

The package installs to `/opt/tryphonius`, adds `/usr/bin/tryphonius`, a menu entry and
the AppStream metadata. Builds are published as release assets of this repository.

### Arch Linux

```bash
sudo pacman -U tryphonius-0.6.5-1-x86_64.pkg.tar.zst
```

Or build from source with `packaging/arch/PKGBUILD`, see [docs/PACKAGING.md](docs/PACKAGING.md).

### Run from a checkout

```bash
git clone --recurse-submodules <this repository>
cd briar-desktop
./gradlew pinpitRun
```

## First start

1. Choose a nickname. It cannot be changed later — it is part of your identity and is
   shown next to everything you post.
2. Choose a password. It encrypts the database on this device; there is no reset, no
   recovery e-mail and no backup copy anywhere.
3. Wait for the Tor bootstrap to finish (the status indicator in the sidebar). Adding
   contacts and posting only work while the app is online.
4. Add a contact: *Contacts → plus →* share the handshake link in person or over another
   channel, then paste the link your contact sends back.

## Where your data lives

| Path | Content |
|---|---|
| `~/.tryphonius/desktop/` | Account, contacts, messages (encrypted database) |
| `~/.tryphonius/desktop/logs/tryphonius.log` | Rotating log files (5 × 2 MB), owner-only |
| `~/.tryphonius/desktop/logs/crash-*.log` | Crash reports, written when the UI hits an unexpected error |

`~/.briar/desktop` from earlier Briar-branded builds is moved to the new location on the
first start; the old preference node (theme, language, UI scale) is copied once as well.
Override the location with `--data-dir PATH` or the environment variable
`TRYPHONIUS_DATA_DIR`.

**Back up your data directory while the app is closed.** Without it there is no way to get
your identity or your messages back — by design.

## Command line

```
tryphonius [--version] [--debug] [-v]… [--data-dir PATH] [--socks-port PORT] [--control-port PORT]
```

| Option | Meaning |
|---|---|
| `--version` | Print the build information and exit |
| `--debug`, `-d` | Log everything (very verbose) |
| `-v`, `-vv` | Info / debug logging |
| `--data-dir PATH` | Data directory (default `~/.tryphonius/desktop`) |
| `--socks-port`, `--control-port` | Ports used to talk to the bundled Tor |

## Security model (short version)

* Traffic leaves the device exclusively through Tor or the local network. Nothing is sent
  to an operator, including anonymous telemetry — there is none.
* The database is encrypted with your password. Logs contain no message content, no
  contact names and no onion addresses.
* Links from remote content (for example blog posts) are restricted to `http`, `https` and
  `mailto` before the operating system sees them, and HTML is sanitised against a fixed
  allow-list.
* Notification texts only contain counts, never message content.
* The only optional network request besides messaging is the update check, which is **off
  by default** (Settings → Actions) and contacts `briarproject.org` directly, revealing
  your IP address to that host.
* Every dependency is pinned to a SHA-256 checksum in `gradle/verification-metadata.xml`,
  including the bundled Tor and lyrebird binaries.

## Keyboard

| Keys | Action |
|---|---|
| `Ctrl+Q`, `Ctrl+W` | Quit (the window geometry is saved) |
| `F11` | Toggle maximised |
| `Ctrl+V` | Paste a handshake link (only where a link field is focused) |

More: [docs/PRIVACY.md](docs/PRIVACY.md) and [docs/SECURITY.md](docs/SECURITY.md).

## Building, testing, packaging

```bash
./gradlew pinpitRun                # run from source
./gradlew briar-desktop:check      # ktlint + all unit tests
./gradlew pinpitPackageDefaultDebUbuntuNobleX64
./utils/create-arch-package.sh     # Arch package from the pinpit distributable
```

Requirements, artefact paths and troubleshooting: [docs/BUILDING.md](docs/BUILDING.md).

### What the build does to the `briar/` submodule

Two idempotent setup tasks run automatically before `:bramble-core` compiles. Both can also be
run by hand.

| Task | What it does | Why |
|---|---|---|
| `applySubmodulePatches` | applies every file in `patches/` to the submodule's working tree | the submodule tracks upstream, which this project cannot push to — see [patches/README.md](patches/README.md) |
| `excludeSubmodulePaths` | keeps `briar-android`, `bramble-android` and `briar-mailbox/mailbox-android` out of the checkout via `git sparse-checkout` | this project ships no Android target, and those sources on disk invite the assumption that an Android rule in them constrains the core — the permanently-disabled connection padding came from exactly that misreading |

`excludeSubmodulePaths` is deliberately a checkout setting and not a patch: a patch changes
code, this changes which code is on disk at all. Because it is `git sparse-checkout`, it
survives `git checkout` and `git submodule update`; a fresh clone needs no manual step once the
build has run once.

If you change dependencies, `gradle/verification-metadata.xml` has to be regenerated:

```bash
./gradlew --write-verification-metadata sha256 briar-desktop:check
```

Commit the resulting file together with the dependency change, otherwise CI fails — that is
the point of the pinning.
Details about the code: [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

## Project documentation

| Document | Content |
|---|---|
| [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) | How the app is put together |
| [docs/BUILDING.md](docs/BUILDING.md) | Toolchain, commands, tests |
| [docs/PACKAGING.md](docs/PACKAGING.md) | deb, Arch, Windows, AppImage |
| [docs/RELEASING.md](docs/RELEASING.md) | Cutting a release and uploading assets |
| [docs/PRIVACY.md](docs/PRIVACY.md) | What is stored and what leaves the device |
| [docs/SECURITY.md](docs/SECURITY.md) | Reporting vulnerabilities, hardening notes |
| [docs/FAQ.md](docs/FAQ.md) | Data location, backups, password loss |
| [docs/proposal-stability-security-ux.md](docs/proposal-stability-security-ux.md) | Hardening backlog and its status |

## Licence and attribution

Tryphonius is free software under the **GNU Affero General Public License v3**; see
[LICENSE.md](LICENSE.md). It is a modified build of
[Briar Desktop](https://code.briarproject.org/briar/briar-desktop), © The Briar Project,
which remains visible in the source headers and in the about screen. The Briar protocol
libraries (`bramble-*`, `briar-core`) are used unmodified as a git submodule.

“Briar” is a trademark of the Briar Project; this build uses its own name and artwork and
is not published or supported by the Briar Project. The names of the Mailbox app and of
the Briar network are used only to describe compatibility.
