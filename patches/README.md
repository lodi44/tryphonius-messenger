# Local patches for the `briar/` submodule

`briar/` is a submodule pointing at `https://code.briarproject.org/briar/briar.git`, which
this project can read but not push to. Everything the desktop app needs to change in bramble
therefore travels as a patch file here, and Gradle applies it to the submodule's working tree
before `:bramble-api`/`:bramble-core` are compiled (see `applySubmodulePatches` in the root
`build.gradle.kts`). A fresh clone and CI both get the patched code without extra steps, and
the submodule commit recorded in git stays a plain upstream commit, so `dist/` archives and
the repository agree on what is inside the app.

Applying is idempotent: a tree that already contains the change is recognised with
`git apply --reverse --check` and left alone. If a patch stops applying — because the
submodule was updated — the build fails with the patch name instead of quietly building
without it.

## The patches

| File | What it changes | Why |
|---|---|---|
| `bramble-desktop-connection-padding.patch` | `TorPlugin`: connection padding is on for non-Android platforms, Android keeps the `wifi && charging` rule | `NetworkStatus.isWifi()` is hard-wired to `false` outside Android and the desktop `BatteryManager` never reports charging, so the old rule switched padding off permanently on every desktop. See `docs/analysis/tor-teardown.md`, finding F1. |

## Not a patch: the Android-only paths

`excludeSubmodulePaths` in the root `build.gradle.kts` keeps `briar-android`,
`bramble-android` and `briar-mailbox/mailbox-android` out of the checkout with
`git sparse-checkout`. That is a checkout setting, not a code change, so it is deliberately not
a patch file. A patch would have to be regenerated on every submodule bump; a sparse-checkout
exclusion survives the bump and only needs revisiting when upstream renames one of the paths.

## Adding a patch

```bash
cd briar                        # edit, test
git add -A -N
git diff > ../patches/<name>.patch
git reset                       # keep the working tree, drop the intent-to-add
cd .. && ./gradlew :bramble-core:compileJava   # Gradle then sees it as applied
```

Test the patch from a clean submodule before committing it:

```bash
git -C briar checkout -- . && ./gradlew :bramble-core:test
```

## Updating the submodule

A submodule bump invalidates every patch. After the bump, re-apply them by hand
(`git -C briar apply patches/*.patch`), fix what no longer applies, regenerate the patch
files, and delete the entries that upstream has taken over.
