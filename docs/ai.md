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

## Funktionen (Vorschlag, in dieser Reihenfolge)

1. **Analyse erklären:**
   - Kurze Zusammenfassung des Auslöser- bzw. Tage-Berichts: Was ist auffällig, was ist wahrscheinlich Zufall, was
     sollte man weiter beobachten oder gezielt austesten?
   - Alle Zahlen kommen aus der Statistik-Engine. Die KI rechnet nicht selbst.
2. **Fragen an die eigenen Daten** (Chat):
   - Beispiele: „Was war vor meinen letzten drei Schüben?“, „Wie oft kam Flush nach Restaurantbesuchen?“.
   - Antworten entstehen über lesende Werkzeuge: Zeitfenster/Timeline, Tagesdetails, Analyseberichte, Katalog.
   - Jede Antwort verlinkt die Tage und Einträge, auf die sie sich stützt.
3. **Freitext auswerten:** Notizen und Kommentare nach möglichen Auslösern durchsuchen (Restaurant, Reste, Parfum,
   Stress …). Daraus entstehen Vorschläge für Tags oder Zubereitung, die man einzeln bestätigt.
4. **Entwürfe:**
   - Text für den Arztbericht (Phase 4).
   - Austest-Plan für einen Kandidaten auf „beobachten“, aber **nie** für Kandidaten mit „mit Arzt besprechen“.
5. **Lebensmittel-Eigenschaften vorschlagen** (Histamin-Einschätzung, Liberator, DAO-Hemmer) für neu angelegte
   Lebensmittel. Das bleibt ein Vorschlag, maßgeblich sind die eigene Liste und die Ärztin bzw. der Arzt.
6. **Später mit der neuen App:** Erfassen per Sprache oder Freitext („Mittag Reis mit Hähnchen, danach Flush“).
   Daraus werden strukturierte Einträge, die man vor dem Speichern bestätigt.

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
- Optional ein manueller Abnahmelauf gegen Ollama mit einem kleinen Modell.
