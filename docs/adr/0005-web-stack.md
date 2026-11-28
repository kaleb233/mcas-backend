# 0005 – Web-Stack und Typvertrag

- **Status:** angenommen
- **Datum:** 26.11.2026

## Kontext

Die Desktop-Web-App soll viel Platz für Tabellen, Diagramme und Tastaturbedienung bieten. Gewünscht war React mit
TypeScript. Zur Laufzeit soll die App keine externen Anfragen stellen.

## Entscheidung

- React 19, TypeScript, Vite, Mantine 9, TanStack Query 5 / Router 1 / Table **8** (v9 hat eine neue API), ECharts 6
  über den eigenen Wrapper `components/EChart.tsx`, react-i18next (DE/EN, `en` ist gegen `de` typisiert), Schrift
  Figtree gebündelt, Teal-Theme der App.
- API-Typen entstehen aus den Kotlin-DTOs (`typegen/TypeScriptGenerator` → `web/src/api/types.gen.ts`, Drift-Test
  `TsTypesTest`). OpenAPI folgt erst mit dem mobilen Client (Phase 3).
- Ktor liefert die gebaute SPA aus; alles steckt in einem Image.

## Konsequenzen

- Ein Typvertrag ohne zusätzliche Werkzeuge; eine DTO-Änderung erfordert
  `UPDATE_TS_TYPES=1 ./gradlew :server:test --tests '*TsTypesTest*'`.
- Diagramme folgen festen Regeln: eine y-Achse pro Diagramm, Status-Farben nur zusammen mit Icon und Text.
- Großes JS-Bundle (siehe Tech-Debt in der [Roadmap](../roadmap.md)).
