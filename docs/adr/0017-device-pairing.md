# 0017 – Geräte koppeln und Geräte-Token

- **Status:** angenommen
- **Datum:** 29.11.2026

## Kontext

Der mobile Client braucht eine Anmeldung, die ohne Passwort auf dem Handy auskommt, einzeln widerrufbar ist und im
Homelab funktioniert – auch ohne eigene Domain, im VPN oder mit selbst signiertem Zertifikat.

## Entscheidung

- **Koppeln per QR-Code:** Einstellungen → Geräte → „Gerät koppeln“ erzeugt einen Einmal-Code (8 Zeichen
  Crockford-Base32, 10 Minuten gültig, einmal verwendbar; ein neuer Code entwertet ältere). Der QR-Code enthält
  `mcas://pair?v=1&url=<Adresse>&code=<Code>`; Adresse ist `MCAS_BASE_URL`, sonst die Adresse, unter der der Browser
  den Server erreicht hat. Ohne Kamera tippt man Adresse und Code ab.
- `POST /api/devices/pair` tauscht den Code gegen einen **Geräte-Token** (`mcas_` + 32 Zufallsbytes). Code und Token
  liegen nur als SHA-256 in der Datenbank (`pairing_codes`, `devices`, wie `sessions` ohne `change_log`).
  Falsche Codes zählen wie fehlgeschlagene Logins (10 in 15 Minuten).
- Der Token gilt **bis zum Widerruf** („Trennen“ im Web oder in der App); danach antwortet der Server mit 401
  `device_revoked`. Die Geräteliste zeigt „zuletzt aktiv“ (höchstens alle 5 Minuten aktualisiert).
- **Eingeschränkte Rechte:** Geräte dürfen erfassen, ansehen und das Tagebuch im App-Format exportieren, aber nicht
  importieren, Backups anlegen/herunterladen/wiederherstellen/löschen, den Gesamtexport laden (er enthält eine Kopie der
  ganzen Datenbank samt Passwort-Hash), das Passwort ändern, Geräte verwalten oder Dateien aufräumen (403
  `device_forbidden`) – geregelt über das Feld `access` der Endpunkt-Beschreibung.
- Als Geräte-Token zählt nur `Authorization: Bearer mcas_…`. Ein anderer Bearer-Header (manche Reverse Proxys reichen
  ihren eigenen weiter) wird ignoriert; dann gilt wie bisher das Session-Cookie.
- Langlebige Verbindungen (`/api/events`) prüfen Session bzw. Gerät **vor jedem Ereignis** erneut: Nach Trennen,
  Abmelden oder Passwortwechsel endet der Stream, ohne noch etwas zu melden.
- Der CSRF-Header `X-Requested-With: mcas` bleibt für alle schreibenden Aufrufe Pflicht; die App sendet ihn mit.
- Ein wiederhergestelltes Backup übernimmt die **aktuelle** Geräteliste: Widerrufe bleiben wirksam, später gekoppelte
  Geräte bleiben gültig. Lesen der alten Liste, Tausch der Datei und Zurückschreiben geschehen unter derselben Sperre –
  keine Anfrage sieht dazwischen die Geräteliste des Backups.
- **Verbindung (Entscheidung des Nutzers):** Die App erlaubt HTTP und HTTPS und bietet für selbst signierte Zertifikate
  den Schalter „Zertifikat nicht prüfen“.

## Konsequenzen

- Ein verlorenes Handy wird mit einem Klick getrennt, ohne das Passwort zu ändern; ein gestohlener Token kann die Daten
  nicht per Wiederherstellen oder Import überschreiben.
- **Risiko:** Über HTTP gehen Token und Gesundheitsdaten im Klartext; mit „Zertifikat nicht prüfen“ kann jemand im
  selben Netz die Verbindung unbemerkt abfangen. Die App warnt bei beidem; VPN bleibt die Empfehlung.
- Wer das Handy über eine andere Adresse erreicht als der Browser (Reverse Proxy, VPN), setzt `MCAS_BASE_URL` oder
  ändert die Adresse in der App.
