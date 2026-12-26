package com.mcas.core.store

/**
 * The schema on the phone (ADR 0021): the server's Flyway scripts, applied in order by this runner. The version is
 * kept in `PRAGMA user_version`, and `PRAGMA application_id` marks the file as an MCAS database. A new migration is a
 * new SQL file added to [SCRIPTS]; existing files never change (Flyway checks their checksums on the server).
 */
object Migrations {
    val SCRIPTS: List<String> = listOf(
        "V1__core.sql",
        "V2__symptoms_episodes.sql",
        "V3__challenges_schedules.sql",
        "V4__labs_attachments.sql",
        "V5__vitals_stand_tests.sql",
        "V6__profile.sql",
        "V7__devices.sql",
        "V8__sync.sql",
        "V9__standing_medication.sql",
        "V10__evening.sql",
        "V11__trials.sql",
    )

    /** The schema version this code reads and writes. */
    val LATEST: Int get() = SCRIPTS.size

    /** "MCAS" in ASCII, stored in the SQLite header. */
    const val APPLICATION_ID: Int = 0x4D434153

    fun version(sql: Sql): Int = sql.queryOne("PRAGMA user_version") { it.getInt(1) } ?: 0

    fun applicationId(sql: Sql): Int = sql.queryOne("PRAGMA application_id") { it.getInt(1) } ?: 0

    /** The text of the migration script [name] (from this jar's resources). */
    fun script(name: String): String =
        Migrations::class.java.getResourceAsStream("/db/migration/$name")?.use { it.readBytes().decodeToString() }
            ?: error("migration $name is missing")

    /**
     * Brings the database behind [sql] to [target]. Each script runs in its own transaction, which also stores its
     * version, so an interrupted upgrade resumes with the first script it did not finish. As SQLite prescribes for
     * schema changes, foreign keys are off while a script runs and checked before it commits: a script that would
     * leave rows pointing nowhere is rolled back and the file keeps its version. [sql] must not be inside a
     * transaction: SQLite ignores switching foreign keys in one.
     */
    fun migrate(sql: Sql, target: Int = LATEST) {
        require(target in 0..LATEST) { "unknown schema version $target" }
        val found = check(sql)
        if (found >= target) return
        val foreignKeys = sql.queryOne("PRAGMA foreign_keys") { it.getInt(1) } ?: 0
        sql.exec("PRAGMA foreign_keys = OFF")
        try {
            for (version in found + 1..target) {
                val statements = split(script(SCRIPTS[version - 1]))
                sql.exec("BEGIN IMMEDIATE")
                try {
                    for (statement in statements) sql.exec(statement)
                    val violation = sql.queryOne("PRAGMA foreign_key_check") { it.getString(1) }
                    if (violation != null) {
                        throw SchemaException.Broken("rows in $violation refer to missing rows; version $version not applied")
                    }
                    sql.exec("PRAGMA application_id = $APPLICATION_ID")
                    sql.exec("PRAGMA user_version = $version")
                    sql.exec("COMMIT")
                } catch (t: Throwable) {
                    runCatching { sql.exec("ROLLBACK") }
                    throw t
                }
            }
        } finally {
            sql.exec("PRAGMA foreign_keys = $foreignKeys")
        }
    }

    /**
     * The version of the database behind [sql]: 0 for an empty file. Fails for a file of another application, an
     * unmarked file that already has tables (a server database, for example) or a newer schema.
     */
    fun check(sql: Sql): Int {
        val id = applicationId(sql)
        val version = version(sql)
        if (id != APPLICATION_ID) {
            val empty = id == 0 && version == 0 && sql.query("SELECT 1 FROM sqlite_master LIMIT 1") { true }.isEmpty()
            if (!empty) throw SchemaException.Foreign(id)
        }
        if (version > LATEST) throw SchemaException.Newer(version, LATEST)
        return version
    }

    /**
     * The statements of [script], each with its own text: split at semicolons outside comments, string literals,
     * quoted identifiers and trigger bodies. Parts with nothing but comments and whitespace are dropped.
     */
    fun split(script: String): List<String> {
        val statements = mutableListOf<String>()
        val words = mutableListOf<String>()
        var start = 0
        var hasToken = false
        var depth = 0
        var i = 0

        fun finish(end: Int) {
            if (hasToken) statements += script.substring(start, end).trim()
            start = end + 1
            hasToken = false
            words.clear()
            depth = 0
        }

        fun isTrigger(): Boolean {
            if (words.firstOrNull() != "CREATE") return false
            val next = words.drop(1).dropWhile { it == "TEMP" || it == "TEMPORARY" }
            return next.firstOrNull() == "TRIGGER"
        }

        while (i < script.length) {
            val c = script[i]
            when {
                c == '-' && script.startsWith("--", i) -> {
                    i = script.indexOf('\n', i).let { if (it < 0) script.length else it }
                    continue
                }
                c == '/' && script.startsWith("/*", i) -> {
                    i = script.indexOf("*/", i + 2).let { if (it < 0) script.length else it + 2 }
                    continue
                }
                c == '\'' || c == '"' || c == '`' || c == '[' -> {
                    val close = if (c == '[') ']' else c
                    var j = i + 1
                    while (j < script.length) {
                        if (script[j] == close) {
                            // A doubled quote is an escaped quote inside the literal.
                            if (close != ']' && j + 1 < script.length && script[j + 1] == close) {
                                j += 2
                                continue
                            }
                            break
                        }
                        j++
                    }
                    hasToken = true
                    i = j + 1
                    continue
                }
                c == ';' -> {
                    if (depth == 0) finish(i)
                    i++
                    continue
                }
                c.isLetter() || c == '_' -> {
                    var j = i
                    while (j < script.length && (script[j].isLetterOrDigit() || script[j] == '_')) j++
                    val word = script.substring(i, j).uppercase()
                    if (words.size < 4) words += word
                    if (isTrigger()) {
                        when (word) {
                            "BEGIN", "CASE" -> depth++
                            "END" -> depth--
                        }
                    }
                    hasToken = true
                    i = j
                    continue
                }
                !c.isWhitespace() -> hasToken = true
            }
            i++
        }
        if (hasToken) statements += script.substring(start).trim()
        return statements
    }
}

/** The database cannot be used by this code. */
sealed class SchemaException(message: String) : IllegalStateException(message) {
    /** Written by a newer app: [found] is above [supported]. */
    class Newer(val found: Int, val supported: Int) : SchemaException("schema version $found is newer than $supported")

    /** Not an MCAS database (another application id, or tables without one). */
    class Foreign(val applicationId: Int) : SchemaException("not an MCAS database (application_id $applicationId)")

    /** The data breaks the schema's rules. */
    class Broken(message: String) : SchemaException(message)
}
