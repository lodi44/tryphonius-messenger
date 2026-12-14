# Bramble für morgen — Beschaffung und Leseplan

## 1. Wo Bramble liegt

Es gibt **kein eigenes Bramble-Repository**. Bramble ist Teil des Briar-Monorepos:

| | |
|---|---|
| Kanonisch | https://code.briarproject.org/briar/briar.git |
| GitHub-Spiegel (read-only, meist schneller) | https://github.com/briar/briar |
| Verzeichnisse | `bramble-api`, `bramble-core`, `bramble-java`, `bramble-android` |
| Unser Stand | `ea7c35afd`, Bramble 1.5.17 (liegt schon als Submodule in `briar/` des Projekts) |

Zusätzlich relevant (eigene Repos):

| Repo | Inhalt |
|---|---|
| `briar/onionwrapper` | torrc-Erzeugung, Cookie-Auth, `ADD_ONION` — das Stück, das arti überflüssig machen soll |
| `briar/briar-mailbox` | Mailbox-Protokoll (liegt im Monorepo als Untermodul) |
| `briar/socks-socket`, `briar/null-safety` | kleine Helfer, die bramble-core zieht |
| `briar/briar-desktop` | Upstream-Desktop (unsere Basis) |

## 2. Download

```bash
# Variante 1: vollständig, mit Untermodulen
git clone --recurse-submodules https://code.briarproject.org/briar/briar.git briar-upstream
cd briar-upstream && git checkout ea7c35afd        # exakt unser Stand

# Variante 2: nur was wir brauchen — so liegt briar-upstream/ hier (38 MB statt 214 MB).
# Schliesst nur die Android-Module aus; alles andere bleibt lesbar.
git clone --filter=blob:none --no-checkout https://code.briarproject.org/briar/briar.git briar-upstream
cd briar-upstream
git sparse-checkout set --no-cone '/*' '!/briar-android/' '!/bramble-android/'
git checkout ea7c35afd
git submodule update --init --recursive
git -C briar-mailbox sparse-checkout set --no-cone '/*' '!/mailbox-android/'
# Preis: alte Revisionen holen ihre Blobs bei Bedarf aus dem Netz (git log -p, git blame).

# Zusatzrepos
git clone https://code.briarproject.org/briar/onionwrapper.git
```

Build-Voraussetzungen für einen Testbau (nicht nötig, um zu lesen): JDK 17, das
Monorepo baut mit `./gradlew`, `briar-headless` zusätzlich mit
`./gradlew briar-headless:aarch64LinuxJar`.

## 3. Leseplan, in dieser Reihenfolge

### 3.1 Die Grenze: `briar-headless/`
Leitfrage: **Reicht diese API, um eine eigene UI zu bauen — und was fehlt?**

* `src/main/java/org/briarproject/briar/headless/` — welche Controller existieren (Kontakte, Nachrichten, Foren, Blogs)?
* Wie sind Authentifizierung, Portbindung und Host im HTTP-Server gelöst? (Für ein Desktop-Backend vermutlich ungeeignet → ersetzen durch Unix-Socket + Token.)
* Wie kommen Ereignisse heraus (WebSocket-Format, Reihenfolge, Wiederaufsetzen nach Verbindungsabbruch)?
* Anhänge: werden Binärdaten gestreamt oder als JSON kodiert? Gibt es Größenlimits?
* Was fehlt gegenüber der Desktop-UI: Gruppen, Blogs, Mailbox-Zustand, Tor-Zustand, Passwortwechsel, Backup?

### 3.2 Der Vertrag: `bramble-core/.../bramble/sync/`
Leitfrage: **Was genau müsste ein Rust-Kern nachbauen, um Briar-kompatibel zu sein?**

* Welche Nachrichten/Rahmen (BDf/BTP) gehen über die Leitung, welche Versionen?
* Wo steckt die Krypto (Handshake, Ratchet, Signaturen) und welche Testvektoren gibt es?
* Was ist zustandsbehaftet (Ausschlusslisten, Ford-Sets), was ist zustandslos?

### 3.3 Der Transport: `bramble-core/.../bramble/plugin/tor/TorPlugin.java` + `onionwrapper`
Leitfrage: **Was macht arti überflüssig, was fehlt arti dafür?**

* Was wird über den Control-Port gemacht: `ADD_ONION`, `SETCONF`, `TAKEOWNERSHIP`, Events? (Wir kennen den Großteil: siehe `docs/analysis/tor-teardown.md` im Projekt.)
* Onion-Service-Hosting in arti: Reifegrad 2026 prüfen — das ist der kritische Pfad, nicht die GUI.
* Pluggable Transports: obfs4 ja, snowflake/meek nein → Zensur-Umgehung wäre in Rust zunächst schwächer.

### 3.4 Die Android-Reste: `bramble-core/.../bramble/battery/`, `bramble-java/.../network/`
Leitfrage: **Wo steckt „mobil" im Kern, wo gehört es in eine Plattformschicht?**

* `BatteryManager` → immer `false` auf dem Desktop (war die Ursache unseres Padding-Bugs)
* `NetworkStatus.isWifi()` → auf dem Desktop hart `false`
* `wakeful` Executors/TaskScheduler → auf Linux sinnlos, auf Mobilgeräten auch (kein Wakelock-Konzept wie unter Android)
* JUL statt SLF4J, Dagger/kapt — Kandidaten für B (Entandroiden auf der JVM)

### 3.5 Die Mailbox: `briar-mailbox/`
Leitfrage: **Braucht ein Mailbox-Server zwingend Onion-Service-Hosting?**

* Welche Operationen bietet der Server (Anhängen/Abholen), wie authentifiziert er?
* Wie viele fremde Mailboxen fragt ein Client parallel ab, wie oft?

## 4. Offene Entscheidung, die alles andere bestimmt

**Bleibt Interoperabilität mit Briar Voraussetzung?**
* Ja → 3.2 (Sync/Krypto) ist der Aufwand, 3.1 ist der Hebel, 3.3 ist der Sicherheitsgewinn.
* Nein → alles wird einfacher und kleiner, aber die Briar-Kontakte sind weg. Produktentscheidung, keine technische.

## 5. Reihenfolge für die Umsetzung (Vorschlag)

1. ARM64 bauen (fast geschenkt: `pinpitPackageDefaultAppImageLinuxArm64` existiert, tor/lyrebird haben aarch64-Binaries, nur der arm64-`.deb`-Task fehlt).
2. Plattformschicht entandroiden (JVM, Wochen).
3. Grenze UI ↔ Kern über `briar-headless` schneiden (Unix-Socket, Token, kein TCP).
4. Erst dann: Rust-Kern gegen denselben Vertrag, mit dem JVM-Daemon als Referenz für Differentialtests.
