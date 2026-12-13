# Arch Linux packaging

Two ways to get a `tryphonius` package:

## 1. Repack the pinpit distributable (fast, no build toolchain needed)

`utils/create-arch-package.sh` takes the Linux distributable that pinpit produces and
wraps it into a normal Arch package (`.pkg.tar.zst`):

```bash
./gradlew briar-desktop:pinpitCreateDefaultDistributableLinuxX64
./utils/create-arch-package.sh
# -> dist/tryphonius-0.6.5-1-x86_64.pkg.tar.zst

sudo pacman -U dist/tryphonius-0.6.5-1-x86_64.pkg.tar.zst
```

The package installs `/opt/tryphonius` (app + bundled Java runtime), `/usr/bin/tryphonius`,
a desktop entry, the icon and the AppStream metadata.

## 2. Build from source on Arch (`makepkg`)

[`PKGBUILD`](PKGBUILD) builds the distributable with Gradle and packages it. It currently
builds from the checkout it lives in (`$startdir/../..`), which is what you want when you
have the tree locally:

```bash
cd packaging/arch
makepkg -s          # needs jdk17-openjdk, git, unzip, base-devel
sudo pacman -U tryphonius-0.6.5-1-x86_64.pkg.tar.zst
```

Once the fork is published, replace `_src` in the `PKGBUILD` with a real `source=()`
entry pointing at its git repository, so the package is reproducible from an URL.

## Notes

* The app ships its own jlink'd Java runtime, so there is no `java-runtime` dependency;
  `gtk3` is needed for AWT/Swing dialogs, `libnotify` for notifications.
* `options=('!strip')` is intentional: the bundled JVM modules and the jpackage launcher
  must not be modified after the fact.
* Signing (`makepkg --sign`) works as usual, but requires a GPG key in `packager`/`validpgpkeys`.
