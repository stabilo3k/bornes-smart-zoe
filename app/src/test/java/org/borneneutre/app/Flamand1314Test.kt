package org.borneneutre.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.3.14 : la clé de l'interrupteur flamand en Boolean ne doit jamais être lue comme un Long par la purge du cache (plantage de la 1.3.13, constat N54A-01). */
class Flamand1314Test {
    private val jour = 24L * 3600 * 1000
    private val now = 1_000_000_000_000L

    @Test fun cleBooleenneAncienneNestJamaisPurgeeNiLue() {
        val all: Map<String, Any?> = mapOf("fl_on" to true, "fl_51.00_4.00" to now - 10 * jour)
        assertEquals(listOf("fl_51.00_4.00"), Flanders.clesAPurger(all, now))
    }
    @Test fun cacheRecentConserve() {
        assertTrue(Flanders.clesAPurger(mapOf("fl_51.00_4.00" to now - 6 * jour), now).isEmpty())
    }
    @Test fun valeursAutresTypesIgnorees() {
        assertTrue(Flanders.clesAPurger(mapOf("fl_x" to "texte", "fl_y" to 3, "fl_z" to false), now).isEmpty())
    }
    @Test fun nouvelleCleHorsPrefixe() {
        assertTrue(!Flanders.CLE_ACTIF.startsWith("fl_"))
    }
    @Test fun ancienneValeurLue() {
        assertEquals(true, Flanders.ancienneValeur(mapOf("fl_on" to true)))
        assertEquals(false, Flanders.ancienneValeur(mapOf("fl_on" to false)))
        assertNull(Flanders.ancienneValeur(mapOf("fl_on" to 1L)))
        assertNull(Flanders.ancienneValeur(emptyMap<String, Any?>()))
    }
}
