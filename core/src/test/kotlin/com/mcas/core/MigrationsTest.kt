package com.mcas.core

import com.mcas.core.store.Migrations
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MigrationsTest {
    @Test
    fun `semicolons in comments, literals and quoted names do not split`() {
        val script = """
            -- leading comment; with a semicolon and an apostrophe's
            CREATE TABLE a (
                x TEXT DEFAULT 'a;b''c', -- inner; comment
                "odd;name" INT, [also;odd] INT, `back;tick` INT
            );
            /* block; comment */
            CREATE INDEX i ON a (x);
            -- trailing comment only
        """.trimIndent()
        val statements = Migrations.split(script)
        assertEquals(2, statements.size, statements.toString())
        assertTrue(statements[0].startsWith("-- leading comment") && statements[0].endsWith(")"))
        assertTrue("'a;b''c'" in statements[0])
        assertEquals("/* block; comment */\nCREATE INDEX i ON a (x)", statements[1])
    }

    @Test
    fun `a trigger body stays one statement`() {
        val script = """
            CREATE TRIGGER t AFTER UPDATE ON a WHEN CASE WHEN 1 THEN 1 END BEGIN
                UPDATE a SET x = CASE WHEN x IS NULL THEN 'e;nd' ELSE x END;
                DELETE FROM b;
            END;
            CREATE TEMP TRIGGER u AFTER INSERT ON a BEGIN SELECT 1; END;
            SELECT 2
        """.trimIndent()
        val statements = Migrations.split(script)
        assertEquals(3, statements.size, statements.toString())
        assertTrue(statements[0].endsWith("END"))
        assertTrue(statements[1].startsWith("CREATE TEMP TRIGGER") && statements[1].endsWith("END"))
        assertEquals("SELECT 2", statements[2])
    }

    @Test
    fun `every script is found and splits into statements`() {
        assertEquals(Migrations.SCRIPTS.size, Migrations.LATEST)
        for (name in Migrations.SCRIPTS) {
            val statements = Migrations.split(Migrations.script(name))
            assertTrue(statements.isNotEmpty(), name)
            assertTrue(statements.none { it.endsWith(";") }, name)
        }
        // V1 creates the journal tables, each statement on its own.
        assertTrue(Migrations.split(Migrations.script("V1__core.sql")).size >= 30)
    }
}
