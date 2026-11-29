# 0016 – Mobiler Client: nativ, drei Modi, API als Vertrag, gemeinsamer Kern

- **Status:** angenommen (ersetzt 0009)
- **Datum:** 29.11.2026

## Kontext

Die Web-App ist für den Desktop gebaut; Symptome, Reaktionen und Messungen entstehen aber unterwegs. Die alte
Android-App hat keinen Netzwerk-Code und spiegelt ein Room-Schema, das der Server nur importiert. Der Nutzer will
einen neuen Client, der auch ohne Server benutzbar ist, und am Ende möglichst viel von dem kann, was der Server kann.

Geprüft: Den Server unverändert auf dem Handy laufen zu lassen scheitert am SQLite-JDBC-Treiber (xerial 3.54.1.0
liefert keine Android-Bibliotheken); die Logik doppelt zu schreiben hieße doppelte Tests und auseinanderlaufende
Regeln (Analyse-Kalibrierung, Sicherheitsregeln).

## Entscheidung

- **Native Android-App** (Kotlin, Jetpack Compose) im eigenen, öffentlichen Repo `kaleb233/mcas-app-android`,
  App-ID `io.github.kaleb233.mcas`, Lizenz AGPL-3.0-only (die APK enthält das AGPL-Modul `core`).
- **Drei Modi**, gewählt bei der Einrichtung, wechselbar in beide Richtungen:
  - **Client** – redet nur mit der REST-API; auf dem Gerät liegen nur Einstellungen und der Geräte-Token.
  - **Standalone** – eigene SQLite-Datenbank, keine Server-Adresse.
  - **Standalone + Sync** – eigene SQLite-Datenbank, gleicht mit dem Server ab.
- **Reihenfolge:** zuerst nur der Client-Modus (Test durch den Nutzer), danach wandern Server-Funktionen Schritt für
  Schritt in die App (Standalone v1 = Erfassen und Ansehen, ohne Analyse).
- **Vertrag ist die REST-API (DTOs), nie das Datenbankschema.** Die App spricht nur über Endpunkte; im Standalone-Modus
  implementiert sie dieselben Endpunkte lokal (`McasApi` mit `RemoteApi` und später `LocalApi`).
- **Gemeinsamer Kern:** Das Gradle-Modul `core` im Backend enthält DTOs, Endpunkt-Beschreibungen, Fehlercodes, erlaubte
  Werte und Grenzen, IDs, Seed-Katalog und den 3-Wege-Merge – später auch die Analyse. Reines Kotlin/JVM, nur
  Java-17-APIs, kein Ktor, kein JDBC. Die App bindet `mcas-backend` als Git-Submodul ein und baut `core` per Composite
  Build mit; dafür nutzen beide Repos dieselbe Gradle- und Kotlin-Version.
- Der Server registriert seine Routen aus den Endpunkt-Beschreibungen; daraus entsteht auch das OpenAPI-Dokument
  (`/api/openapi.json`, `docs/openapi.json`), damit Routen, Clients und Doku nicht auseinanderlaufen.

## Konsequenzen

- Jede Ansicht entsteht einmal und funktioniert später in allen Modi; Regeln und (später) Analyse gibt es nur einmal.
- Eine Änderung am Vertrag ist eine Änderung in `core`: TS-Typen und OpenAPI neu erzeugen, das App-Repo zieht den
  neuen Stand per Submodul nach.
- `core` muss Android-tauglich bleiben; eine Prüfung gegen Android-API-Signaturen kommt, wenn größere Teile (Analyse)
  hineinwandern.
- Die alte App bleibt Datenquelle über den Import, bis der neue Client sie ersetzt.
