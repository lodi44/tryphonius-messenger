# Translations

The UI strings live in

```
briar-desktop/src/main/resources/strings/
├── Tryphonius.properties        ← source, English
├── Tryphonius_de.properties     ← German
└── … 34 more locales
```

They are plain Java `.properties` files (UTF-8, `\n` for line breaks). The app picks the file
matching the user's language; missing keys fall back to English, so a partial translation is
never broken — it is just partly English.

## Adding or fixing a translation

1. Copy `Tryphonius.properties` to `Tryphonius_<lang>.properties` if the language does not
   exist yet (use the ISO code, `_` plus region for variants, e.g. `pt_BR`).
2. Translate the values, **never the keys**. Keep `{0}`, `{1}` placeholders, the
   ICU plural syntax (see `expiration.banner.part1.nozero`) and `\n` escapes exactly as they
   are.
3. Non-ASCII text is fine — the files are read as UTF-8.
4. Do not translate the product name “Tryphonius”, the names of third-party apps (for example
   “Briar Mailbox”), or URLs.
5. Check your work:
   ```bash
   ./gradlew pinpitRun --args="--data-dir=$(mktemp -d)"
   # Settings → Display → Language, then restart
   ```
   Or force the locale for a run:
   ```bash
   GRADLE_OPTS="-Duser.language=fr -Duser.country=FR" ./gradlew pinpitRun
   ```

## Rules for developers

* Every user-visible string goes into the source bundle; inline literals are rejected in
  review. Mark unavoidable literals with `// NON-NLS` (ktlint marks hard-coded strings).
* When removing a key, remove it from all locales in the same commit.
* The product name appears inside sentences in all locales on purpose — it was replaced
  mechanically when the project was renamed. If a sentence reads awkwardly in your language,
  fixing the grammar is welcome.
* `UnencryptedSettings.Language` lists the available languages; a new locale must be added
  there as well.
