# Releasing

Version number lives in `briar-desktop/build.gradle.kts`:

```kotlin
val versionCode = "0.6.5"
```

`buildType` (`snapshot` by default) becomes the package suffix.

## 1. Prepare

```bash
# bump versionCode if needed, then
./gradlew briar-desktop:check                # must be green
git commit -am "Bump version to X.Y.Z"
git push origin main
```

## 2. Build the packages

```bash
./gradlew pinpitPackageDefaultDebUbuntuNobleX64
./utils/create-arch-package.sh
cp briar-desktop/build/pinpit/binaries/main-default/linux/x64/deb/tryphonius-*.deb dist/
sha256sum dist/*
```

`dist/` is ignored by git on purpose — the artefacts belong to the release, not to the
history (GitHub rejects files over 100 MB).

## 3. Update the release notes

`dist/RELEASE_NOTES-v<version>.md` contains the title, the package table with sizes and
checksums, the install commands and a change summary. Regenerate the checksums after every
rebuild.

## 4. Tag and publish

```bash
git tag -a vX.Y.Z -m "Tryphonius X.Y.Z"
git push origin vX.Y.Z
```

Then create the release and upload the assets with the API (work in progress: use
`utils/publish-release.sh`; it needs a fine-grained token with *Contents: Read and write*
for this repository, see the header of the script). Alternatively upload the two files in the
web UI under *Releases → Draft a new release* — the “Attach binaries” box is **below** the
description field, not on the releases overview.

## 5. Verify

```bash
curl -sL https://api.github.com/repos/lodi44/tryphonius-messenger/releases/latest \
  | jq -r '.assets[] | "\(.name) \(.size)"'
```

Download each asset once and compare with `sha256sum`.

## Checklist

- [ ] `briar-desktop:check` green
- [ ] packages rebuilt after the last code change (a `java.net.http`-style runtime module
      regression only shows up in the packaged build!)
- [ ] packaged binary started once and the login screen rendered
- [ ] checksums in the release notes updated
- [ ] tag pushed, assets uploaded, assets downloadable
