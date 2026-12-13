# Code health: what is old, what is sloppy, what was left alone

This is the working list behind the "make it good, not weakened by friendly-looking
shortcuts" pass. It separates what was **fixed** from what is **deliberately still open**,
with the reason, so the list can be worked off instead of rediscovered.

## 1. Fixed in this pass

| Item | What was wrong | Fix |
|---|---|---|
| Bundled Tor | 0.4.8.22, two release series behind what the Briar project publishes; no fixes from 0.4.9.x | 0.4.9.15, artefacts pinned by SHA-256, verified against the app's own torrc (`docs/analysis/tor-teardown.md`) |
| `.deb` target | built and named as Ubuntu 24.04, with a `Depends:` line that had most ldd hits dropped (`libnotify4, xdg-utils`) | built from the Debian template (`libc6, libexpat1, libnotify4, xdg-utils, zlib1g`), named `tryphonius-debian-13-x64-*`, wrapped in `utils/create-deb-package.sh` which checks the dependencies resolve and smoke-tests the launcher |
| Avatar cache | unbounded `HashMap`, one entry per avatar ever displayed (with a TODO saying so) | 256-entry `LruCache` (`utils/LruCache.kt`, 5 tests) |
| Logging of user input | an invalid handshake link was logged verbatim in three places | only the length is logged |
| CI | red for reasons unrelated to the code: missing checksum for a Guava parent POM, and a tag assertion in `buildSrc` that a shallow clone cannot satisfy | checksum pinned, tags pushed, `fetch-depth: 0`, `GitTagsTest` skips on shallow/tagless checkouts |

## 2. Reviewed "convenience" features that carry risk — verdicts

Each of these exists because it is pleasant, and each of them is a place where a messenger
can quietly lose its point. They were checked one by one; none of them had to be removed.

| Surface | Behaviour | Verdict |
|---|---|---|
| Clipboard | handshake link is only read when the user presses *paste*; copied links are cleared after 60 s unless something else was written | fine, and the automatic read that upstream had is gone |
| Links in posts | every href goes through `UrlPolicy` (http/https/mailto only) behind a dialog that shows the full URL | fine |
| Notifications | only aggregate counts ("3 new messages"), never sender names or text | fine |
| Update check | opt-in, HTTPS only, no download, failure is silent | fine — the endpoint does not exist yet, so it is inert |
| Expiry | a warning banner, never a hard lock | fine |
| `--debug` | sets logging to ALL, including tor and broker chatter | acceptable: the log directory is `0700`; it is a local CLI flag |
| `TRYPHONIUS_DATA_DIR` | relocates the data directory | acceptable: an attacker who can set the environment of the user's session already has the session |
| Tor control port | fixed port `59051`, loopback only, cookie auth | fine; ports are documented, address is loopback |
| Attachment drop | only png/jpg/jpeg, and the file is really decoded before it is shown | fine |
| Avatar/blog images | decoded through briar-core, size limits come from the core constants | fine |

## 3. Still open — outdated, with the cost of leaving it

| Component | Now | Available | Risk if left | Why not now |
|---|---|---|---|---|
| Compose Multiplatform | 1.7.3 | 1.13.0 | deprecated APIs (`painterResource`), missing upstream fixes | large API churn across ~200 files; needs its own branch and a full visual pass |
| Gradle | 7.6.4 | 9.9.4 | build runs on a version that is out of support; deprecation warnings already appear | kapt (Dagger) and pinpit need to be validated on 8.x first; do 7.6 → 8.x → 9.x in steps |
| Kotlin | 2.1.10 | 2.5.0 | compiler fixes, less kapt friction | follows Gradle/kapt; kapt is already "alpha" on Kotlin 2 |
| ktlint | 0.41.0 engine, 10.1.0 plugin | 1.x | rules from 2021 catch less; style drift | upgrading surfaces hundreds of violations at once — own commit, not mixed with behaviour |
| kotlinx-coroutines-swing | 1.6.4 | 1.11.0 | older dispatcher/scheduler behaviour | small win, needs a UI smoke test; bundle with the Compose upgrade |
| jsoup | 1.15.3 | 1.21.x | parser fixes only; the sanitiser is already ours | pins in root build; bump together with the Compose/Kotlin jump |
| `pinpit` | 0.10.0 | 0.10.0 (latest) | no Debian trixie template | worked around in `create-deb-package.sh`; revisit when upstream adds trixie |
| kapt for Dagger | — | KSP | slower builds, alpha status on Kotlin 2 | requires the Dagger/KSP migration across all modules |

## 4. Still open — code smells that are worth a ticket, not a hotfix

| Where | What | Consequence |
|---|---|---|
| `contact/add/remote/AddContactDialog.kt:125-131` | errors are serialised by class `simpleName!!` and rebuilt from a string whitelist | an added error type silently falls out of the dialog; `!!` on `simpleName` is a latent crash |
| `contact/add/remote/AddContactViewModel.kt:144` | upstream TODO: "improve warnings about potential attacks" when adding a contact | the add-contact flow does not warn about re-used keys/aliases; this is the one place where a *friendly* dialog hides a real attack surface |
| `conversation/ConversationViewModel.kt:182` | attachment is added outside a transaction ("no transactional version yet") | a crash between the two calls can leave an orphaned attachment |
| `threadedgroup/conversation/ThreadItem.kt:28` | mutable state in an item that is otherwise immutable | recomposition bombs in long threaded conversations |
| `settings/SettingsScreen.kt:36` | entire category UI commented out with a TODO | dead code that still compiles |
| `ui/BriarUi.kt:194` | `painterResource` is deprecated | goes away with the Compose upgrade |
| `notification/*` | `toast4j`/`jfa`/`libnotify` are three different native backends with a failsafe wrapper | the wrapper is good, but each backend is a separate unmaintained dependency |

## 5. How to keep this from rotting

`./gradlew :briar-desktop:dependencyUpdates` lists what is behind; `./gradlew
briar-desktop:check` (which CI runs) keeps behaviour honest. A monthly pass that regenerates
the dependency report and diffs it against section 3 is enough to keep this page true.
