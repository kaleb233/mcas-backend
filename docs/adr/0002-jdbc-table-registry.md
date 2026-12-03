# 0002 – Schlanke JDBC-Schicht mit Tabellen-Registry statt ORM

- **Status:** angenommen; Ort und Migrationsregel geändert durch [0021](0021-standalone-core.md)
- **Datum:** 26.11.2026

> Nachtrag 03.12.2026: Registry, `RowStore` und `Values` liegen jetzt in `core` (`com.mcas.core.store`) hinter der
> SQL-Schnittstelle `Sql`, die Migrationen in `core/src/main/resources/db/migration/`. Ein Tabellen-Umbau geht als SQL
> nach dem Verfahren von SQLite (siehe [ADR 0021](0021-standalone-core.md)).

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
