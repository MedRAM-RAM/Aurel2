package com.aurel.home

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class JsonFileTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun oneStatePerFileAndEditsAreSaved() {
        val f = File(tmp.root, "a.json")
        JsonFile.of(f).edit { it.put("n", 1) }
        assertEquals(1, JsonFile.of(File(tmp.root, "a.json")).peek().getInt("n"))
        assertEquals(1, JSONObject(f.readText()).getInt("n"))
    }

    @Test fun aFailedEditChangesNothing() {
        val j = JsonFile.of(File(tmp.root, "b.json")); j.edit { it.put("n", 1) }
        assertThrows(IllegalStateException::class.java) { j.edit { it.put("n", 2); throw IllegalStateException() } }
        assertEquals(1, j.peek().getInt("n"))
    }

    @Test fun aCopyIsTheCallersOwn() {
        val j = JsonFile.of(File(tmp.root, "c.json")); j.edit { it.put("a", JSONArray().put(JSONObject().put("x", 1))) }
        j.copy().objects("a")[0].put("x", 2)
        assertEquals(1, j.peek().objects("a")[0].getInt("x"))
    }

    @Test fun oldArrayFilesAndDamagedOnes() {
        val old = File(tmp.root, "d.json").apply { writeText("""[{"id":"1"}]""") }
        assertEquals("1", JsonFile.of(old).peek().objects(JsonFile.ITEMS)[0].getString("id"))
        val bad = File(tmp.root, "e.json").apply { writeText("{\"x\":") }
        assertEquals(0, JsonFile.of(bad).peek().length())
        assertTrue(tmp.root.list()!!.any { it.startsWith("e.json") && it.endsWith(".bad") })
    }
}
