# 0010 – KI nur optional über OpenAI-kompatible Endpunkte

- **Status:** angenommen
- **Datum:** 26.11.2026

## Kontext

Gewünscht ist eine KI-gestützte Auswertung ohne Bindung an einen Anbieter, möglichst auch mit lokalen Modellen im
Homelab. Gesundheitsdaten verlangen Datensparsamkeit.

## Entscheidung

- Optionaler Baustein (Phase 2c) über die OpenAI Chat Completions API mit frei konfigurierbarem Endpunkt: große
  Anbieter oder lokal (Ollama, LM Studio, llama.cpp, vLLM).
- Opt-in, Vorschau des Gesendeten, standardmäßig nur Aggregate; API-Keys nur serverseitig.
- Die KI erklärt und schlägt vor; sie rechnet nie selbst und schreibt nie selbst Daten.
- Stufenplan und Leitplanken in [ai.md](../ai.md).

## Konsequenzen

- Ein Client für alle Anbieter.
- Fähigkeiten unterscheiden sich je Modell (Tool-Calling, JSON-Schema); Stufe 1 kommt deshalb ohne Tool-Calling aus.
