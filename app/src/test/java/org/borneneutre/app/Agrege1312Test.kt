package org.borneneutre.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.3.12 : lignes agrégées de la vue releves_agreges → relevés de synthèse (mois seulement), moins les relevés propres déjà contenus dans le groupe ; lignes individuelles inchangées. */
class Agrege1312Test {
    private fun ligne(sid: String, res: String, n: Int, kw: String = "null", motif: String = "", dernier: String = "2026-12") =
        """{"station_id":"$sid","station_name":"B","lat":50.88,"lon":4.33,"current":"AC","car":"Smart EQ fortwo","result":"$res","motif":"$motif","remote":false,"hors_hyp":false,"n":$n,"kw_max":$kw,"dernier":"$dernier"}"""
    private fun json(vararg l: String) = "[" + l.joinToString(",") + "]"

    @Test fun nRelevesDeSyntheseDatesDuMois() {
        val (st, rl) = Sync.fromRows(json(ligne("s1", "REFUS", 3, kw = "7.4", motif = "voyant")), emptySet(), emptySet())
        assertEquals(3, rl.size); assertEquals(1, st.size)
        assertTrue(rl.all { it.ts == "2026-12" && it.result == Result.REFUS && it.motif == "voyant" })
        assertEquals(7.4, rl[0].kw!!, 0.001); assertNull(rl[1].kw)
        assertEquals(3, rl.map { it.id }.toSet().size)
    }

    @Test fun lesRelevesPropresSontRetires() {
        val own = listOf(
            Releve("m1", "s1", "2026-12-01", Result.REFUS, "", false, "Smart EQ fortwo", false, null, "voyant"),
            Releve("m2", "s1", "2026-12-02", Result.REFUS, "", false, "Smart EQ fortwo", false, null, "voyant"),
            Releve("m3", "s1", "2026-12-02", Result.OK, "", false, "Smart EQ fortwo"),
            Releve("seed1", "s1", "2026-11-01", Result.REFUS, "", true, "Smart EQ fortwo", false, null, "voyant")
        )
        val propres = Sync.ownCounts(own, setOf("m1", "m2", "seed1"))
        assertEquals(2, propres[Sync.groupKey("s1", "Smart EQ fortwo", "REFUS", "voyant", false, false)])
        val (_, rl) = Sync.fromRows(json(ligne("s1", "REFUS", 3, motif = "voyant")), emptySet(), emptySet(), propres)
        assertEquals(1, rl.size)
    }

    @Test fun unSeulRelevePropreParBorneModeleEtJour() {
        val own = listOf(
            Releve("a", "s1", "2026-12-02", Result.REFUS, "", false, "Smart EQ fortwo"),
            Releve("b", "s1", "2026-12-02", Result.OK, "", false, "Smart EQ fortwo")
        )
        val propres = Sync.ownCounts(own, setOf("a", "b"))
        assertNull(propres[Sync.groupKey("s1", "Smart EQ fortwo", "REFUS", "", false, false)])
        assertEquals(1, propres[Sync.groupKey("s1", "Smart EQ fortwo", "OK", "", false, false)])
    }

    @Test fun lignesIndividuellesInchangees() {
        val row = """{"client_id":"x","station_id":"s1","station_name":"B","lat":50.88,"lon":4.33,"current":"AC","result":"OK","car":"Smart EQ fortwo","ts":"2026-11-27"}"""
        val (_, rl) = Sync.fromRows("[$row]", emptySet(), emptySet())
        assertEquals(1, rl.size); assertEquals("2026-11-27", rl[0].ts); assertEquals("x", rl[0].id)
    }
}
