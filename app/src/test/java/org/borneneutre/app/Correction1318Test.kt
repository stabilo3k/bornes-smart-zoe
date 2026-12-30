package org.borneneutre.app

import android.content.ContextWrapper
import java.io.File
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class Correction1318Test {
    private fun releve(id: String, r: Result) = Releve(id, "b1", "2026-12-30", r, "", false, DEFAULT_CAR)
    private fun dossier() = java.nio.file.Files.createTempDirectory("c1318").toFile()
    /** Rend l'écriture de [f] impossible : son fichier temporaire est un dossier non vide. */
    private fun bloquer(f: File) { File(f.path + ".tmp").mkdir(); File(f.path + ".tmp", "x").writeText("x") }

    // Annuler une correction du même jour rend le relevé d'origine, et il n'est plus masqué.
    @Test fun annuler_rend_le_releve_remplace() {
        val origine = releve("u1", Result.OK); val erreur = releve("u2", Result.REFUS)
        assertEquals(listOf(origine), Annulation.releves(listOf(erreur), "u2", listOf(origine)))
        assertEquals(setOf("ancien"), Annulation.masques(setOf("ancien", "u1"), listOf(origine)))
        assertEquals(listOf(origine), Annulation.releves(listOf(origine, erreur), "u2", emptyList()))
    }

    // Une écriture impossible lève une erreur et laisse l'ancien fichier entier.
    @Test fun ecriture_impossible_garde_l_ancien_fichier() {
        val f = File(dossier(), "a.json"); f.writeTextAtomic("ancien"); assertEquals("ancien", f.readText())
        bloquer(f)
        try { f.writeTextAtomic("nouveau"); fail("une IOException était attendue") } catch (_: IOException) {}
        assertEquals("ancien", f.readText())
    }

    @Test fun renommage_impossible_ne_tronque_rien() {
        val cible = File(dossier(), "b.json"); cible.mkdir(); File(cible, "x").writeText("intact")
        try { cible.writeTextAtomic("nouveau"); fail("une IOException était attendue") } catch (_: IOException) {}
        assertEquals("intact", File(cible, "x").readText())
    }

    // Stockage plein : saveUser ne ferme plus l'application et le dit au journal.
    @Test fun sauvegarde_impossible_sans_plantage() {
        val d = dossier(); val ctx = object : ContextWrapper(null) { override fun getFilesDir() = d }
        Store.saveUser(ctx, emptyList(), listOf(releve("u1", Result.OK)))
        val avant = File(d, "user_data.json").readText()
        bloquer(File(d, "user_data.json"))
        Store.saveUser(ctx, emptyList(), emptyList())
        assertEquals(avant, File(d, "user_data.json").readText())
        assertTrue(DiagLog.copyText().contains("Sauvegarde des relevés"))
    }

    // Fichier illisible : gardé de côté, et signalé au journal.
    @Test fun fichier_illisible_signale() {
        val d = dossier(); val ctx = object : ContextWrapper(null) { override fun getFilesDir() = d }
        File(d, "user_data.json").writeText("{coupé")
        assertTrue(Store.loadUser(ctx).second.isEmpty())
        assertEquals("{coupé", d.listFiles()!!.single { it.name.startsWith("user_data.json.corrompu-") }.readText())
        assertTrue(DiagLog.copyText().contains("Fichier de saisies illisible"))
    }

    // Les deux statuts d'échec relancent l'envoi au retour, au plus une fois toutes les 10 min.
    @Test fun reprise_au_retour() {
        val t = 10_000_000L
        for (s in listOf(Sync.STATUT_SANS_REPONSE, Sync.statutReseau("UnknownHostException"), "envoi en attente : 1 relevé(s) (HTTP 503)")) {
            assertTrue(Sync.aRelancer(s, t - 600_001L, t)); assertFalse(Sync.aRelancer(s, t - 60_000L, t))
        }
        assertFalse(Sync.aRelancer("envoi : rien à envoyer", 0L, t)); assertFalse(Sync.aRelancer("", 0L, t))
    }

    // Les lectures communautaires passent par les vues ; heure arrondie : « panne réglée » dans la même heure lève toujours la panne.
    @Test fun lectures_par_les_vues() {
        assertTrue(Sync.LIRE_ETATS.startsWith("etats_publics?")); assertTrue(Sync.LIRE_PASTILLES.startsWith("pastilles_dernier?")); assertTrue(Sync.LIRE_FICHES.startsWith("fiches_publiques?"))
        val src = listOf(File("src/main/java/org/borneneutre/app/Sync.kt"), File("app/src/main/java/org/borneneutre/app/Sync.kt")).first { it.isFile }.readText()
        assertFalse(Regex("\"(etats|pastilles)\\?select=").containsMatchIn(src)); assertFalse(src.contains("fiches?select=\$"))
        fun ligne(id: String, k: String) = "{\"client_id\":\"$id\",\"station_id\":\"b1\",\"kind\":\"$k\",\"level\":\"test\",\"car\":\"\",\"source\":\"\",\"created_at\":\"2026-12-30T14:00:00+00:00\"}"
        val panne = Sync.etatsFromRows("[${ligne("e1", EtatKind.PANNE.code)}]")
        assertEquals(1, Etats.shown(panne, "b1", emptyList()).size)
        assertTrue(Etats.shown(panne + Sync.etatsFromRows("[${ligne("e2", EtatKind.REPARE.code)}]"), "b1", emptyList()).isEmpty())
    }

    // Un échec passager de la sonde n'est jamais lu comme « colonnes absentes ».
    @Test fun sonde_non_concluante() {
        assertEquals(true, Sync.verdictV12(200, 200)); assertEquals(true, Sync.verdictV12(200, 401)); assertEquals(false, Sync.verdictV12(400, 200)); assertEquals(false, Sync.verdictV12(200, 400))
        assertNull(Sync.verdictV12(503, 200)); assertNull(Sync.verdictV12(200, 503)); assertNull(Sync.verdictV12(429, 200)); assertNull(Sync.verdictV12(400, 503))
    }
}
