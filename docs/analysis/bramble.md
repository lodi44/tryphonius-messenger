# Bramble-Analyse — was der Code wirklich sagt

Stand: der `briar/`-Submodul-Checkout @ `ea7c35afd` (Bramble 1.5.17, Tag `release-1.5.17`).
Gelesen wurde Quelltext, nicht Doku. Die Leitfragen sind die aus
[`notes/bramble-leseplan.md`](../../notes/bramble-leseplan.md). Wo die Antwort die Annahme des
Leseplans widerlegt, steht das ausdrücklich da.

---

## 0. Bestandsaufnahme in Zahlen

| Modul | Dateien | Zeilen | Rolle |
|---|---|---|---|
| `bramble-api` | 312 | 14 179 | Interfaces, Konstanten, Protokolltypen |
| `bramble-core` | 462 | 69 981 | Transport, Sync, DB, Plugin-Framework — **der eigentliche Kern** |
| `bramble-java` | 30 | 2 562 | Desktop-Implementierungen (Netz, Wake-Konzept, Tor-Factories) |
| `bramble-android` | 32 | 2 760 | Android-Implementierungen derselben Schnitte |
| `briar-core` | 224 | 43 013 | Anwendungsschicht (Chat, Foren, Blogs, Gruppen, Introductions) |
| `briar-headless` | 43 | 3 419 | REST/WS-Grenze |
| `briar-mailbox` | 182 | 14 694 | Mailbox-Server (separates Repo, hier als Untermodul) |

**Wer einen Rust-Kern „Briar-kompatibel" nachbauen will, redet über ~113k LOC**
(`bramble-core` + `briar-core`), nicht über ~2,5k LOC `bramble-java`. Die Desktop-Schicht ist
erstaunlich dünn — sie ist nur die Stelle, an der die Plattformunterschiede sitzen.

Testdateien: `bramble-core` 163, `briar-core` 61, `briar-headless` 11, `bramble-java` 3.
Veröffentlichte Interop-Testvektoren gibt es **nicht** — nur eigene Unit-/Integrationstests.
Ein Nachbau lässt sich deshalb nur differentiell gegen den JVM-Daemon prüfen (wie im Leseplan
vorgeschlagen), nicht gegen einen Vektorsatz.

### Zwei Befunde, die beim Prüfen auffielen (beide inzwischen erledigt)

1. **Die Clone-Anleitung war falsch — behoben.** Der Leseplan beschrieb eine „Variante 2", die
   nach `briar-sparse/` klonte und dort nur vier Module auscheckte; das Verzeichnis gab es nie,
   die Modulliste ließ `briar-core` aus. Ein solcher partieller Clone (38 MB statt 214 MB)
   schließt heute ausschließlich die Android-Module aus; für den Build erledigt das
   `excludeSubmodulePaths` von selbst (siehe `README.md`).
2. **Der Padding-Patch liegt nicht im Monorepo — absichtlich.** `02-tor-teardown.md` (§6, F1)
   verweist auf `patches/bramble-desktop-connection-padding.patch`. In
   `briar-upstream/patches/` liegen nur die *Monorepo-eigenen* Patches für Fremdlibs
   (`bluecove`, `jssc`); das ist ein anderer `patches/`-Ordner mit anderem Zweck. Der
   Tryphonius-Patch liegt im Desktop-Repo unter `patches/` und wird von `build.gradle.kts`
   (`applySubmodulePatches`, idempotent über `git apply --reverse --check`) auf das Submodul
   angewandt. **Verifiziert:** Patch-Datei vorhanden, Submodul-Arbeitsbaum zeigt
   `M TorPlugin.java` + `TorPluginTest.java`, und `TorPlugin.java:495` enthält
   `return !isAndroid || (wifi && charging)`. F1 ist also behoben — nur eben nicht in diesem
   Arbeitspaket, weil dessen `patches/`-Ordner ein anderer ist.

---

## 1. Die Grenze: `briar-headless/`

**Antwort auf „reicht diese API für eine eigene UI?" — Nein, nicht für eine Desktop-UI.**

Was existiert (Routen in `Router.kt`):

| Bereich | Endpunkte |
|---|---|
| Kontakte | `GET /contacts`, `GET /contacts/add/link`, `GET/POST/DELETE /contacts/add/pending`, `DELETE /contacts/{id}`, `PUT /contacts/{id}/alias` |
| Nachrichten | `GET/POST /messages/{id}`, `POST /messages/{id}/read`, `DELETE /messages/{id}/all` |
| Foren | `GET/POST /forums` |
| Blogs | `GET/POST /blogs/posts` (nur Posts) |
| Events | WebSocket `/v1/ws` |

Was fehlt gegenüber der Desktop-/Android-UI:

- **Private/Threaded Groups** — gar kein Controller, obwohl `briar-core` sie hat.
- **Introductions** — der Event-Typ `IntroductionRequest/Response` wird in `OutputEvent.kt`
  noch abgebildet, aber es gibt keinen Weg, eine Introduction zu *starten*.
- **Foren/Blogs nur halb**: Foren können nur angelegt/gelistet werden (keine Threads, keine
  Posts); Blogs nur Post-Liste + Post-Erstellen (keine Kommentare, Reaktionen, Abos).
- **Anhänge: keine.** Nachrichten sind reiner Text (`MAX_PRIVATE_MESSAGE_TEXT_LENGTH`), es gibt
  weder Binär-Streaming noch JSON-Base64-Feld noch Größenlimit-Pfad. Das ist eine echte Lücke,
  nicht nur ein fehlender Endpunkt.
- **Mailbox**: kein Status, kein Setup/Pairing, keine Wipe-Operation — obwohl `briar-core` und
  `bramble-core` den Mailbox-Client vollständig mitbringen.
- **Tor-Zustand, Settings, Account/Passwortwechsel, Backup/Restore**: nichts.

Zu den im Leseplan offenen technischen Fragen:

- **Auth/Portbindung**: Bearer-Token, 32 Byte base64 aus `SecureRandom`, Datei `<data>/auth_token`
  (Datenverzeichnis `0700`). Aber `app.start(port)` bindet an **alle Interfaces**, nicht an
  Loopback. Für ein Desktop-Backend ist das der Punkt, an dem man ersetzt (Unix-Socket + Token),
  nicht der Token selbst. Die Vermutung des Leseplans stimmt.
- **WebSocket-Auth** läuft über die erste Klartext-Nachricht (der Token als String), nicht über
  den `Authorization`-Header — der AccessManager lässt `/v1/ws` bewusst durch. Nachrichten die
  nicht dem Token entsprechen, schließen die Verbindung mit `1008`.
- **Events**: kein Sequenzzähler, kein Resume. Nach einem Abbruch muss der Client per REST neu
  synchronisieren. `WebSocketControllerImpl` serialisiert pro Session über den `IoExecutor`;
  eine Reihenfolgegarantie über Sessions hinweg gibt es nicht.
- **Anhänge/Größenlimits**: siehe oben — es gibt keinen Binärpfad.

**Fazit:** `briar-headless` ist ein brauchbarer *Prototyp* einer UI-Grenze, aber es ist eine
Teilmenge (Chat + Kontakte + halbe Foren/Blogs). Als Desktop-Backend müsste man die fehlenden
Controller ergänzen **und** den Transport (Loopback/Unix-Socket, kein 0.0.0.0) ersetzen.

---

## 2. Der Vertrag: was ein Rust-Kern nachbauen müsste

Über die Leitung liegen **zwei** geschichtete Protokolle plus ein drittes für die Paarung.

### 2.1 Transport (BTP) — `TransportConstants.PROTOCOL_VERSION = 4`

- Frame max. 1024 Byte (`MAX_FRAME_LENGTH`); Header = 4 Byte Plaintext + 16 Byte MAC.
  Header-Format: `uint16 payloadLength | uint16 paddingLength`, Final-Bit `0x80` im ersten Byte
  von payloadLength.
- Verschlüsselung: **XSalsa20 + Poly1305** (`XSalsa20Poly1305AuthenticatedCipher`), explizit als
  NaCl `crypto_secretbox` dokumentiert. Nonce 24 Byte = `uint64 frameNumber` (Header-Frames mit
  `0x80` im ersten Byte) + Null-Padding.
- Stream-Header: 2 + 8 + 32 Byte Plaintext (`STREAM_HEADER_PLAINTEXT_LENGTH`), 24-Byte-Nonce.
- Pro Richtung getrennte Schlüssel: `ALICE_TAG_LABEL`/`BOB_TAG_LABEL`,
  `ALICE_HEADER_LABEL`/`BOB_HEADER_LABEL`, Rotation über `ROTATE_LABEL`, dazu getrennte
  Handshake-Tag/Header-Labels. Reordering-Window 32, max. Clock-Differenz 24 h.

### 2.2 Sync — `SyncConstants.PROTOCOL_VERSION = 0`, `SUPPORTED_VERSIONS = {0}`

Record-Typen (`sync/RecordTypes`): `ACK=0, MESSAGE=1, OFFER=2, REQUEST=3, VERSIONS=4, PRIORITY=5`.
Message = 32-Byte-`UniqueId` + 8 Byte Timestamp + Body, Body max. 32 KiB
(`MAX_MESSAGE_LENGTH = 40 + 32768`). `MAX_MESSAGE_IDS = MAX_RECORD_PAYLOAD_BYTES / 32`.
Sessions: `DuplexOutgoingSession`, `SimplexOutgoingSession`, `EagerSimplexOutgoingSession`,
`MailboxOutgoingSession` — vier Varianten desselben Vertrags, u. a. für Mailbox-Transport.

### 2.3 Paarung (BQP, QR-Code) — `KeyAgreementConstants.PROTOCOL_VERSION = 4`

Record-Typen `KEY=0, CONFIRM=1, ABORT=2`. Klassischer Curve25519-ECDH + Commitment/Confirm,
Payload als BDF.

### 2.4 Kryptografie-Bausteine

| Zweck | Algorithmus | Bibliothek im JVM-Code |
|---|---|---|
| Schlüsselaustausch | Curve25519 | `org.whispersystems:curve25519-java:0.5.0` |
| Signaturen | Ed25519 | `net.i2p.crypto:eddsa:0.2.0` |
| Symmetrisch | XSalsa20-Poly1305 | BouncyCastle 1.82 |
| Passwort-KDF | Scrypt | `ScryptKdf.java` |
| Zufall | `/dev/urandom` via `UnixSecureRandomProvider` | — |

**Das ist die gute Nachricht für Rust:** keine Eigenbau-Primitive. Jeder dieser Bausteine hat
eine reife Rust-Entsprechung (`crypto_box`/libsodium für XSalsa20Poly1305, `curve25519-dalek`,
`ed25519-dalek`, `scrypt`). Der Aufwand liegt im *Protokollzustand*, nicht in der Kryptografie.

### 2.5 Zustandsbehaftet vs. zustandslos

- **Zustandslos**: Frame-Aufbau, Nonce-Bildung, Record-Kodierung (BDF).
- **Zustandsbehaftet**: Ausschluss-/Status-Tabellen (`statuses` je contact+group), `offers`,
  `messageDependencies`, `outgoingKeys`/`incomingKeys` (Schlüsselrotation), Reordering-Window,
  Versioning (`ClientVersioningManagerImpl`). Genau diese Tabellen definieren, was „Briar-kompatibel"
  im Betrieb bedeutet — ein frischer Rust-Kern, der nur Frames spricht, ist nicht kompatibel.

### 2.6 Datenbank — der unterschätzte Teil

`bramble-core/db`: **H2 1.4.192** (letzte Java-1.6-kompatible Version), dazu HSQLDB für Tests.
15 Tabellen in `JdbcDatabase`: `settings, localAuthors, contacts, groups, groupMetadata,
groupVisibilities, messages, messageMetadata, messageDependencies, offers, statuses, transports,
pendingContacts, outgoingKeys, incomingKeys` + 8 Indizes. **13 handgeschriebene Migrationen**
(`Migration38_39` … `Migration49_50`), Schema-Version aktuell 50+.

Ein Rust-Kern kann sein eigenes Schema wählen — aber wenn bestehende Briar-Nutzer ihre Daten
mitnehmen sollen, muss er entweder H2 lesen oder einen Exportweg bekommen. Das ist eine
Produktentscheidung, die im Leseplan fehlt.

---

## 3. Der Transport: `TorPlugin` + `onionwrapper`

`TorPlugin.java` (646 Zeilen) ist der einzige Ort, an dem Bramble Tor *steuert*. `bramble-java`
liefert nur drei Factories (Unix/Mac/Windows) plus die Binary-Auflösung; `onionwrapper-core 0.1.4`
kommt als Jar-Dependency (kein Quelltext im Repo), `jtorctl`-artige Control-Verbindung inklusive.

Was tatsächlich über den Control-Port geht (aus Code, deckt sich mit `02-tor-teardown.md`):

| Operation | wofür |
|---|---|
| `ADD_ONION NEW:ED25519-V3` bzw. gespeicherter Key | Hidden-Service-Hosting, Port 80 → 127.0.0.1:<lokal> |
| `SETCONF UseBridges 1` + `Bridge …` **atomar** | Zensurumgehung; einzeln wird es von tor abgelehnt |
| `SETCONF DisableNetwork 0|1` | Netz an/aus per Policy |
| `SETCONF ClientUseIPv4/ClientUseIPv6` | IPv6-only-Netze |
| `ConnectionPadding` | Padding |
| `TAKEOWNERSHIP` | tor stirbt mit der Control-Verbindung |

**Für arti relevant:** Der kritische Pfad ist genau `ADD_ONION` (Onion-Service-Hosting) und die
Pluggable-Transports-Anbindung mit externen `lyrebird`-Execs. Alle anderen `SETCONF`-Zeilen haben
in arti ein direktes Äquivalent. Weil Bramble Tor als **Subprozess** mit `DisableNetwork 1` startet
und erst per Control freischaltet, würde ein arti-in-process-Kern dieses Modell komplett ersetzen
(kein Subprozess, kein Control-Port, kein Cookie, kein `TAKEOWNERSHIP`). Das ist ein
Architekturgewinn, aber auch der Grund, warum man `TorPlugin` nicht „portieren", sondern
wegwerfen und durch eine arti-API ersetzen würde.

---

## 4. Die Android-Reste — die zentrale Korrektur

### 4.0 Drei Achsen, drei Namen — „entandroiden" ist zu eng

Der Leseplan fasst unter „entandroiden" drei verschiedene Dinge zusammen, die
unterschiedlich viel kosten. Sie sauber zu trennen ist keine Wortklauberei, sondern
entscheidet über die Reihenfolge:

| Achse | Was weg muss | Aufwand | Richtiger Name |
|---|---|---|---|
| 1. Android-Semantik | `BatteryManager`→`false`, `isWifi()`→`false`, `Wakeful`→No-op | Stunden | **entandroiden** |
| 2. Java-6/8-Erbe | `java16`-Signature, `sourceCompatibility 1.8`, H2 1.4.192, HSQLDB 2.3.5, `bcprov-jdk15to18` | Tage | **entjava6-isieren** |
| 3. JVM→Rust | 113k LOC `bramble-core`+`briar-core` | Monate | **entjavaisieren** |

**Der entscheidende Punkt: Achse 1 und 2 sind gekoppelt.** Die `java16`-Signature ist
die *einzige* Android-Altlast, die den JVM-Build heute aktiv bremst — und sie existiert,
weil der Code auf alten Android-API-Leveln laufen sollte. `bramble-core/build.gradle:44`
sagt das selbst: „Allow requireNonNull: Android desugaring rewrites it … when passing
method references instead of lambdas with Java 11". Folge: in `bramble-core` sind `var`,
Records, Text Blocks, `switch`-Expressions und `List.of` **verboten** — nicht wegen
Android-*Nutzung*, sondern wegen Android-*Unterstützung*. Wer Android fallen lässt, darf
die Signature streichen und sofort Java 17 schreiben. Insofern ist „entandroiden" die
*Voraussetzung* von „entjavaisieren", nicht sein Synonym.

Als Titel des Gesamtvorhabens ist **„entjavaisieren" trotzdem das ehrlichere Wort** —
weil der Aufwand java-gebunden ist (2,5k LOC Plattformschicht gegen 113k LOC Kern), nicht
android-gebunden. Als Name von Schritt 2 wäre es irreführend: nach Schritt 2 ist der Code
zu 100 % Java.

---

**Der Leseplan rechnet hier mit „Wochen". Das ist falsch eingeschätzt.**

`bramble-core/build.gradle` ist `apply plugin: 'java-library'`, `sourceCompatibility = 1.8`,
**ohne jede Android-Abhängigkeit**. `grep -rl android bramble-core/src/main/java` findet
**2 Dateien**, beide nur in Kommentaren. Es gibt kein `import android.*` in `bramble-core` oder
`bramble-api` — null Treffer.

Die „Android-Ness" steckt nicht im Code, sondern in **drei Default-Modulen**, die jeweils einen
plattformneutralen No-op liefern:

| Datei | Verhalten | Konsequenz |
|---|---|---|
| `battery/DefaultBatteryManagerModule` | `isCharging()` → hart `false` | Padding nie an (F1), `onlyWhenCharging` immer aus |
| `bramble-java/network/JavaNetworkManager:74` | `new NetworkStatus(connected, false, …)` | `isWifi()` hart `false` → `!useMobile && !wifi` blockiert mobilen Betrieb |
| `system/DefaultWakefulIoExecutorModule` | gibt `IoExecutor` unverändert zurück | Wakeful-Semantik ist No-op, auf Linux korrekt |
| `system/TaskSchedulerImpl` | Standard-`ScheduledExecutor` | Wakeful-Tasks laufen ohne Wakelock, auf Linux korrekt |

**Das heißt:** „Entandroiden" ist kein Portierungsprojekt, sondern
(a) die beiden harten `false` korrigieren bzw. einstellbar machen und
(b) `jul`→SLF4J und kapt→KSP als Hygiene.

Teil (a) ist ein Nachmittag, nicht Wochen. Der Rest des Leseplans (Schritt 2) kann damit deutlich
nach hinten oder ganz aus der kritischen Kette.

---

## 5. Die Mailbox

`briar-mailbox/` ist ein eigenständiges Gradle-Projekt mit `mailbox-core` (Server),
`mailbox-lib`, `mailbox-cli`, `mailbox-android`.

**Protokoll** (`API.md`, `mailbox-core/.../server/`): reines HTTP mit Bearer-Token (32 Byte hex).

| Endpunkt | Zweck |
|---|---|
| `PUT /setup` | Einmal-Token aus dem QR-Code, liefert langfristigen Owner-Token |
| `GET /versions` | unterstützte API-Versionen |
| `DELETE /` | Remote-Wipe |
| `GET /status` | lebt der Server? |
| `POST/GET/DELETE /contacts` | Kontakt-Inboxen/Outboxen verwalten |
| `POST/GET /files/$folderId` | Datei ablegen / Dateien listen |
| `GET/DELETE /files/$folderId/$fileName` | Datei holen / löschen |
| `GET /folders` | Outboxen mit abholbaren Dateien (nur Owner) |

**Braucht der Server Onion-Hosting?** Das *Protokoll* nicht — es ist HTTP. Der *Client* erwartet
den Server aber als `.onion` (`MailboxProperties` mit Onion-Adresse), weil `bramble-core` ihn über
den Tor-SOCKS-Proxy anspricht. Wer einen Rust-Mailbox-Client schreibt, muss also `.onion`
auflösen können; wer einen Server schreibt, muss einen Hidden Service hosten — der Client nicht.

**Skalierung** (die im Leseplan offene Frage): `bramble-core/mailbox/MailboxClientManager` hält
**je Kontakt einen Client + Download-/Upload-Worker**, plus `OwnMailboxClient` für die eigene.
Ein Client fragt also so viele fremde Mailboxen ab, wie Kontakte eine haben — bei *N* Kontakten
mit eigenen Mailboxen sind das bis zu *N* gleichzeitige Onion-Verbindungen, jede mit eigenem
Retry-Backoff (`MailboxApiCaller`: `MIN_RETRY_INTERVAL_MS` … `MAX_RETRY_INTERVAL_MS`, exponentiell).
Grenzen: `MAX_FILE_BYTES = 1 MiB`, `PROBLEM_NUM_CONNECTION_FAILURES = 5`,
`PROBLEM_MS_SINCE_LAST_SUCCESS = 1 h`, `MAX_LATENCY = 14 Tage`.

---

## 6. Was das für die Reihenfolge aus §5 des Leseplans bedeutet

Sprachregelung ab hier: **entandroiden** = Achse 1 (Stunden), **entjava6-isieren** =
Achse 2 (Tage), **entjavaisieren** = Achse 3 / Projektziel (Monate).

Der Leseplan schlägt vor: 1. ARM64, 2. entandroiden („Wochen"), 3. UI-Grenze schneiden,
4. Rust-Kern.

Nach dieser Analyse:

1. **ARM64 bauen** — bleibt geschenkt, unverändert.
2. **Entandroiden** — ist auf **Stunden** zu schrumpfen (zwei `false` + Hygiene). Vorziehen, nicht
   als Wochenblock planen. Nebeneffekt: F1 ist bereits per Submodul-Patch behoben; sobald die
   `isWifi()/isCharging()`-Defaults echte Werte liefern, kann der Patch durch die ursprüngliche
   Bedingung ersetzt (oder auf die Android-Bedingung zurückgeschnitten) werden.
3. **UI-Grenze** — `briar-headless` reicht als *Form*, nicht als *Inhalt*: Gruppen, Introductions,
   Anhänge, Mailbox-Status und Loopback-Bindung fehlen. Hier ist echte Arbeit, und sie ist
   unabhängig davon, ob der Kern später JVM oder Rust ist — deshalb zuerst.
4. **Rust-Kern** — Aufwand liegt in `bramble-core` (70k) + `briar-core` (43k) + DB-Zustand
   (15 Tabellen, 13 Migrationen), **nicht** in Krypto (alles Standard) und **nicht** in
   `bramble-java` (2,5k). Der Differentialtest gegen den JVM-Daemon ist mangels Testvektoren
   alternativlos.

Die offene Produktentscheidung (Interop ja/nein) bleibt die einzige, die alles davor bestimmt.
Neu hinzugekommen ist eine zweite, kleinere: **müssen bestehende Briar-Datenbanken lesbar
bleiben?** Wenn nein, spart das den H2-Migrationspfad im Rust-Kern.
