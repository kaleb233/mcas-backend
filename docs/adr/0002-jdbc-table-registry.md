# 0002 – Schlanke JDBC-Schicht mit Tabellen-Registry statt ORM

- **Status:** angenommen
- **Datum:** 26.11.2026

## Kontext

Import, Export, Abgleich und ein späterer Sync müssen über alle Tabellen gleich funktionieren. Ein ORM wie Exposed hätte
die Tabellenbeschreibung ein zweites Mal verlangt und generische Algorithmen erschwert.

## Entscheidung

- `db/Tables.kt` beschreibt jede Tabelle: Spalten, Typen (inklusive `JSON_LIST`), Nullbarkeit, Fremdschlüssel und – bei
  Tabellen aus der App – den CSV-Header der App.
- `db/RowStore.kt` übernimmt alle Schreibzugriffe, `db/Values.kt` die Typkonvertierung.
- Flyway mit SQL-Migrationen `V<n>__name.sql`; bestehende Migrationen werden nie geändert.
- DTOs werden explizit in `api/Dtos.kt` gemappt.

## Konsequenzen

- `merge/ThreeWayMerge`, Import und Export arbeiten generisch über Tabellen-Metadaten, ohne Code-Generierung.
- Zeilen sind im Speicher `Map`s; eine neue Tabelle braucht Migration, `TableSpec`, DTO und Mapping.
- Ein Tabellen-Umbau geht in SQLite nur als Java-Migration ohne Transaktion.
