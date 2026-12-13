# Teardown: what the Tryphonius Tor stack actually is

Scope: the transport layer Tryphonius inherits from bramble — the Tor wrapper
(`org.briarproject:onionwrapper-*` 0.1.4), the control client (`jtorctl` 0.5), and the two
native binaries that ship with the app (`tor-linux` 0.4.8.22, `lyrebird-linux` 0.6.2).
Question answered: *what is handed to Tor, what can reach the control port, and is any of it
modified for this project?*

This closes the open question behind proposal items **B5** (Tor/config posture) and
**SEC5** (control port), and it produced three actionable findings (§6).

---

## 1. Method

| Layer | How it was read | Artifact |
|---|---|---|
| Tor config generation | CFR + Procyon over `onionwrapper-core/java` 0.1.4 bytecode | `AbstractTorWrapper#getConfigInputStream`, `#start` |
| Control protocol | Procyon over `jtorctl` 0.5 | `TorControlConnection#authenticate`, `#addOnion` |
| Bridge source | Procyon + jar resource listing | `CircumventionProviderImpl`, `bridges-*` resources |
| tor binary | Ghidra 12.3 headless (auto-analysis, 22 267 functions), `readelf`, live run | `tor-linux-0.4.8.22/x86_64/tor` |
| lyrebird binary | Go buildinfo (`go version -m` layout in `.rodata`), `readelf` | `lyrebird-linux-0.6.2/x86_64/lyrebird` |
| Real runtime state | a normal app start against a throwaway data directory | `~/.tryphonius/desktop/tor/**` |
| Control-port behaviour | scripted control session against a local tor started with the app's own torrc | §4.1 |

The Ghidra script used is `utils/re/Teardown.java` (identity, memory map, imports, string
hits); the reproducer commands are in §7.

## 2. Provenance

| Artifact | Size | SHA-256 | Notes |
|---|---|---|---|
| `tor` (x86_64) | — | jar `tor-linux-0.4.9.15.jar` sha256 `9d9c3043efa8518e5d3a728eca1a12add59a74f29c71b0bcbd39ddcd1dce0156` (pinned in `gradle/verification-metadata.xml`) | `Tor 0.4.9.15 (git-4d8efff53a86670b)` |
| `lyrebird` (x86_64) | 16 396 440 B | `3aac028b8861a39dbb23cbe523a8c04d89c06c607a1f44f85ff2c458407ad254` | `lyrebird 0.6.2`, Go module `gitlab.torproject.org/tpo/anti-censorship/pluggable-transports/lyrebird/cmd/lyrebird` |
| `onionwrapper-core/java` | — | — | 0.1.4, the component that writes the torrc |
| `jtorctl` | — | — | 0.5 |

**Both binaries are unmodified upstream builds.** The Ghidra string pass over the whole tor
image finds `0.4.8.22` twice (version string, banner) and **zero** hits for `briar`,
`Briar`, `tryphonius`. lyrebird still carries its upstream Go module path and version
`(devel)`; no project-specific transport was added.

Runtime stack of the tor build: Libevent 2.1.13-stable, OpenSSL 3.5.9, Zlib 1.3.2,
glibc 2.41, GCC 12.2.0, `Liblzma N/A`, `Libzstd N/A`. It negotiates post-quantum hybrid TLS
groups (`X25519MLKEM768`, `SecP256r1MLKEM768`, `P-256`) — i.e. it is a current Tor 0.4.8.x,
not an old one. lyrebird contains `obfs4`, `meek_lite`, `snowflake` (+ `webrtc`/pion,
`amp`); `conjure` is not present.

## 3. What is handed to Tor

`AbstractTorWrapper#getConfigInputStream` builds the config as a string and writes it to
`<data>/tor/torrc`. As observed from a real run:

```
ControlPort 59051
CookieAuthentication 1
DataDirectory /…/tor/.tor
DisableNetwork 1
SafeSocks 1
SocksPort 59050
GeoIPFile
GeoIPv6File
ConnectionPadding 0
ClientTransportPlugin obfs4 exec …/tor/lyrebird
ClientTransportPlugin meek_lite exec …/tor/lyrebird
ClientTransportPlugin snowflake exec …/tor/lyrebird
```

Observations:

* `DisableNetwork 1` at start-up: tor comes up with **no** non-control network activity and
  is only switched on through the control port, by policy (user setting, connectivity,
  battery/mobile rules) — see `TorPlugin#updateConnectionStatus`.
* Ports are **59050 (SOCKS) / 59051 (control)**, not the Tor defaults 9050/9051
  (`TorConstants.DEFAULT_SOCKS_PORT`/`DEFAULT_CONTROL_PORT`; overridable via
  `--socks-port`/`--control-port`). Both listeners bind **127.0.0.1 only** — confirmed live
  with `ss -tlnp` while the app ran.
* `GeoIPFile`/`GeoIPv6File` are set empty on purpose: no GeoIP database is shipped, so tor
  does not map relays to countries.
* `SafeLogging` is not written, so the tor default applies — verified at runtime:
  `GETCONF SafeLogging` answers `SafeLogging=1`.
* No `Log`, `RunAsDaemon`, `SocksPolicy`, `HiddenServiceDir` or `ControlPort*Readable`
  directive: tor logs to the inherited stdout, and the control/cookie files stay
  owner-only.

## 4. Control channel

* `CookieAuthentication 1`; the app deletes a stale `.tor/control_auth_cookie`, waits for
  tor to write a 32-byte cookie, then authenticates with `AUTHENTICATE <hex>` — plain
  **COOKIE** auth over loopback, no password, no `SAFECOOKIE`. Given the cookie is `0600`
  inside a `0700` directory, a same-user process is the only one that can use it.
* tor is started with `-f torrc __OwningControllerProcess <pid>`, then `TAKEOWNERSHIP` is
  sent and the owner-process setting is reset: **tor dies with the app** via the control
  connection, not via a pid watch.
* Hidden service: `ADD_ONION NEW:ED25519-V3` (or a stored key) with
  `Port 80 → 127.0.0.1:<local>`. The returned private key is kept by bramble in its
  encrypted database (`TorRendezvousCrypto`); **no hidden-service key material is written
  into the tor directory**.
* Bridges are applied at runtime with `setConf("UseBridges 1", "Bridge …")`, network
  enable/disable with `setConf("DisableNetwork 0|1")`, IPv6 preference with
  `ClientUseIPv4`/`ClientUseIPv6`.

### 4.1 What a control session actually does (verified, not inferred)

A local tor was started with the app's own torrc and driven over the control port:

```
SETCONF UseBridges=1 Bridge="obfs4 192.0.2.55:443 AAA… cert=SECRETCERTVALUE iat-mode=0"
  -> 250 OK
GETCONF UseBridges Bridge
  -> UseBridges=1, Bridge=obfs4 192.0.2.55:443 … cert=SECRETCERTVALUE …
tor stdout: [notice] Switching to guard context "bridges" (was using "default")
```

Two results worth recording:

* The combined `UseBridges`+`Bridge` write is accepted as a single transaction; sending
  `UseBridges=1` alone is rejected (`you must specify at least one bridge`), which is exactly
  why the wrapper always sends both together.
* **Neither the bridge address nor the certificate ever appears in tor's output**, and the
  only log line about bridges is the guard-context switch. A user sending a log excerpt does
  not leak their bridges; the `torrc` file is the only place they exist on disk.

## 5. Circumvention data

Bridge lines are **baked into the jar**, not fetched: resources `bridges-<type>-<country>`
with type letters `d` (default obfs4), `n` (non-default obfs4), `v` (vanilla), `m` (meek),
`s` (snowflake) and country codes `zz` (fallback), `cn`, `ir`, `ru`, `tm`. Shipped counts
for the fallback set: 7 / 9 / 4 / 1 / 2 lines.

The country code is **not** obtained from the network or a geolocation service — the desktop
`JavaLocationUtils` returns `Locale.getDefault().getCountry()`. Nothing leaves the machine
to decide which bridges to use.

Consequence worth knowing: every copy of the app carries the same public bridge lines, so
they are enumerable and blockable. That is an upstream design limit, not a bug introduced
here.

## 6. Findings

**F1 — Connection padding is permanently off on desktop (privacy) — FIXED.**
Status: fixed by `patches/bramble-desktop-connection-padding.patch`, which turns padding on
for every non-Android platform (Android keeps its battery rule) and is applied to the
submodule by Gradle before it compiles.
The torrc starts with `ConnectionPadding 0`; `TorPlugin` only turns padding on when
`wifi && charging`. On desktop `BatteryManager.isCharging()` is hard-wired to `false`
(`DefaultBatteryManagerModule` returns `() -> false`), so padding is *never* enabled —
a mobile battery rule applied to a machine that is usually on mains power. Fix: enable
padding on desktop (or make it a setting) and keep the mobile rule for Android. The
condition lives in `bramble-core` (`TorPlugin#updateConnectionStatus`), so this needs a
small patch in the submodule, not in `briar-desktop`.

**F2 — Config files are world-readable (defense in depth, minor).**
`torrc` and `done` are created `0664`, the extracted `tor`/`lyrebird` binaries `0764`, the
`tor/` directory `0775`. Today this is contained by the data directory being `0700`, but a
future relocation of the data directory would expose the bridge/port layout. Fix: write
`torrc`/`done` with `0600` and make the `tor/` directory `0700`.

**F3 — Control port is fixed but not a password risk.**
`CookieAuthentication 1` with the cookie outside the app's control is not an option, so the
residual risk is a same-user process (which could read the cookie file anyway). Randomising
the port per install buys little; documenting it and logging the chosen ports at INFO does
(also requested by proposal B5/C1).

**F4 — Crash reports still called themselves "Briar Desktop".**
The standalone rebrand missed `CrashHandler.describe`. Fixed in this change; it was visible
in `~/.tryphonius/desktop/logs/crash-*.log`.

**F5 — Tor's own log lines do not reach the log file.**
`onionwrapper` logs through `java.util.logging`; the bridge to SLF4J is installed, but tor's
stdout is consumed by `waitForTorToStart` and only the first line is logged, so phrases like
"Opening Control listener on 127.0.0.1:59051" never appear in `tryphonius.log`. For
support triage that is exactly the line one wants. Fix (small): log the remaining stdout
lines at DEBUG and keep the listener line at INFO. The consumption happens in
`onionwrapper` (`AbstractTorWrapper#waitForTorToStart`), i.e. it needs a fork of that
artifact or a local copy of the wrapper class to change.

## 7. Reproducing

```bash
# versions and hardening
./tor --version; readelf -hW tor; readelf -lW tor | grep -E 'GNU_RELRO|GNU_STACK'
ss -tlnp | grep -E ':5905[0-9]'            # while the app runs

# config as actually generated
cat ~/.tryphonius/desktop/tor/torrc
ls -l ~/.tryphonius/desktop/tor ~/.tryphonius/desktop/tor/.tor

# static pass over the desktop module's own copies of these jars
procyon -o out org/briarproject/onionwrapper/AbstractTorWrapper.class

# Ghidra pass (headless), see utils/re/Teardown.java
analyzeHeadless <projdir> Teardown -import tor \
  -scriptPath utils/re -postScript Teardown.java '0\.4\.8\.[0-9]+' 'briar|Briar|tryphonius'
```

Ghidra's decompiler and the GNU demangler are working (the native `decompile` and
`demangler_gnu_v2_41` binaries needed the execute bit, which the local install was missing —
`demangler_gnu_v2_24` is still not executable, which only affects symbols from very old
compilers). Decompilation was used for the control-port and config paths above; the tor
internals were not audited line by line, and provenance rests on strings, imports and build
metadata rather than on a bit-for-bit comparison with an official build.
