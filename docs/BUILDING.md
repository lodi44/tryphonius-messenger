# Building and testing

## Requirements

| Tool | Version | Notes |
|---|---|---|
| JDK | 17 | Gradle runs the build with it; `pinpit` downloads its own JDK for packaging |
| Git | any | the `briar/` submodule must be checked out |
| Gradle | — | use the wrapper (`./gradlew`) |
| Internet | first build only | Maven Central, Google, Adoptium (JDK for packaging) |
| Debian tooling | `dpkg-deb`, `xz` | only for `.deb` builds |
| `zstd`, `tar` | any | only for the Arch package |

```bash
git clone --recurse-submodules https://github.com/lodi44/tryphonius-messenger.git
cd tryphonius-messenger
```

If the submodule is missing later: `git submodule update --init --recursive`.

## Local patches for the submodule

`briar/` tracks upstream and cannot be pushed to from here, so the few changes this project
needs in bramble are kept as patches in [`patches/`](../patches/README.md). Gradle applies
them to the submodule's working tree before it compiles `:bramble-api`/`:bramble-core`, so a
fresh clone (and CI) builds the same code that ships. Nothing to do by hand; if a patch no
longer applies, the build stops with an error naming the file instead of silently building
without it.

## Everyday commands

```bash
./gradlew pinpitRun                       # build and run
./gradlew pinpitRun --args="--debug --data-dir=/tmp/tryphonius"
./gradlew briar-desktop:check             # ktlint + unit tests (what CI runs)
./gradlew ktlintCheck                     # style only
./gradlew ktlintFormat                    # fix style
./gradlew briar-desktop:test --tests "*"  # unit tests only
```

The first build takes a few minutes (kapt/Dagger + Compose); afterwards incremental builds
are seconds.

## What the tests are

`briar-desktop/src/test/kotlin` contains two kinds of code:

* **Unit tests** (`kotlin.test` + TestNG) — these run in `check`. They cover the security
  and stability primitives: `UrlPolicyTest`, `BlogHtmlTest`, `CrashHandlerTest`,
  `LogUtilsTest`, `BriarExecutorsImplTest`, `VersionTest`, `UnencryptedSettingsImplTest`.
* **Integration harnesses** — files with a `main()` such as `TestStartupWithAccount`,
  `TestWithTwoConnectedTemporaryAccounts`, `TestScreenshot`. They create temporary accounts
  in throw-away data directories and drive the real app; run them from the IDE or with
  `./gradlew briar-desktop:test --tests "*TestStartupWithAccount*"`-style filters, or
  directly via their main function. They need a display.

## Building the native packages

```bash
# Linux app image + .deb for Ubuntu 24.04 (use the matching task for other bases)
./gradlew pinpitPackageDefaultDebUbuntuNobleX64

# Arch Linux package from the distributable
./utils/create-arch-package.sh

# Everything pinpit knows how to build (needs wine for the MSI)
./gradlew pinpitPackageDefault
```

See [PACKAGING.md](PACKAGING.md) for artefact locations and cross-building notes.

## Troubleshooting

**`Unresolved reference 'BuildData'` after changing the package name** — the generated
sources are stale:
```bash
rm -rf briar-desktop/build/generatedBuildData && ./gradlew briar-desktop:compileKotlin
```

**`NoClassDefFoundError` in a packaged build but not from Gradle** — the jlink runtime is
missing a JDK module. Add it to `modules(...)` in `briar-desktop/build.gradle.kts`
(`java.desktop`, `java.sql` and `java.naming` are already there; `java.net.http` was added
for the update check).

**App starts but shows no window on a remote machine** — a display is required; use
`xvfb-run` for headless smoke tests.

**Tests pick up odd preferences** — `UnencryptedSettingsImplTest` touches the real
`java.util.prefs` node and restores it afterwards; on Linux it lives in
`~/.java/.userPrefs/app/tryphonius/desktop/settings/prefs.xml`.

**Want a clean slate** — run with `--data-dir=$(mktemp -d)`.
