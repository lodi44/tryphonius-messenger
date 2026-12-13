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

Pushing the tag is enough: the `release` job in `.github/workflows/ci.yml` rebuilds both
packages on a clean checkout, smoke-tests the launcher, and either creates the release with
`docs/releases/vX.Y.Z.md` as its description or replaces the assets of an existing one. It
fails early when the tag does not match `versionCode` in `briar-desktop/build.gradle.kts`.

To re-run it without a new tag (for example after editing the notes):
*Actions → CI → Run workflow → release_tag: vX.Y.Z*.

`utils/publish-release.sh` still exists for publishing from a local machine (it needs a
fine-grained token with *Contents: Read and write*, see the header of the script) and as a
fallback if the workflow cannot run.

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
