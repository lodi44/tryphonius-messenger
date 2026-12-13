# FAQ

**Where is my data?**
`~/.tryphonius/desktop/` — one encrypted database plus `logs/`. Use `--data-dir` or
`TRYPHONIUS_DATA_DIR` to put it elsewhere.

**Can I move my account to another computer?**
Yes: close the app on both machines and copy the whole data directory. The password stays
the same; there is no export format and no server-side copy.

**I forgot my password.**
There is no reset. The database key is derived from your password and nothing else is stored
anywhere. At the login screen, “I have forgotten my password” deletes the account so you can
start over — contacts and messages are lost.

**Why can't I change my nickname?**
It is part of the signed identity that contacts verify. Changing it later is planned
upstream, not in this build.

**Why does adding a contact require being in the same room?**
Handshake links are exchanged out of band (in person, or through a channel you already
trust). There is no directory service that could be mined for users — that is the point.
Briar's trust model relies on this.

**Do I need to run Tor myself?**
No. A Tor binary is bundled (and Lyrebird for bridges); the app starts and stops it. If you
already run Tor, pass `--socks-port`/`--control-port` to avoid a conflict.

**Why is the connection indicator still “connecting”?**
Tor bootstrap takes a while on slow networks and is blocked in some countries. Check
`logs/tryphonius.log`, and consider a bridge/obfs4 transport in Settings → Connections when
it is available in your build.

**Notifications only say “3 new messages”?**
Message content is deliberately kept out of notification texts so that a lock screen does
not leak conversations.

**Does the app phone home?**
Only if you switch on “Check for Updates” in Settings → Actions; it requests one file from
`briarproject.org`. Otherwise nothing leaves the device except your encrypted messaging
traffic. There is no telemetry.

**Something crashed — what do I send?**
`~/.tryphonius/desktop/logs/crash-*.log` plus `tryphonius.log`. Both are text files with no
message content. The crash dialog has a “Copy details” button as well.

**Is this the official Briar app?**
No. Tryphonius is an independent build of the Briar Desktop code base with its own name,
artwork and packaging, and is not published or supported by the Briar Project.
