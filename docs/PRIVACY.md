# Privacy

Tryphonius is built so that there is no operator who could read, sell or hand over your
data. This page lists exactly what is stored and what leaves the device.

## What stays on your device

| Data | Where | Protection |
|---|---|---|
| Identity, contacts, messages, groups, forums, blogs | `<data-dir>/` database | encrypted with your password |
| Notification preferences | database | encrypted |
| Theme, language, UI scale, window geometry, update settings | `java.util.prefs` | **not** encrypted (needed before unlock), no personal data |
| Logs | `<data-dir>/logs/tryphonius.log` | file system permissions, owner-only directory |
| Crash reports | `<data-dir>/logs/crash-*.log` | same; contain stack traces, build and OS details |

Logs deliberately contain **no message content, no contact names and no onion addresses**.
They are never uploaded anywhere; there is no telemetry, no analytics and no crash
reporting service. If you report a bug, you decide what to attach.

## What leaves the device

| Destination | When | Content |
|---|---|---|
| Tor network | while the app runs | encrypted protocol traffic to your contacts |
| Local network (LAN transport) | while the app runs, same network | encrypted protocol traffic to your contacts |
| Mailbox server (optional) | only if you set one up | encrypted messages for offline delivery |
| `briarproject.org` | **only if you enable it** | one HTTPS request for the latest version number |

The update check is **off by default** (Settings → Actions). It sends no identifiers, only a
plain GET request, but it does reveal your IP address to that host — which is why it is
opt-in and why the switch explains this.

External links: nothing is loaded automatically. A link in a blog post is shown in a warning
dialog and only handed to the browser if you confirm, and only for `http`, `https` and
`mailto`.

## Deletion

Closing the app and deleting `<data-dir>` removes everything. Inside the app, “I have
forgotten my password” at the login screen deletes the account and its database.

## Changes

Anything that adds a network destination or a new unencrypted preference has to be described
here and in `UnencryptedSettingsImplTest`, which fails when a new key is added without
thinking about it.
