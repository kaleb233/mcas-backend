# 0019 – Mobile Gestaltung: Design-System aus der Web-App, Freigabe per Screenshots

- **Status:** angenommen
- **Datum:** 29.11.2026

## Kontext

Der mobile Client soll aussehen wie die Web-App und sich wie eine native App bedienen lassen. Gestaltung lässt sich in
der Cloud-Session nur über Bilder prüfen; der Nutzer will sie vor allen Funktionen freigeben.

## Entscheidung

- **Gestaltung zuerst:** Teilphase 3b legt das Design-System fest und zeigt es an Muster-Ansichten mit synthetischen
  Daten. Funktionen (3c) entstehen erst, wenn der Nutzer die Screenshots freigegeben hat; Korrekturen laufen im selben PR.
- **Werte aus der Web-App** (`web/src/theme.ts`, deren Teal aus dem Material-3-Theme der alten App stammt):
  - Farben: Material 3 aus Seed `#006B5E`, Primär `#006B5E` hell / `#58DBC6` dunkel; Flächen exakt wie im Web
    (`#F5FAF7`/`#141817`, Container `#EFF5F1`/`#E9EFEC`/`#E3EAE6` bzw. `#1C201F`/`#202423`/`#2A2F2D`, Karte
    `#FFFFFF`/`#1C201F`, Outline-Variant `#BFC9C4`/`#3F4945`); keine dynamischen Farben.
  - Fachfarben wie im Web: Energie −3…+3, Urin-SG, Grad 1–4, Organsysteme, Tag-Kategorien, Verträglichkeit,
    Eintragsarten. Status immer mit Farbe, Icon und Text.
  - Schrift Figtree (gebündelt), Überschriften 700, tabellarische Ziffern; Radien 8/10/14/20/28 dp; Abstände
    4/8/12/16/20/24/32 dp; Icons aus Tabler (MIT) wie im Web.
- **Prüfbar:** Screenshot-Tests auf der JVM (Roborazzi mit Robolectric) für jede Ansicht in 8 Varianten (hell/dunkel ×
  Deutsch/Englisch × kleines Handy 360×640 dp / großes Handy 412×915 dp), dazu große Schrift (130 %) gegen Überlauf.
  Die Referenzbilder liegen im Repo, die CI vergleicht; vor jedem PR werden alle Bilder angesehen, der PR zeigt
  Kontaktbögen.
- Texte immer Deutsch und Englisch, aus der Web-App übernommen (gleiche, geprüfte Wortwahl); ein Test prüft alle
  App-Texte auf verbotene Wörter („positiv“, „negativ“, „normal“, „unauffällig“, „durch“ und englische Entsprechungen).

## Konsequenzen

- Web und App sehen gleich aus; ein Design-Fehler fällt als Bild-Diff auf, bevor er beim Nutzer landet.
- Für die Screenshot-Tests braucht die Cloud-Session ein Android-SDK (Setup-Skript der Umgebung); gebaut und geprüft
  wird zusätzlich in der CI des App-Repos.
- Robolectric unterstützt höchstens API 36 – targetSdk folgt Robolectric (Tests laufen mit `sdk = 36`); compileSdk ist
  37.2, weil das Compose-BOM 2026.11 es verlangt.
