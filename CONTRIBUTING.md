# Contributing

Thanks for wanting to help. This is a small, opinionated code base; the rules below keep it
reviewable.

## Before you start

* Open an issue for anything larger than a bug fix, so we do not both build the same thing.
* Security-relevant findings: **do not** open a public issue, see [docs/SECURITY.md](docs/SECURITY.md).
* Behaviour questions belong in [docs/FAQ.md](docs/FAQ.md) first — the answer may already be
  there.

## Setup

```bash
git clone --recurse-submodules https://github.com/lodi44/tryphonius-messenger.git
cd tryphonius-messenger
./gradlew briar-desktop:check
./gradlew pinpitRun
```

See [docs/BUILDING.md](docs/BUILDING.md) for toolchain details.

## What a change has to satisfy

1. **`./gradlew briar-desktop:check` stays green** — ktlint and the unit tests. Run
   `./gradlew ktlintFormat` before committing.
2. **New security-relevant code gets a test.** URL handling, HTML processing, file handling,
   preference keys and threading helpers are covered; keep it that way.
3. **No new unencrypted settings.** If you truly need one, add it to
   `UnencryptedSettingsImplTest` and explain in the commit why it cannot identify a person or
   a conversation.
4. **No telemetry, no new network endpoints.** If a feature must talk to a server, it is
   opt-in and documented in [docs/PRIVACY.md](docs/PRIVACY.md).
5. **Translations** go into `briar-desktop/src/main/resources/strings/Tryphonius.properties`
   (source) and the `Tryphonius_<lang>.properties` files — see [TRANSLATION.md](TRANSLATION.md).
6. **Packaging changes**: rebuild the affected package, not just the app
   (`docs/PACKAGING.md`); runtime-module regressions only appear in packaged builds.

## Style

* Kotlin, 4 spaces, ktlint defaults (no wildcard imports, ASCII-only hard-coded strings are
  marked with `// NON-NLS`).
* One public type per file, named after the file.
* Comments explain *why*, not *what*; symptoms of past bugs are worth a sentence.
* Keep user-visible strings in the resource bundle, never inline.

## Commit messages

Short imperative subject, then a body explaining the reason and any user-visible consequence.
Reference the affected area (`updates:`, `blog:`, `packaging:`) when it helps.

## Code of conduct

Be decent to each other. Harassment or hostility is not welcome here — see
[code-of-conduct.md](code-of-conduct.md).
