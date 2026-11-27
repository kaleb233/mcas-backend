# KI-Auswertung (geplant)

Status: Konzept, noch nicht umgesetzt. Optionaler Baustein auf Basis der Analyse (Phase 2), unabhängig von der
mobilen App.

Ziel: Die eigenen Daten und die Ergebnisse der Statistik in Alltagssprache erklären, Fragen an die Daten
beantworten und Entwürfe schreiben (Arztbericht, Austest-Plan) – mit einem frei wählbaren Sprachmodell: großer
Cloud-Anbieter oder lokal im Homelab.

## Anbindung: ein OpenAI-kompatibler Endpunkt

- Der Server spricht die **OpenAI Chat Completions API** (`POST {baseUrl}/chat/completions`, Streaming per SSE).
  Die meisten Anbieter und alle gängigen lokalen Server bieten diese Schnittstelle an. Ein Client deckt also alles ab.
- Pro **Profil** einstellbar: Name, Base-URL, API-Key (bei lokal optional), Modell, Temperatur, Timeout,
  Kontextgröße. Mehrere Profile sind möglich, z. B. „lokal“ für den Alltag und „Cloud“ für den Arztbericht; eines ist
  Standard.
- Vorlagen mit vorausgefüllter Base-URL (vor der Umsetzung gegen die aktuelle Doku der Anbieter prüfen):

  | Anbieter | Base-URL |
  |---|---|
  | OpenAI | `https://api.openai.com/v1` |
  | Anthropic (OpenAI-Kompatibilität) | `https://api.anthropic.com/v1/` |
  | Google Gemini (OpenAI-Kompatibilität) | `https://generativelanguage.googleapis.com/v1beta/openai/` |
  | Mistral | `https://api.mistral.ai/v1` |
  | OpenRouter (viele Modelle über einen Schlüssel) | `https://openrouter.ai/api/v1` |
  | Ollama (lokal) | `http://<host>:11434/v1` |
  | LM Studio (lokal) | `http://<host>:1234/v1` |
  | llama.cpp-Server (lokal) | `http://<host>:8080/v1` |
  | vLLM (lokal) | `http://<host>:8000/v1` |
  | LocalAI (lokal) | `http://<host>:8080/v1` |

- **Verbindung testen** mit einer kurzen Anfrage, **Modellliste** über `GET {baseUrl}/models`, wo der Anbieter das
  unterstützt.
- **Fähigkeiten je Modell:**
  - Tool-Calling und JSON-Schema-Ausgabe werden erkannt oder per Schalter gesetzt.
  - Ohne Tool-Calling bekommt das Modell einen vorbereiteten Kontext (Berichte, Tageszusammenfassungen) statt
    Werkzeugen. Damit laufen auch kleine lokale Modelle.
- **Docker:**
  - Ein lokales Modell im selben Compose-Projekt ist z. B. als `http://ollama:11434/v1` erreichbar; die README
    bekommt dafür ein Beispiel mit Ollama-Service.
  - Ein Modell auf dem Docker-Host ist über `host.docker.internal` erreichbar.
- Aufrufe laufen nur **serverseitig** (Ktor-HTTP-Client). Der Browser sieht den API-Key nie.

## Funktionen: wo sie andocken und was sie für MCAS bringen

Grundsatz: **Die Statistik entscheidet, die KI erklärt und schlägt vor.** Alles, was sich deterministisch berechnen
lässt (Datenlücken, Zeitfenster, Kennzahlen), rechnet der Server selbst. Die KI formuliert, verknüpft und fasst zusammen.
Die Funktionen sind in drei Stufen geplant.

### Stufe 1 – erklären, was die Daten schon zeigen

Dafür reicht ein kleines lokales Modell, Tool-Calling ist nicht nötig.

| # | Funktion | Wo | Was sie leistet | Gesendet wird |
|---|---|---|---|---|
| 1 | **Analyse erklären** | Analyse, Button „Erklären“ | 5–8 Sätze zum Auslöser- oder Tage-Bericht. Was ist auffällig, was kann Zufall sein („≈ X zufällig auf beobachten“), was hängt zusammen („ohne Tomate …“). Am Ende ein nächster Schritt: weiter erfassen, Austest oder Arzt. | Bericht (Kandidaten mit Zahlen, Kategorien, Hinweisen) |
| 2 | **Schub-Nachbesprechung** | Reaktionen, je Reaktion | Liest die Vorgeschichte (72 h) im Licht der Analyse: Was davon ist in deinen Daten schon auffällig, was ist neu? Kamen mehrere kleine Auslöser zusammen („Fass läuft über“: histaminreich + Reste + Stress + wenig Schlaf)? Ab Grad 3 kommt die Labor-Checkliste mit konkreter Uhrzeit, z. B. „Tryptase bis 16:30 abnehmen lassen“; diese Uhrzeit berechnet der Server. | Vorgeschichte als Liste, Analyse-Kategorien der darin vorkommenden Kandidaten |
| 3 | **Wochenrückblick** | Übersicht | Kurzer Text: 7 Tage gegen Vorwoche, Reaktionen nach Organsystem, neue Hinweise der Analyse, auffällige Tage. Auf Wunsch einmal pro Woche automatisch, aber nur mit lokalem Profil. | Übersicht-Kennzahlen, Reaktionsliste, Hinweise |
| 4 | **Datenqualität** | Übersicht und Analyse | Zeigt, was die Analyse blind macht: Tage, die nicht als beobachtet zählen, Symptom-Tags ohne Uhrzeit, Mahlzeiten ohne Lebensmittel oder Zubereitung, fehlender Check-in „symptomfrei“. Daraus wird ein konkreter Tipp für die nächste Woche. **Die Erkennung läuft ohne KI**, die KI formuliert nur. | Zählwerte der Lücken |

### Stufe 2 – Vorschläge, die man einzeln bestätigt

| # | Funktion | Wo | Was sie leistet | Gesendet wird |
|---|---|---|---|---|
| 5 | **Notizen → Auslöser** | Tagebuch, Check-in-Notiz und Kommentare | Findet Auslöser, die nur im Freitext stehen: „Restaurant“ → Zubereitung auswärts, „Reste von gestern“ → Reste, „Stress im Büro“, „Hitze“, „Sport“, „Alkohol“, „Infekt“, „Parfum“. Sie erscheinen als Vorschlags-Chips; ein Klick legt den Tag bzw. die Zubereitung an. So landen sie in der Analyse. | Notiztexte des gewählten Zeitraums (nur mit Schalter „Freitexte senden“) |
| 6 | **Lebensmittel-Eigenschaften** | Lebensmittel, beim Anlegen | Schlägt Histamin-Einschätzung (0–3), Liberator und DAO-Hemmer mit Sicherheitsgrad vor („Listen widersprechen sich hier“). Findet Dubletten („Kaese“ ↔ „Käse“) zum Zusammenführen. Setzt nie den Verträglichkeits-Status. | Name und Kategorie des Lebensmittels |
| 7 | **Hilfsstoff-Check** | Medikamente | Hilfsstoff-Liste aus dem Beipackzettel einfügen. Die KI markiert Stoffe, auf die MCAS-Betroffene oft reagieren: Azofarbstoffe, Benzoate, Sulfite, Laktose, Polyethylenglykol. Dazu kommt der Abgleich mit den eigenen Daten, ob Reaktionen nach dem Start des Präparats häufiger wurden; diesen Vorher-nachher-Vergleich rechnet die Statistik. Nur ein Hinweis, keine Empfehlung zum Absetzen. | Hilfsstoff-Text, Reaktionszahlen vor und nach dem Start |

### Stufe 3 – Gespräch und Entwürfe

Dafür braucht es Tool-Calling, also ein größeres lokales Modell oder einen Cloud-Anbieter.

| # | Funktion | Wo | Was sie leistet |
|---|---|---|---|
| 8 | **Frag deine Daten** | Chat-Panel, auch über Strg+K | „Was war vor meinen letzten drei Schüben?“, „Wie oft kam Flush nach auswärts essen?“, „Seit wann schlafe ich schlechter?“. Die Antworten stützen sich auf lesende Werkzeuge (Zeitfenster, Tagesdetail, Berichte, Katalog) und verlinken die Tage und Einträge, auf die sie sich beziehen. |
| 9 | **Arzttermin vorbereiten** | Berichte (Phase 4) | Fasst die Zeit seit dem letzten Tag „Arzttermin“ oder einem gewählten Datum zusammen: Symptome nach Organsystem, Reaktionen mit Grad und Akut-Medikation, Medikamentenwechsel, Laborwerte, Auslöser-Hinweise. Dazu kommt eine Liste „Fragen an die Ärztin“. Der Bericht selbst ist deterministisch, die KI schreibt den Fließtext. |
| 10 | **Austest-Assistent** | Austesten (Phase 4) | Nur für Kandidaten auf „beobachten“. Prüft Vorbedingungen aus den Daten: 3 stabile Tage, keine neuen Medikamente, sonst nur bekannte Lebensmittel. Schlägt Stufen und ein Beobachtungsfenster von 72 h vor und fasst das Ergebnis danach zusammen. Bei „mit Arzt besprechen“ ist die Funktion gesperrt. |
| 11 | **Notfallausweis-Text** | Berichte (Phase 4) | Formulierungsvorschläge aus Profil, bekannten Auslösern, Hilfsstoff-Unverträglichkeiten und Notfallmedikation. Man bearbeitet sie selbst. |

### Später, mit der neuen App

- **Erfassen per Sprache oder Freitext:**
  - Beispiel: „Mittag Reis mit Hähnchen, danach leichter Flush.“
  - Daraus werden eine Mahlzeit und ein Symptom-Eintrag zum Bestätigen.
  - Die Spracherkennung läuft auf dem Gerät, die KI zerlegt nur den Text.
- **Foto-Erfassung** mit multimodalem Modell:
  - Aus der Zutatenliste einer Verpackung werden Lebensmittel und E-Nummern vorgeschlagen.
  - Fotos von Hautreaktionen werden nur angehängt, **nie bewertet**.

### Bewusst nicht geplant

- Diagnosen.
- Dosis- oder Therapieempfehlungen.
- Automatisch gesetzter Verträglichkeits-Status.
- „Schützend“-Aussagen.
- Senden ohne ausdrückliche Aktion.
- Wetter/Pollen und Zyklus (bewusst draußen gelassen).

### Reihenfolge

1. **Stufe 1:** wenig Risiko und sofort nützlich. Die Datenqualität (4) kommt ohne KI schon vorher.
2. **Stufe 2.**
3. **Stufe 3:** zusammen mit den Modulen aus Phase 4 (Austesten, Berichte).

Lokale Modelle mit 7–8 Milliarden Parametern reichen für Stufe 1–2. Für Stufe 3 braucht es Modelle mit verlässlichem
Tool-Calling.

## Leitplanken (verbindlich)

- **Opt-in, standardmäßig aus.**
  - Für Cloud-Anbieter gibt es pro Profil eine einmalige ausdrückliche Zustimmung mit Hinweis auf Gesundheitsdaten.
  - Empfohlen wird ein lokales Modell.
- **Datensparsam:**
  - Standardmäßig gehen nur Aggregate raus (Berichte, Tageszusammenfassungen).
  - Rohdaten und Freitexte nur per Schalter.
  - Keine Namen und keine Kontodaten.
  - Vor dem ersten Senden zeigt eine Vorschau „Was wird gesendet?“ den genauen Inhalt.
- **Die KI schreibt nie selbst Daten.**
  - Alles sind Vorschläge zum Bestätigen.
  - Der Verträglichkeits-Status wird nie automatisch gesetzt.
- **Keine eigene Statistik:**
  - Systemprompt und Werkzeuge liefern die Zahlen.
  - Unsicherheit wird wörtlich übernommen („Hinweis, kein Beweis“).
  - „Schützend“-Aussagen gibt es nicht.
- **Sicherheitsregeln gelten weiter:**
  - Nach schweren Reaktionen oder Atemwegs-/Kreislauf-Symptomen heißt es „mit Arzt besprechen“.
  - Keine Empfehlungen zu Dosis oder Therapie.
  - Bei Notfall-Anzeichen der Hinweis auf 112.
- **Schlüssel und Protokolle:**
  - API-Keys liegen verschlüsselt in `/data` und werden über die API nur geschrieben, nie gelesen.
  - Prompts und Antworten landen nicht in den Server-Logs.
  - Ein optionaler Verlauf bleibt lokal in der Datenbank und ist löschbar.
- **Robust:**
  - Timeouts, Abbrechen und verständliche Fehlermeldungen.
  - Analyse und App funktionieren vollständig ohne KI.
- **Netzwerk:** Das ist die einzige Ausnahme von „keine externen Anfragen“. Sie gilt nur, wenn aktiviert, und nur zum
  selbst eingetragenen Endpunkt.

## API (Entwurf)

| Endpunkt | Zweck |
|---|---|
| `GET/POST/PUT/DELETE /api/ai/profiles` | Profile verwalten; `apiKey` nur schreibbar |
| `POST /api/ai/profiles/{id}/test`, `GET /api/ai/profiles/{id}/models` | Verbindung prüfen, Modelle auflisten |
| `POST /api/ai/explain` | `{report: triggers \| days \| correlations, params}` → gestreamte Erklärung |
| `POST /api/ai/chat` | `{messages, profileId}` → gestreamte Antwort, Werkzeuge nur lesend |
| `POST /api/ai/suggest` | `{kind: tags \| foodFlags \| challengePlan, …}` → Vorschläge zum Bestätigen |

## Tests

- Fake-Endpunkt im Test: ein kleiner Ktor-Server, der Chat Completions inkl. Streaming und Tool-Calls nachbildet.
- Geprüft werden: Key nie in Antworten oder Logs, Vorschau entspricht exakt dem Gesendeten, ohne Zustimmung keine
  Anfrage an Cloud-Profile, Schreibversuche über Werkzeuge werden abgewiesen.
- Inhaltsprüfung der Erklärungen mit den Testdaten: Die Erklärung muss Tomate und Käse nennen und darf Haferflocken
  nicht als Auslöser darstellen. Zahlen im Text müssen aus dem Bericht stammen. Im Test liefert der Fake-Endpunkt
  feste Antworten; die Prüfung läuft auf dem Prompt (enthält er alle nötigen Fakten?) und auf der Ausgabe-Validierung.
- Optional ein manueller Abnahmelauf gegen Ollama mit einem kleinen Modell, anhand einer Checkliste.
