---
paths:
  - "web/**"
---

# Web-App

- Mantine 9: `Grid` nimmt `gap` (nicht `gutter`); `Select` hat die Rolle `combobox`; die Radios von `SegmentedControl`
  sind versteckt – im E2E das Label anklicken. Modale Dialoge erst nach `onExitTransitionEnd` leeren (`useModalItem`).
- TanStack Table bleibt auf v8 (v9 hat eine neue API). Playwright bleibt auf 1.63 (vorinstalliertes Chromium).
- ECharts: `visualMap` braucht `dimension`, wenn die Datenpunkte zusätzliche Spalten tragen; eine y-Achse pro Diagramm. Bänder
  (`markArea`) in Balkendiagrammen beginnen und enden an Achsenstrichen: ohne `axisTick.interval: 0` verschwindet, was zwischen zwei
  Beschriftungen liegt.
- Seiten mit ECharts lazy laden (`lazyRouteComponent`), sonst landet ECharts im Haupt-Chunk.
- Deutsche Prozentangaben aus `toLocaleString` enthalten ein geschütztes Leerzeichen (`18\u00a0%`).
- i18next: `count` als Platzhalter löst Pluralformen aus (`key_one`/`key_other`) – für reine Zahlen andere Namen nehmen.
- i18n-Schlüssel wiederholen sich in verschiedenen Bereichen (`profile.severe`, `card.severe`) – bei Skript-Änderungen
  den Bereich mitprüfen; `t()` ist untypisiert, ein gelöschter Schlüssel fällt erst in der Oberfläche auf.
- Kotlin-DTO-Felder mit Default werden im TS-Typ optional (`reasons?: string[]`) – im Web `?? []` nutzen.
- E2E-Dateien werden ohne Node-Typen geprüft: `Buffer` über `globalThis` holen (siehe `smoke.spec.ts`). Headless
  Chromium lädt PDFs herunter statt sie anzuzeigen; HEAD-Anfragen beantwortet der Server nicht (für Header-Checks GET).
