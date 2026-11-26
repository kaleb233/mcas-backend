#!/usr/bin/env python3
"""Generates deterministic test fixtures that look like real MCAS Tracker app data.

Outputs (next to this script):
  app-backup-v1.db   - SQLite file with the Android app's Room schema v1 (like Settings -> Backup)
  app-export-v1.zip  - the same data as the app's CSV export v1 (like Settings -> CSV export)

The data contains planted patterns for the analysis phase:
  * meals with "Tomate" are followed by a "Flush" symptom tag 2-4 h later in ~70 % of cases
  * meals with "Kaese" are followed by "Juckreiz" 3-6 h later in ~40 % of cases
  * "Stress" days get "Bauchkraempfe" in ~50 % of cases
Plus CSV edge cases (commas, quotes, line breaks, umlauts, emoji), a custom drink without
container, an untimed day tag, a meal without foods and days without a daily log.

Usage: python3 fixtures/make_fixture.py
"""
import csv
import io
import json
import os
import random
import sqlite3
import uuid
import zipfile
from datetime import date, datetime, time, timedelta
from zoneinfo import ZoneInfo

HERE = os.path.dirname(os.path.abspath(__file__))
TZ = ZoneInfo("Europe/Berlin")
END = date(2026, 11, 20)
DAYS = 120
rnd = random.Random(20261120)

SCHEMA = [
    "CREATE TABLE IF NOT EXISTS `containers` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `volumeMl` INTEGER NOT NULL, `sortOrder` INTEGER NOT NULL, `isActive` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `synced` INTEGER NOT NULL, PRIMARY KEY(`id`))",
    "CREATE TABLE IF NOT EXISTS `drink_entries` (`id` TEXT NOT NULL, `date` TEXT NOT NULL, `timestamp` INTEGER NOT NULL, `containerId` TEXT, `volumeMl` INTEGER NOT NULL, `isNight` INTEGER NOT NULL, `comment` TEXT, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `synced` INTEGER NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`containerId`) REFERENCES `containers`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL )",
    "CREATE INDEX IF NOT EXISTS `index_drink_entries_date` ON `drink_entries` (`date`)",
    "CREATE INDEX IF NOT EXISTS `index_drink_entries_containerId` ON `drink_entries` (`containerId`)",
    "CREATE TABLE IF NOT EXISTS `daily_logs` (`id` TEXT NOT NULL, `date` TEXT NOT NULL, `weightMorningKg` REAL, `weightEveningKg` REAL, `energyLevel` INTEGER, `sleepStartTime` INTEGER, `firstDrinkTime` INTEGER, `urinVolumeMl` INTEGER, `urinSG` REAL, `comment` TEXT, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `synced` INTEGER NOT NULL, PRIMARY KEY(`id`))",
    "CREATE UNIQUE INDEX IF NOT EXISTS `index_daily_logs_date` ON `daily_logs` (`date`)",
    "CREATE TABLE IF NOT EXISTS `food_items` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `isProteinRich` INTEGER NOT NULL, `isHistamineRich` INTEGER NOT NULL, `category` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `synced` INTEGER NOT NULL, PRIMARY KEY(`id`))",
    "CREATE TABLE IF NOT EXISTS `meal_entries` (`id` TEXT NOT NULL, `date` TEXT NOT NULL, `timestamp` INTEGER NOT NULL, `size` TEXT NOT NULL, `comment` TEXT, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `synced` INTEGER NOT NULL, PRIMARY KEY(`id`))",
    "CREATE INDEX IF NOT EXISTS `index_meal_entries_date` ON `meal_entries` (`date`)",
    "CREATE TABLE IF NOT EXISTS `meal_food_cross_ref` (`mealEntryId` TEXT NOT NULL, `foodItemId` TEXT NOT NULL, PRIMARY KEY(`mealEntryId`, `foodItemId`), FOREIGN KEY(`mealEntryId`) REFERENCES `meal_entries`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , FOREIGN KEY(`foodItemId`) REFERENCES `food_items`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
    "CREATE INDEX IF NOT EXISTS `index_meal_food_cross_ref_foodItemId` ON `meal_food_cross_ref` (`foodItemId`)",
    "CREATE TABLE IF NOT EXISTS `tags` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `category` TEXT NOT NULL, `color` TEXT, `sortOrder` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `synced` INTEGER NOT NULL, PRIMARY KEY(`id`))",
    "CREATE TABLE IF NOT EXISTS `day_tags` (`id` TEXT NOT NULL, `date` TEXT NOT NULL, `tagId` TEXT NOT NULL, `timestamp` INTEGER, `comment` TEXT, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `synced` INTEGER NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`tagId`) REFERENCES `tags`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
    "CREATE INDEX IF NOT EXISTS `index_day_tags_date` ON `day_tags` (`date`)",
    "CREATE INDEX IF NOT EXISTS `index_day_tags_tagId` ON `day_tags` (`tagId`)",
    "CREATE TABLE IF NOT EXISTS `medication_defs` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `unit` TEXT NOT NULL, `defaultDose` REAL, `sortOrder` INTEGER NOT NULL, `isActive` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `synced` INTEGER NOT NULL, PRIMARY KEY(`id`))",
    "CREATE TABLE IF NOT EXISTS `medication_entries` (`id` TEXT NOT NULL, `date` TEXT NOT NULL, `timestamp` INTEGER NOT NULL, `medicationDefId` TEXT NOT NULL, `dose` REAL, `comment` TEXT, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `synced` INTEGER NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`medicationDefId`) REFERENCES `medication_defs`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
    "CREATE INDEX IF NOT EXISTS `index_medication_entries_date` ON `medication_entries` (`date`)",
    "CREATE INDEX IF NOT EXISTS `index_medication_entries_medicationDefId` ON `medication_entries` (`medicationDefId`)",
    "CREATE TABLE IF NOT EXISTS `night_entries` (`id` TEXT NOT NULL, `date` TEXT NOT NULL, `wakeTime` INTEGER NOT NULL, `drinkVolumeMl` INTEGER, `comment` TEXT, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `synced` INTEGER NOT NULL, PRIMARY KEY(`id`))",
    "CREATE INDEX IF NOT EXISTS `index_night_entries_date` ON `night_entries` (`date`)",
    "CREATE TABLE room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)",
    "INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, 'fixture-v1')",
    "CREATE TABLE android_metadata (locale TEXT)",
    "INSERT INTO android_metadata VALUES ('de_DE')",
]

# Column order of the app's CSV export v1 (CsvExporter.kt).
CSV_COLUMNS = {
    "containers": ["id", "name", "volumeMl", "sortOrder", "isActive", "createdAt", "updatedAt", "synced"],
    "drink_entries": ["id", "date", "timestamp", "containerId", "volumeMl", "isNight", "comment", "createdAt", "updatedAt", "synced"],
    "daily_logs": ["id", "date", "weightMorningKg", "weightEveningKg", "energyLevel", "sleepStartTime", "firstDrinkTime",
                   "urinVolumeMl", "urinSG", "comment", "createdAt", "updatedAt", "synced"],
    "food_items": ["id", "name", "isProteinRich", "isHistamineRich", "category", "createdAt", "updatedAt", "synced"],
    "meal_entries": ["id", "date", "timestamp", "size", "comment", "createdAt", "updatedAt", "synced"],
    "meal_food_cross_ref": ["mealEntryId", "foodItemId"],
    "tags": ["id", "name", "category", "color", "sortOrder", "createdAt", "updatedAt", "synced"],
    "day_tags": ["id", "date", "tagId", "timestamp", "comment", "createdAt", "updatedAt", "synced"],
    "medication_defs": ["id", "name", "unit", "defaultDose", "sortOrder", "isActive", "createdAt", "updatedAt", "synced"],
    "medication_entries": ["id", "date", "timestamp", "medicationDefId", "dose", "comment", "createdAt", "updatedAt", "synced"],
    "night_entries": ["id", "date", "wakeTime", "drinkVolumeMl", "comment", "createdAt", "updatedAt", "synced"],
}
BOOL_COLUMNS = {"isActive", "isNight", "isProteinRich", "isHistamineRich", "synced"}


def uid():
    return str(uuid.UUID(int=rnd.getrandbits(128), version=4))


def ms(d, hh, mm):
    return int(datetime.combine(d, time(hh % 24, mm), TZ).timestamp() * 1000)


def main():
    start = END - timedelta(days=DAYS - 1)
    catalog_time = ms(start - timedelta(days=30), 9, 0)
    rows = {name: [] for name in CSV_COLUMNS}

    def add(table, **values):
        values.setdefault("synced", False)
        rows[table].append(values)
        return values

    containers = {}
    for name, volume in [("Glas", 250), ("Flasche", 500), ("Tasse", 200), ("Becher", 300)]:
        containers[name] = add("containers", id=uid(), name=name, volumeMl=volume, sortOrder=0, isActive=True,
                               createdAt=catalog_time, updatedAt=catalog_time)["id"]

    foods = {}
    for name, category, protein, histamine in [
        ("Reis", "GRAIN", False, False), ("Haehnchen", "MEAT", True, False), ("Zucchini", "VEGETABLE", False, False),
        ("Kartoffel", "VEGETABLE", False, False), ("Haferflocken", "GRAIN", False, False), ("Apfel", "FRUIT", False, False),
        ("Birne", "FRUIT", False, False), ("Tomate", "VEGETABLE", False, True), ("Kaese", "DAIRY", True, True),
        ("Spinat", "VEGETABLE", False, True), ("Brot", "GRAIN", False, False), ("Ei", "OTHER", True, False),
        ("Lachs", "FISH", True, True), ("Schokolade", "SWEET", False, True), ("Banane", "FRUIT", False, True),
        ("Moehre", "VEGETABLE", False, False), ("Nudeln", "GRAIN", False, False), ("Pute", "MEAT", True, False),
        ("Quark", "DAIRY", True, False), ("Gurke", "VEGETABLE", False, False),
    ]:
        foods[name] = add("food_items", id=uid(), name=name, isProteinRich=protein, isHistamineRich=histamine,
                          category=category, createdAt=catalog_time, updatedAt=catalog_time)["id"]

    tags = {}
    for name, category in [
        ("Stress", "TRIGGER"), ("Schlafmangel", "TRIGGER"), ("Hitze", "ENVIRONMENT"), ("Parfum", "ENVIRONMENT"),
        ("Spaziergang", "ACTIVITY"), ("Sport", "ACTIVITY"), ("Flush", "SYMPTOM"), ("Juckreiz", "SYMPTOM"),
        ("Kopfschmerz", "SYMPTOM"), ("Bauchkraempfe", "SYMPTOM"), ("Herzrasen", "SYMPTOM"), ("Brain Fog", "SYMPTOM"),
        ("Arzttermin", "OTHER"),
    ]:
        tags[name] = add("tags", id=uid(), name=name, category=category, color=None, sortOrder=0,
                         createdAt=catalog_time, updatedAt=catalog_time)["id"]

    meds = {}
    for name, unit, dose in [("Cetirizin", "mg", 10.0), ("Famotidin", "mg", 20.0), ("Cromoglicinsaeure", "mg", 200.0),
                             ("Vitamin C", "mg", 500.0), ("Ketotifen", "mg", 1.0)]:
        meds[name] = add("medication_defs", id=uid(), name=name, unit=unit, defaultDose=dose, sortOrder=0, isActive=True,
                         createdAt=catalog_time, updatedAt=catalog_time)["id"]

    meal_slots = [(7, "LARGE"), (12, "LARGE"), (18, "LARGE")]
    breakfast = ["Haferflocken", "Apfel", "Birne", "Banane", "Brot", "Quark", "Ei"]
    mains = ["Reis", "Haehnchen", "Zucchini", "Kartoffel", "Nudeln", "Pute", "Moehre", "Gurke", "Spinat", "Lachs", "Brot"]

    for offset in range(DAYS):
        d = start + timedelta(days=offset)
        iso = d.isoformat()
        symptoms = []  # (tag name, timestamp)
        stress = rnd.random() < 0.2
        day_tags = []
        if stress:
            day_tags.append(("Stress", ms(d, rnd.randint(8, 16), rnd.randint(0, 59))))
            if rnd.random() < 0.5:
                symptoms.append(("Bauchkraempfe", ms(d, rnd.randint(14, 20), rnd.randint(0, 59))))
        if rnd.random() < 0.1:
            day_tags.append(("Schlafmangel", ms(d, 7, 30)))
        if rnd.random() < 0.15:
            day_tags.append(("Spaziergang", ms(d, rnd.randint(15, 18), 0)))
        if rnd.random() < 0.06:
            symptoms.append(("Kopfschmerz", ms(d, rnd.randint(9, 20), rnd.randint(0, 59))))
        if rnd.random() < 0.03:
            symptoms.append(("Herzrasen", ms(d, rnd.randint(9, 20), rnd.randint(0, 59))))

        for hour, size in meal_slots + ([(15, "SNACK")] if rnd.random() < 0.4 else []):
            ts = ms(d, hour, rnd.randint(0, 45))
            if size == "SNACK":
                names = rnd.sample(["Apfel", "Banane", "Schokolade", "Gurke", "Brot"], 1)
            elif hour == 7:
                names = rnd.sample(breakfast, rnd.randint(2, 3))
            else:
                names = rnd.sample(mains, rnd.randint(2, 4))
                if rnd.random() < 0.15:
                    names.append("Tomate")
                if rnd.random() < 0.18:
                    names.append("Kaese")
            meal = add("meal_entries", id=uid(), date=iso, timestamp=ts, size=size, comment=None, createdAt=ts, updatedAt=ts)
            for name in sorted(set(names)):
                rows["meal_food_cross_ref"].append({"mealEntryId": meal["id"], "foodItemId": foods[name]})
            if "Tomate" in names and rnd.random() < 0.7:
                symptoms.append(("Flush", ts + rnd.randint(120, 240) * 60_000))
            if "Kaese" in names and rnd.random() < 0.4:
                symptoms.append(("Juckreiz", ts + rnd.randint(180, 360) * 60_000))

        for name, ts in day_tags + symptoms:
            tag_date = datetime.fromtimestamp(ts / 1000, TZ).date().isoformat()
            add("day_tags", id=uid(), date=tag_date, tagId=tags[name], timestamp=ts, comment=None, createdAt=ts, updatedAt=ts)

        first_drink = None
        for _ in range(rnd.randint(6, 10)):
            name = rnd.choice(list(containers))
            volume = {"Glas": 250, "Flasche": 500, "Tasse": 200, "Becher": 300}[name]
            ts = ms(d, rnd.randint(7, 21), rnd.randint(0, 59))
            first_drink = ts if first_drink is None else min(first_drink, ts)
            add("drink_entries", id=uid(), date=iso, timestamp=ts, containerId=containers[name], volumeMl=volume,
                isNight=False, comment=None, createdAt=ts, updatedAt=ts)

        for _ in range(rnd.choice([0, 0, 1, 1, 2])):
            ts = ms(d, rnd.randint(1, 5), rnd.randint(0, 59))
            volume = rnd.choice([None, 100, 150, 200])
            add("night_entries", id=uid(), date=iso, wakeTime=ts, drinkVolumeMl=volume, comment=None, createdAt=ts, updatedAt=ts)

        for name, hour, dose in [("Cetirizin", 8, 10.0), ("Famotidin", 8, 20.0), ("Cetirizin", 20, 10.0)]:
            ts = ms(d, hour, rnd.randint(0, 20))
            add("medication_entries", id=uid(), date=iso, timestamp=ts, medicationDefId=meds[name], dose=dose,
                comment=None, createdAt=ts, updatedAt=ts)
        if offset >= 60:
            for hour in (7, 12, 17, 22):
                ts = ms(d, hour, rnd.randint(0, 15))
                add("medication_entries", id=uid(), date=iso, timestamp=ts, medicationDefId=meds["Cromoglicinsaeure"],
                    dose=200.0, comment=None, createdAt=ts, updatedAt=ts)

        if offset % 17 == 5:
            continue  # some days have entries but no daily log, like in the app
        reactions = len(symptoms)
        energy = max(-3, min(3, round(rnd.gauss(1.2 - 0.9 * reactions - (0.8 if stress else 0), 0.8))))
        evening_ts = ms(d, 22, 0)
        add("daily_logs", id=uid(), date=iso,
            weightMorningKg=round(rnd.gauss(62.0, 0.6), 1),
            weightEveningKg=round(rnd.gauss(62.8, 0.6), 1) if rnd.random() < 0.6 else None,
            energyLevel=energy, sleepStartTime=ms(d, 23, rnd.randint(0, 50)), firstDrinkTime=None,
            urinVolumeMl=rnd.choice([None, rnd.randint(1100, 2100)]),
            urinSG=rnd.choice([1.005, 1.010, 1.015, 1.020, 1.025]),
            comment=None, createdAt=ms(d, 7, 5), updatedAt=evening_ts)

    # Edge cases the importer must survive.
    last = END.isoformat()
    log = next(r for r in rows["daily_logs"] if r["date"] == last)
    log["comment"] = 'Viel "Stress", Kopfweh\nabends besser – Ärger mit Büro 😅'
    rows["drink_entries"].append({"id": uid(), "date": last, "timestamp": ms(END, 16, 30), "containerId": None,
                                  "volumeMl": 330, "isNight": False, "comment": "Kräutertee, ungesüßt",
                                  "createdAt": ms(END, 16, 30), "updatedAt": ms(END, 16, 31), "synced": False})
    rows["meal_entries"].append({"id": uid(), "date": last, "timestamp": ms(END, 21, 0), "size": "SNACK",
                                 "comment": "nur Wasser, \"nichts\" gegessen", "createdAt": ms(END, 21, 0),
                                 "updatedAt": ms(END, 21, 0), "synced": False})
    rows["day_tags"].append({"id": uid(), "date": last, "tagId": tags["Arzttermin"], "timestamp": None,
                             "comment": "Allergologie, Tryptase abgenommen", "createdAt": ms(END, 10, 0),
                             "updatedAt": ms(END, 10, 0), "synced": False})

    write_db(rows)
    write_zip(rows)
    counts = {t: len(r) for t, r in rows.items()}
    print(json.dumps(counts, indent=2))


def write_db(rows):
    path = os.path.join(HERE, "app-backup-v1.db")
    if os.path.exists(path):
        os.remove(path)
    conn = sqlite3.connect(path)
    conn.execute("PRAGMA journal_mode=DELETE")
    for statement in SCHEMA:
        conn.execute(statement)
    for table, columns in CSV_COLUMNS.items():
        placeholders = ",".join("?" for _ in columns)
        for row in rows[table]:
            values = [int(row[c]) if c in BOOL_COLUMNS else row[c] for c in columns]
            conn.execute(f"INSERT INTO `{table}` ({','.join(columns)}) VALUES ({placeholders})", values)
    conn.execute("PRAGMA user_version = 1")
    conn.commit()
    conn.execute("VACUUM")
    conn.close()


def csv_value(column, value):
    if value is None:
        return ""
    if column in BOOL_COLUMNS:
        return "true" if value else "false"
    return str(value)


def write_zip(rows):
    path = os.path.join(HERE, "app-export-v1.zip")
    exported_at = int(datetime.combine(END, time(22, 30), TZ).timestamp() * 1000)
    with zipfile.ZipFile(path, "w", zipfile.ZIP_DEFLATED) as archive:
        info = zipfile.ZipInfo("metadata.json", date_time=(2026, 11, 20, 22, 30, 0))
        archive.writestr(info, json.dumps({"version": 1, "exportedAt": str(exported_at)}, separators=(",", ":")))
        for table, columns in CSV_COLUMNS.items():
            if not rows[table]:
                continue
            buffer = io.StringIO()
            writer = csv.writer(buffer, lineterminator="\n", quoting=csv.QUOTE_MINIMAL)
            writer.writerow(columns)
            for row in rows[table]:
                writer.writerow([csv_value(c, row.get(c)) for c in columns])
            info = zipfile.ZipInfo(f"{table}.csv", date_time=(2026, 11, 20, 22, 30, 0))
            archive.writestr(info, buffer.getvalue())


if __name__ == "__main__":
    main()
