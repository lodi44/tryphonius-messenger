# Packaging

All native packaging is done by the [pinpit](https://github.com/mobanisto/pinpit) Gradle
plugin, which runs `jlink` and `jpackage` on a JDK it downloads itself (currently Adoptium
17.0.14). The Arch package is a thin re-wrap of the same distributable.

## Artefact locations

| Artefact | Path |
|---|---|
| Distributable app dir | `briar-desktop/build/pinpit/binaries/main-default/linux/x64/distributableApp/Tryphonius/` |
| `.deb` | `dist/tryphonius-debian-13-x64-<version>.deb` (built from the pinpit bookworm template) |
| Arch package | `dist/tryphonius-<version>-1-x86_64.pkg.tar.zst` |
| Uber jar | `briar-desktop/build/pinpit/jars/` |

`dist/` is git-ignored; it is the staging area for release uploads.

## Debian

The product target is **Debian 13 (trixie)**; Ubuntu 24.04+ installs the same file. Build it
with the wrapper rather than the pinpit task directly:

```bash
./utils/create-deb-package.sh
```

The wrapper builds with the pinpit **bookworm** template, checks that every entry of the
package's `Depends:` line actually resolves on the build system, smoke-tests the packaged
launcher and copies the result into `dist/` under the name for the release it is meant for.

Bookworm is used for two reasons: pinpit 0.10.0 has no trixie template yet, and it is the
only template that produces a complete dependency line —

```
Depends: libc6, libexpat1, libnotify4, xdg-utils, zlib1g
```

The Ubuntu templates map most ldd hits away and end up with just `libnotify4, xdg-utils`,
which understates what the app needs. All five bookworm names still exist in trixie, so the
package installs there unchanged.

`./gradlew pinpitPackageDefaultDebUbuntuNobleX64` and the other `DebUbuntu*`/`DebDebian*`
targets still exist for one-off checks; they are not used for releases.

The package installs:

```
/opt/tryphonius/bin/Tryphonius          launcher (bundled runtime)
/opt/tryphonius/lib/…                   jars, runtime image, icon, desktop file
/usr/bin/tryphonius                     symlink, created in postinst
/usr/share/metainfo/app.tryphonius.desktop.metainfo.xml
```

`postinst`/`prerm` (`briar-desktop/src/packagingResources/linux/deb/`) register and remove
the desktop entry; they must stay in sync with `packageName`/`appName` in
`briar-desktop/build.gradle.kts`.

## Arch Linux

```bash
./gradlew briar-desktop:pinpitCreateDefaultDistributableLinuxX64
./utils/create-arch-package.sh
```

The script builds `.PKGINFO`, installs `/opt/tryphonius`, `/usr/bin/tryphonius`, the desktop
file, the icon, the AppStream metadata and both licence files, and compresses with
`zstd -19`. It stages on the same file system as the output (a 250 MB tree in a small
`/tmp` tmpfs is the usual failure mode).

Building with `makepkg` on Arch uses [`packaging/arch/PKGBUILD`](../packaging/arch/PKGBUILD);
it expects the checkout it lives in and needs `jdk17-openjdk`, `git`, `unzip`.

## Windows

```bash
./gradlew pinpitPackageDefaultMsiX64    # needs wine + the WiX toolset under wine
```

Icon `src/main/resources/images/tryphonius.ico`, installer bitmaps
`src/packagingResources/windows/{banner,dialog}.bmp`, AUMI `Tryphonius` (used by the toast
notifications), `upgradeUuid` kept stable so upgrades replace instead of stack.

## AppImage / tarball / uber jar

```bash
./gradlew pinpitPackageDefaultAppImageLinuxX64
./gradlew pinpitPackageDefaultDistributableTarGzLinuxArm64
./gradlew pinpitPackageDefaultUberJar
```

## Runtime modules

The distributed runtime is built by `jlink` with a hand-maintained module list in
`briar-desktop/build.gradle.kts`. A missing module only breaks the **packaged** app, never
`pinpitRun` (which uses the full JDK). Current list:

```
java.sql, java.naming, java.net.http, jdk.localedata
```

(`java.base`, `java.desktop`, `java.prefs`, `java.logging`, `java.xml`, `java.security.sasl`
and `jdk.crypto.ec` are pulled in automatically.)

## Checking a package without installing it

```bash
dpkg-deb -I dist/*.deb                      # control data
dpkg-deb -x dist/*.deb /tmp/debx && /tmp/debx/opt/tryphonius/bin/Tryphonius --version

mkdir /tmp/pk && tar --zstd -xf dist/*.pkg.tar.zst -C /tmp/pk
/tmp/pk/opt/tryphonius/bin/Tryphonius --version
```

`/tmp` is often mounted `noexec`; extract to your home directory if the launcher reports
"permission denied".
