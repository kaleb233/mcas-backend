---
paths:
  - "core/src/*/kotlin/com/mcas/core/store/**"
  - "core/src/*/kotlin/com/mcas/core/{Ids,SeedCatalog}.kt"
  - "core/src/*/kotlin/com/mcas/core/service/EntryService.kt"
  - "core/src/main/resources/db/**"
  - "server/src/*/kotlin/com/mcas/server/db/**"
  - "server/src/*/kotlin/com/mcas/server/importexport/**"
  - "server/src/*/kotlin/com/mcas/server/backup/**"
  - "fixtures/**"
---

# Datenbank, Migrationen und Import

- Spiegeltabellen = Room-Schema v1 der App, **gleiche Tabellen- und Spaltennamen (camelCase)**, plus `rev`, `deleted`, `updatedBy`, `origin`.
  Server-Erweiterungen: food_items (isActive, histamineLevel, isLiberator, isDaoBlocker, tolerance, notes), tags (isActive,
  symptomDefId), meal_entries.preparation, medication_defs (kind, asNeeded, brand, excipients), daily_logs (symptomFree – nur noch
  Altbestand –, thirst, nightRating, complaints).
- Server-eigene Tabellen (gleiche Konventionen, sync-fähig): V2 `symptom_defs`, `symptom_entries`, `episodes`;
  V3 `medication_schedules` (Therapiephasen), `food_challenges` (Austeste); V4 `lab_tests` (Katalog), `lab_results`,
  `attachments`; V5 `vital_entries`, `stand_tests`; V6 `profile` (genau eine Zeile); V9 `intake_exceptions` (was an einer
  geplanten Einnahme anders war); V10 `usual_meals`; V11 `trials` (Versuche).
  Listen-Spalten (`suspectedFoodIds`, `suspectedTagIds`, `usual_meals.foodIds`, `trials.skippedDates`) sind `ColType.JSON_LIST` (JSON-Array, sortiert, als Menge verglichen);
  geordnete Dokumente (`food_challenges.steps`, `stand_tests.readings`, die Listen in `profile`) sind `ColType.JSON`
  (ein Feld, Reihenfolge zählt).
- `TableSpec.appCsvHeader` ≠ null ⇔ Tabelle kommt aus der App (`Tables.app`). **Import und App-CSV-Export nur über
  `Tables.app`** – sonst tombstonet ein Ersetzen-Import die Server-Tabellen. Gesamtexport/Backup nutzen `Tables.all`.
- Symptom-Seeds: ID = UUIDv5(Namespace `4f6a2c1e-8b3d-4a7f-9e5c-1d2b3c4d5e6f`, `"symptom:<seedKey>"`), `name = null` →
  lokalisierter Name (`symptoms.<seedKey>` in i18n). Eingefügt nur, wenn die ID fehlt (auch nicht als Tombstone).
  Labortest-Seeds genauso mit `"labtest:<seedKey>"` und `labTests.<seedKey>`; `Seeds.ensure` läuft beim Start und
  nach jedem Wiederherstellen.
- `daily_logs`: ID ist **immer** `Ids.dailyLogId(date)` (UUIDv5, Namespace `9b3f5c2e-6d4a-4e1b-8f7c-2a5d9e0b1c34` – jeder Client muss denselben nutzen).
- `meal_food_cross_ref` wird nie direkt gesynct: Mahlzeiten tragen `foodIds`.
- Fremdschlüssel ohne ON-DELETE-Aktionen, `DEFERRABLE INITIALLY DEFERRED`.
- Import-Abgleich: Basis = `import_base` (letzter Handy-Stand je Zeile); nur Spalten der Quelle werden verglichen.
- Import „Nur ergänzen“ (`mode=add`): fügt nur unbekannte Zeilen ein, ändert/löscht nie, ordnet Kataloge über den Namen
  zu (Behälter: Name + Volumen) und fasst `import_base` und das Backup-Wasserzeichen nicht an – sonst hielte der nächste
  Handy-Abgleich die ergänzten Zeilen für „auf dem Handy gelöscht“.
- Neue Migration = neue Datei `core/src/main/resources/db/migration/V<n>__name.sql` **und** Eintrag in
  `Migrations.SCRIPTS` (sonst scheitert `SchemaRunnerTest`); bestehende nie ändern. Nur SQL, keine Java-Migrationen
  (das Handy hat kein Flyway). Tabellen-Umbau nach dem SQLite-Verfahren (neue Tabelle, kopieren, alte löschen,
  umbenennen); beide Ausführer schalten die Fremdschlüssel dabei ab und prüfen sie vor dem Commit (ADR 0021).
  Vor der Migration sichert der Server selbst (`Services.start` → `BackupService.beforeUpdate`, Art `pre-update`); ohne
  dieses Backup startet er nicht. Neue Backup-Arten auch in `namePattern` und `backups.kinds` (i18n).
- Nacht-Normalisierung (+24 h) nur für Zeilen mit `origin = import` (Alt-Fehler der App).
- `Cursor.getString` liefert `String?` (anders als der Java-Typ in JDBC): für Pflichtspalten `string(i)`, Zahlen mit
  NULL über `longOrNull`/`intOrNull`/`doubleOrNull`. Spalten zählen ab 1. Eine Fremdschlüssel-Verletzung fällt erst
  beim COMMIT auf (`DEFERRABLE`); `SqlDatabase.write` rollt dann zurück.
