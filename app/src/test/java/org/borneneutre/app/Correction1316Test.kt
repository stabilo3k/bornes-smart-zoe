package org.borneneutre.app

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class Correction1316Test {
    @Test fun une_ligne_refusee_ne_bloque_pas_les_suivantes() {
        val rows = JSONArray(); listOf("a", "b", "c").forEach { rows.put(JSONObject().put("client_id", it)) }
        val rls = "{\"code\":\"42501\",\"message\":\"new row violates row-level security policy\"}"
        val done = Sync.upload(rows) { body -> if (body.contains("\"a\"")) Sync.classify(401, rls) else 201 }
        assertEquals(setOf("b", "c"), done)
    }
    @Test fun plafond_quotidien_arrete_toujours() = assertEquals(-1, Sync.classify(400, "{\"code\":\"P0001\",\"message\":\"limite quotidienne atteinte\"}"))
}
