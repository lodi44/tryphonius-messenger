# Security

## Reporting a vulnerability

Write to **noone@nowhere.com** with a description and, if possible, a reproduction. Please
do not open a public issue for anything that could put users at risk. There is no bug
bounty, but reports are read and answered.

For vulnerabilities in the protocol itself, the upstream project is the right address:
<https://briarproject.org/security> — this build uses their libraries unchanged.

## Scope

In scope: the desktop application in this repository (UI, packaging, update check, link
handling, local data handling). Out of scope: the Briar protocol implementation in
`briar/` (report upstream) and anything requiring an already-compromised machine.

## Hardening that is already in place

| Area | Measure |
|---|---|
| External links | `utils/UrlPolicy` — only `http`/`https`/`mailto`, no user-info, length capped; enforced at the single choke point `DesktopUtils.browseLinkIfSupported`, and unsafe `href`s are dropped before they become clickable |
| Dependencies | `gradle/verification-metadata.xml` pins 368 components (658 artifacts) to their SHA-256, including the bundled Tor and lyrebird binaries. A replaced or corrupted artifact stops the build |
| Clipboard | handshake links are removed again after 60 seconds unless something else was copied in the meantime; the clipboard is read only when you press *paste*, never when a dialog opens |
| Password | the password leaves the UI state as soon as the database is unlocked; it is masked by default with an explicit show/hide toggle |
| Build lifetime | snapshot builds never expire; release builds warn 60 days before the end of their support window and afterwards show a permanent banner — never a lock-out |
| Connection state | Settings → Connections shows the live state of every transport and can restart Tor without restarting the app |
| Remote HTML | `blog/BlogHtml` — Jsoup safelist matching exactly what the renderer supports, 64 KiB cap, truncation marker |
| Local data | data directory 0700, log directory 0700, crash reports 0600, database encrypted |
| Uncaught errors | `CrashHandler` logs, writes an owner-only report and shows a dialog instead of dying silently; dialogs are rate-limited |
| Native backends | notification/sound failures (JNA, ObjC, .NET, audio) are caught and disable only that feature |
| Updates | opt-in, HTTPS only, no auto-download, unparseable version strings are ignored |
| Database access | one executor thread, explicit transactions, failures are propagated to the caller instead of hanging it |
| Packaging | runtime is a jlink image with an explicit module list; no auto-update channel that could overwrite a signed install |

## Known limitations

* There is no secure update channel yet: the app can tell you that a new version exists, but
  you download and install it yourself. Prefer the checksums published with each release.
* Local data is only as safe as your session: a running, unlocked app can be read by anyone
  who can already read your memory or your screen.
* The LAN transport is only as private as the network you are on.
* Release artefacts are not GPG-signed yet; verify the published SHA-256 values.

See also [PRIVACY.md](PRIVACY.md) and the hardening backlog in
[proposal-stability-security-ux.md](proposal-stability-security-ux.md).
