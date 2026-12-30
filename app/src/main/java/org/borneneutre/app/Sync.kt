package org.borneneutre.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

/**
 * Relevés partagés (Supabase). Seuls partent : la borne (nom, position de la borne), le résultat, la date, le modèle de voiture
 * et un identifiant aléatoire de téléphone (anti-abus). Jamais la position GPS de l'utilisateur ni son identité.
 */
object Sync {
    const val URL = "https://evvoufjrzejumdpjgoek.supabase.co"
    const val KEY = "sb_publishable_phgSpnbZ0xQSz93hzalZ9A_mWcgPrmx" // clé publique par conception ; l'accès est limité par les règles de la base

    fun deviceId(ctx: Context): String {
        val p = ctx.getSharedPreferences("prefs", Context.MODE_PRIVATE)
        return p.getString("device", null) ?: UUID.randomUUID().toString().also { p.edit().putString("device", it).apply() }
    }

    fun loadSynced(ctx: Context): Set<String> {
        val p = ctx.getSharedPreferences("prefs", Context.MODE_PRIVATE)
        // Version 1.0 : les anciennes versions marquaient « envoyé » des relevés refusés (base absente) ; on renvoie tout une fois (doublons ignorés par le serveur).
        if (!p.getBoolean("sync_reset_v10", false)) p.edit().remove("synced").putBoolean("sync_reset_v10", true).apply()
        return p.getStringSet("synced", emptySet()) ?: emptySet()
    }

    fun saveSynced(ctx: Context, ids: Set<String>) {
        ctx.getSharedPreferences("prefs", Context.MODE_PRIVATE).edit().putStringSet("synced", ids).apply()
    }

    /** Lignes à envoyer pour les relevés de l'utilisateur qui n'ont pas encore été envoyés. */
    fun toRows(releves: List<Releve>, stations: Map<String, Station>, device: String, alreadySent: Set<String>, withV12: Boolean = false): JSONArray {
        val out = JSONArray()
        for (r in releves) {
            if (r.id in alreadySent) continue
            val s = stations[r.stationId] ?: continue
            if (s.kind == "privee") continue
            val car = canonicalCar(r.car) ?: continue
            out.put(
                JSONObject().put("client_id", r.id).put("device", device).put("station_id", s.id)
                    .put("station_name", s.name.take(120)).put("lat", s.lat).put("lon", s.lon)
                    .put("current", if (s.current in listOf("AC", "DC")) s.current else "?")
                    .put("result", r.result.name).put("car", car).put("ts", r.ts)
                    .also { if (r.remote) it.put("remote", true); if (r.kw != null) it.put("kw", r.kw); if (withV12 && r.motif.isNotBlank()) it.put("motif", r.motif); if (withV12 && r.demarrage.isNotBlank()) it.put("demarrage", r.demarrage) }
            )
        }
        return out
    }

    /** 1.3.12 : clé d'un GROUPE de la vue serveur releves_agreges (borne, modèle, résultat, motif, « à distance », « chargeur < 11 kW » : toujours faux pour les relevés de la 1.3.x). */
    internal fun groupKey(sid: String, car: String, res: String, motif: String, remote: Boolean, hors: Boolean): String =
        listOf(sid, car, res, motif.takeUnless { it == "null" } ?: "", remote.toString(), hors.toString()).joinToString("|")

    /** 1.3.12 : combien de relevés PROPRES (déjà envoyés) la vue agrégée contient par groupe, pour ne pas les compter deux fois. Comme la vue, un seul relevé par borne, modèle et jour (le dernier saisi). */
    fun ownCounts(own: List<Releve>, synced: Set<String>): Map<String, Int> {
        val last = LinkedHashMap<String, Releve>()
        for (r in own) {
            if (r.id !in synced || r.seed) continue
            val car = canonicalCar(r.car) ?: continue
            last[r.stationId + "\u0000" + car + "\u0000" + r.ts] = r
        }
        val m = HashMap<String, Int>()
        for (r in last.values) { val k = groupKey(r.stationId, canonicalCar(r.car) ?: continue, r.result.name, r.motif, r.remote, false); m[k] = (m[k] ?: 0) + 1 }
        return m
    }

    /** Relevés et bornes reçus du serveur ; les relevés déjà connus localement (mêmes identifiants) sont ignorés.
     *  1.3.12 : accepte aussi les lignes AGRÉGÉES de la vue releves_agreges (sans client_id, avec « n » et « dernier » = mois) : chacune devient n relevés de synthèse, datés du mois,
     *  moins ceux de l'utilisateur (propres) déjà contenus dans le groupe. */
    fun fromRows(json: String, knownReleveIds: Set<String>, knownStationIds: Set<String>, propres: Map<String, Int> = emptyMap()): Pair<List<Station>, List<Releve>> {
        val a = JSONArray(json)
        val st = LinkedHashMap<String, Station>()
        val rl = ArrayList<Releve>()
        for (i in 0 until a.length()) {
            val o = a.getJSONObject(i)
            val car = canonicalCar(o.optString("car", "")) ?: continue
            val agg = !o.has("client_id") && o.has("n")
            val sid = o.getString("station_id")
            val res = runCatching { Result.valueOf(o.getString("result")) }.getOrNull() ?: continue // résultat inconnu : ligne ignorée
            val motifBrut = o.optString("motif", "").takeUnless { it == "null" } ?: ""
            val remote = o.optBoolean("remote", false)
            val reps = if (agg) maxOf(0, o.optInt("n", 0).coerceAtMost(300) - (propres[groupKey(sid, car, res.name, motifBrut, remote, o.optBoolean("hors_hyp", false))] ?: 0)) else 1
            for (rep in 0 until reps) {
                val cid = if (agg) "agr|$sid|$car|${res.name}|$motifBrut|$remote|${o.optBoolean("hors_hyp", false)}|$rep" else o.getString("client_id")
                if (cid in knownReleveIds) continue
                if (sid !in knownStationIds && sid !in st)
                    st[sid] = Station(sid, o.optString("station_name", "Borne"), "", o.getDouble("lat"), o.getDouble("lon"), o.optString("current", "?"), "", "commu")
                val kwBrut = if (agg) (if (rep == 0) o.opt("kw_max") else null) else o.opt("kw")
                rl.add(Releve(cid, sid, if (agg) o.optString("dernier", "") else o.optString("ts", ""), res, "", false, car, remote,
                    if (kwBrut != null && kwBrut != JSONObject.NULL) (kwBrut as? Number)?.toDouble()?.takeIf { !it.isNaN() } else null,
                    motifBrut.takeIf { c -> motifLabel(c) != null } ?: ""))
            }
        }
        return Pair(st.values.toList(), rl)
    }

    /** 1.3.12 : lit la vue releves_agreges par pages de 1 000. null si la vue n'existe pas (le repli est alors la lecture de la table) ; lève une exception si le réseau échoue. */
    private fun fetchAgreges(): String? {
        val all = JSONArray()
        var offset = 0
        while (offset < 20000) {
            val r = call("releves_agreges?select=station_id,station_name,lat,lon,current,car,result,motif,remote,hors_hyp,n,kw_max,dernier&order=station_id.asc,car.asc,result.asc,motif.asc,remote.asc,hors_hyp.asc&limit=1000&offset=$offset", "GET", null)
            if (r.body == null) { DiagLog.add("lecture relevés agrégés : HTTP ${r.code}, repli sur la table"); return null }
            val page = JSONArray(r.body)
            for (k in 0 until page.length()) all.put(page.get(k))
            if (page.length() < 1000) break
            offset += 1000
        }
        DiagLog.add("lecture relevés agrégés : ${all.length()} groupes")
        return all.toString()
    }

    private class Resp(val code: Int, val body: String?, val err: String? = null)

    /** Code renvoyé à upload() : 2xx = envoyé ; [REJECTED] = ligne refusée définitivement (violation de contrainte, SQLSTATE 23xxx) ; tout autre = à réessayer plus tard. */
    internal const val REJECTED = 400
    /** Refus propre à UNE ligne (règle de sécurité de la ligne, colonne inconnue, contrôle du serveur hors plafond) : la ligne reste en attente, les suivantes partent. */
    internal const val LIGNE = 422
    internal fun classify(code: Int, err: String?): Int = when {
        code in 200..299 -> code
        code in 400..499 && err != null && Regex("\"code\"\\s*:\\s*\"2[23]").containsMatchIn(err) -> REJECTED // 22xxx = donnée mal formée (date, type), 23xxx = contrainte
        code in 400..499 && code != 408 && code != 429 && err != null && refusDeLigne(err) -> LIGNE
        else -> -1
    }

    /** Réseau, 5xx, clé refusée ou plafond quotidien = on s'arrête ; seul un refus qui tient à la ligne laisse passer les suivantes. */
    private fun refusDeLigne(err: String): Boolean {
        val c = Regex("\"code\"\\s*:\\s*\"([A-Z0-9]+)\"").find(err)?.groupValues?.get(1) ?: return false
        return when (c) {
            "42501" -> err.contains("row-level security")
            "PGRST204", "42703" -> true
            "P0001" -> listOf("quotidienne", "globale", "table pleine").none { err.contains(it) }
            else -> false
        }
    }

    private fun call(path: String, method: String, body: String?, prefer: String? = null): Resp {
        val c = URL("$URL/rest/v1/$path").openConnection() as HttpURLConnection
        c.requestMethod = method; c.connectTimeout = 8000; c.readTimeout = 15000
        c.setRequestProperty("apikey", KEY); c.setRequestProperty("Authorization", "Bearer $KEY")
        if (prefer != null) c.setRequestProperty("Prefer", prefer)
        if (body != null) { c.doOutput = true; c.setRequestProperty("Content-Type", "application/json"); c.outputStream.use { it.write(body.toByteArray()) } }
        val code = c.responseCode
        return if (code in 200..299) Resp(code, c.inputStream.bufferedReader().readText())
        else Resp(code, null, try { c.errorStream?.bufferedReader()?.readText() } catch (_: Exception) { null })
    }

    // ---- Colonnes « 1.2 » (motif du refus, pastille vue) : utilisées seulement si le serveur les a (SQL docs/SUPABASE-MAJ-1.2.sql). ----
    @Volatile private var v12At = 0L
    @Volatile private var v12Ok = false

    /** Sonde la base au plus une fois toutes les 6 h : vrai si les colonnes releves.motif et fiches.pastille existent, faux si le serveur dit qu'elles manquent (HTTP 400) ; ces champs restent alors sur le téléphone.
     *  1.3.18 : null si la réponse n'est pas concluante (réseau, 429, 5xx) : rien n'est mémorisé ni envoyé, sinon le relevé partirait sans son motif et serait marqué « envoyé » pour toujours. */
    fun probeV12(): Boolean? {
        val now = System.currentTimeMillis()
        if (now - v12At < 6L * 3600 * 1000) return v12Ok
        val verdict: Boolean? = try { verdictV12(call("releves?select=motif&limit=1", "GET", null).code, call("fiches?select=pastille&limit=1", "GET", null).code) } catch (_: Exception) { null }
        if (verdict == null) { DiagLog.add("sonde serveur 1.2 : réponse non concluante, envoi reporté"); return null }
        v12Ok = verdict; v12At = now
        if (!v12Ok) DiagLog.add("serveur 1.2 (motif, pastille) : absent, champs gardés sur le téléphone")
        return v12Ok
    }

    /** 2xx, 401 ou 403 des deux côtés = colonnes présentes (401/403 : lecture fermée) ; 400 d'un côté (colonne inconnue) = absentes ; tout autre code = non concluant. */
    internal fun verdictV12(codeReleves: Int, codeFiches: Int): Boolean? {
        fun presente(c: Int) = c in 200..299 || c == 401 || c == 403
        return when {
            presente(codeReleves) && presente(codeFiches) -> true
            (presente(codeReleves) || codeReleves == 400) && (presente(codeFiches) || codeFiches == 400) -> false
            else -> null
        }
    }

    // Les deux statuts gardent les mots « en attente » : ils déclenchent la reprise au retour dans l'application (aRelancer).
    internal const val STATUT_SANS_REPONSE = "envoi en attente : le serveur n'a pas répondu de façon concluante (nouvel essai au retour dans l'application)"
    internal fun statutReseau(erreur: String) = "réseau indisponible ($erreur) : envoi et lecture en attente"

    /** 1.3.18 : au retour dans l'application, un envoi resté « en attente » repart si la dernière tentative date de plus de 10 min. */
    internal fun aRelancer(statut: String, dernierEssai: Long, maintenant: Long): Boolean = statut.contains("en attente") && maintenant - dernierEssai > 600_000L

    /** Lignes refusées définitivement par le serveur lors du dernier envoi (violation de contrainte) : affiché à l'utilisateur. */
    @Volatile var rejected = 0

    /** État du dernier envoi, affiché à l'écran pour le diagnostic. */
    @Volatile var status: String = ""
    @Volatile private var lastCode: String = ""

    // Lectures communautaires par les vues publiques du serveur (jamais par les tables).
    internal const val LIRE_ETATS = "etats_publics?select=client_id,station_id,kind,level,car,source,created_at"
    internal const val LIRE_PASTILLES = "pastilles_dernier?select=client_id,station_id,code,tested,created_at"
    internal const val LIRE_FICHES = "fiches_publiques?select=client_id,station_id,station_name,lat,lon,points,plugs,kw,contact,pastille,created_at"

    private const val POST = "releves?on_conflict=client_id"
    private const val PREFER = "resolution=ignore-duplicates,return=minimal"

    /**
     * Envoi par petits lots. Si un lot échoue, ses lignes sont renvoyées une à une : une ligne qui viole une contrainte
     * de la base (code REJECTED) est écartée pour ne pas bloquer les autres ; toute autre erreur (réseau, limite anti-abus, 404, 429, 5xx)
     * arrête l'envoi sans rien marquer : reprise au prochain essai.
     */
    internal fun upload(rows: JSONArray, post: (String) -> Int): Set<String> {
        val done = HashSet<String>()
        fun ids(a: JSONArray) = (0 until a.length()).map { a.getJSONObject(it).getString("client_id") }
        var i = 0
        while (i < rows.length()) {
            val chunk = JSONArray(); for (k in i until minOf(i + 10, rows.length())) chunk.put(rows.get(k))
            i += 10
            val c = post(chunk.toString())
            if (c in 200..299) { done += ids(chunk); continue }
            for (k in 0 until chunk.length()) {
                val one = JSONArray().put(chunk.get(k))
                val c1 = post(one.toString())
                if (c1 == REJECTED) rejected++
                if (c1 in 200..299 || c1 == REJECTED) done += ids(one) else if (c1 != LIGNE) return done
            }
        }
        return done
    }

    /** Envoie les nouveaux relevés puis télécharge tous les relevés partagés (par pages de 1 000). Null si le réseau ne répond pas. */
    fun sync(ctx: Context, userReleves: List<Releve>, stations: Map<String, Station>): Pair<String, Set<String>>? = try {
        val sent = loadSynced(ctx)
        val v12r = probeV12()
        val v12 = v12r == true
        rejected = 0
        val rows = if (v12r == null) JSONArray() else toRows(userReleves, stations, deviceId(ctx), sent, v12)
        var newSent = sent
        val priv = userReleves.count { stations[it.stationId]?.kind == "privee" }
        lastCode = ""
        if (rows.length() > 0) {
            newSent = sent + upload(rows) { body ->
                try { val r = call(POST, "POST", body, PREFER); lastCode = "HTTP ${r.code} ${(r.err ?: "").take(90)}"; DiagLog.add("envoi relevés : $lastCode"); classify(r.code, r.err) }
                catch (e: Exception) { lastCode = e.javaClass.simpleName; DiagLog.add("envoi relevés : $lastCode ${(e.message ?: "").take(60)}"); -1 }
            }
            saveSynced(ctx, newSent)
        }
        val waiting = rows.length() - (newSent - sent).size
        if (rows.length() > 0 || waiting > 0) DiagLog.add("synchro : $waiting en attente / ${rows.length()} à envoyer")
        status = when {
            v12r == null -> STATUT_SANS_REPONSE
            waiting > 0 -> "envoi en attente : $waiting relevé(s) ($lastCode)"
            rows.length() > 0 -> "${rows.length()} relevé(s) envoyé(s)" + (if (rejected > 0) ", dont $rejected refusé(s) par le serveur (ignoré(s))" else "") + (if (priv > 0) ", $priv privé(s) non envoyé(s)" else "")
            priv > 0 -> "$priv relevé(s) sur borne privée : non envoyés"
            else -> "envoi : rien à envoyer"
        }
        // 1.3.12 : vue agrégée releves_agreges d'abord (mois seulement, aucun identifiant ni jour) ; absente : lecture de la table comme en 1.3.11.
        fetchAgreges()?.let { return Pair(it, newSent) }
        val all = JSONArray()
        var offset = 0
        // Colonnes facultatives (remote, kw) : elles n'existent qu'après la mise à jour SQL ; repli sur moins de colonnes si le serveur répond 400.
        val ladder = if (v12) listOf(",remote,kw,motif", ",remote,kw", ",remote", "") else listOf(",remote,kw", ",remote", "")
        var level = 0
        while (offset < 20000) {
            val base = "releves?select=client_id,station_id,station_name,lat,lon,current,result,car,ts"
            var r = call(base + ladder[level] + "&order=client_id.asc&limit=1000&offset=$offset", "GET", null)
            while (r.body == null && r.code == 400 && level < ladder.size - 1) {
                level++; DiagLog.add("lecture relevés : colonnes absentes (HTTP 400), repli niveau $level")
                r = call(base + ladder[level] + "&order=client_id.asc&limit=1000&offset=$offset", "GET", null)
            }
            if (r.body == null) DiagLog.add("lecture relevés : HTTP ${r.code} ${(r.err ?: "").take(90)}")
            val page = JSONArray(r.body ?: return null)
            for (k in 0 until page.length()) all.put(page.get(k))
            if (page.length() < 1000) break
            offset += 1000
            if (offset >= 20000) { status += " · liste tronquée à 20 000 relevés"; DiagLog.add("lecture relevés : plafond de 20 000 lignes atteint") }
        }
        Pair(all.toString(), newSent)
    } catch (e: Exception) {
        status = statutReseau(e.javaClass.simpleName)
        DiagLog.add("synchro : ${e.javaClass.simpleName} ${(e.message ?: "").take(60)}")
        null
    }

    // ---- États de borne (table « etats », SQL 1.0.3) : panne, occupée, file, libre, déclaré par un tiers. ----

    fun etatRows(etats: List<Etat>, stations: Map<String, Station>, device: String, alreadySent: Set<String>): JSONArray {
        val out = JSONArray()
        for (e in etats) {
            if (e.id in alreadySent) continue
            // Le serveur date l'état à la réception : on n'envoie pas un état déjà à moitié périmé (sinon il reviendrait « frais »).
            if (System.currentTimeMillis() - e.ts > minOf(e.kind.ttlHours, 24) * 3_600_000L / 2) continue
            val s = stations[e.stationId] ?: continue
            if (s.kind == "privee") continue
            out.put(
                JSONObject().put("client_id", e.id).put("device", device).put("station_id", s.id)
                    .put("station_name", s.name.take(120)).put("lat", s.lat).put("lon", s.lon)
                    .put("kind", e.kind.code).put("level", if (e.declared) "declare" else "test")
                    .put("car", canonicalCar(e.car) ?: "").put("source", e.source.take(40))
            )
        }
        return out
    }

    fun etatsFromRows(json: String): List<Etat> {
        val a = JSONArray(json)
        val out = ArrayList<Etat>()
        for (i in 0 until a.length()) {
            val o = a.getJSONObject(i)
            val k = EtatKind.of(o.optString("kind", "")) ?: continue
            val ts = try { java.time.OffsetDateTime.parse(o.optString("created_at", "")).toInstant().toEpochMilli() } catch (_: Exception) { continue }
            out.add(Etat(o.getString("client_id"), o.getString("station_id"), k, o.optString("level", "test") == "declare", o.optString("car", ""), o.optString("source", ""), ts))
        }
        return out
    }

    /** Envoie les états de l'utilisateur puis télécharge ceux des 14 derniers jours. Ne lève jamais d'exception ; null si la table n'existe pas encore ou si le réseau échoue. */
    fun syncEtats(ctx: Context, mine: List<Etat>, stations: Map<String, Station>): String? = try {
        val p = ctx.getSharedPreferences("prefs", Context.MODE_PRIVATE)
        val sent = p.getStringSet("synced_etats", emptySet()) ?: emptySet()
        val rows = etatRows(mine, stations, deviceId(ctx), sent)
        if (rows.length() > 0) {
            val done = upload(rows) { body ->
                try { val r = call("etats?on_conflict=client_id", "POST", body, PREFER); DiagLog.add("envoi états : HTTP ${r.code} ${(r.err ?: "").take(90)}"); classify(r.code, r.err) }
                catch (e: Exception) { DiagLog.add("envoi états : ${e.javaClass.simpleName}"); -1 }
            }
            p.edit().putStringSet("synced_etats", sent + done).apply()
        }
        val since = java.time.Instant.now().minusSeconds(14L * 24 * 3600).toString()
        // 1.3.18 : lecture par la vue etats_publics (heure arrondie) : la colonne created_at de la table n'est plus lisible.
        val r = call("$LIRE_ETATS&created_at=gte.$since&order=created_at.desc&limit=1000", "GET", null)
        if (r.body == null) { DiagLog.add("lecture états : HTTP ${r.code} ${(r.err ?: "").take(90)}"); null } else r.body
    } catch (e: Exception) {
        DiagLog.add("états : ${e.javaClass.simpleName} ${(e.message ?: "").take(60)}")
        null
    }

    // ---- Pastilles vues (table « pastilles », SQL 1.3) : constat visuel, séparé des relevés. Sans la table, les observations restent sur le téléphone. ----
    @Volatile private var pastAt = 0L
    @Volatile private var pastOk = false

    private fun probePastilles(): Boolean {
        val now = System.currentTimeMillis()
        if (now - pastAt < 6L * 3600 * 1000) return pastOk
        pastOk = try { call("pastilles_dernier?select=client_id&limit=1", "GET", null).body != null } catch (_: Exception) { return pastOk }
        pastAt = now
        if (!pastOk) DiagLog.add("serveur pastilles : absent, observations gardées sur le téléphone")
        return pastOk
    }

    fun pastilleRows(l: List<Pastille>, stations: Map<String, Station>, device: String, alreadySent: Set<String>): JSONArray {
        val out = JSONArray()
        for (p in l) {
            if (p.id in alreadySent) continue
            val s = stations[p.stationId] ?: continue
            if (s.kind == "privee") continue
            out.put(JSONObject().put("client_id", p.id).put("device", device).put("station_id", s.id)
                .put("station_name", s.name.take(120)).put("lat", s.lat).put("lon", s.lon)
                .put("code", p.code).put("tested", p.tested))
        }
        return out
    }

    fun pastillesFromRows(json: String): List<Pastille> {
        val a = JSONArray(json)
        val out = ArrayList<Pastille>()
        for (i in 0 until a.length()) {
            val o = a.getJSONObject(i)
            val c = o.optString("code", "")
            if (pastilleLabel(c) == null) continue
            val ts = try { java.time.OffsetDateTime.parse(o.optString("created_at", "")).toInstant().toEpochMilli() } catch (_: Exception) { continue }
            out.add(Pastille(o.getString("client_id"), o.getString("station_id"), c, o.optBoolean("tested", false), ts))
        }
        return out
    }

    /** Envoie les pastilles de l'utilisateur puis télécharge celles des 12 derniers mois. null si la table n'existe pas ou si le réseau échoue. */
    fun syncPastilles(ctx: Context, mine: List<Pastille>, stations: Map<String, Station>): String? = try {
        if (!probePastilles()) null else {
            val p = ctx.getSharedPreferences("prefs", Context.MODE_PRIVATE)
            val sent = p.getStringSet("synced_pastilles", emptySet()) ?: emptySet()
            val rows = pastilleRows(mine, stations, deviceId(ctx), sent)
            if (rows.length() > 0) {
                val done = upload(rows) { body ->
                    try { val r = call("pastilles?on_conflict=client_id", "POST", body, PREFER); DiagLog.add("envoi pastilles : HTTP ${r.code} ${(r.err ?: "").take(90)}"); classify(r.code, r.err) }
                    catch (e: Exception) { DiagLog.add("envoi pastilles : ${e.javaClass.simpleName}"); -1 }
                }
                p.edit().putStringSet("synced_pastilles", sent + done).apply()
            }
            val since = java.time.Instant.now().minusSeconds(365L * 24 * 3600).toString()
            // 1.3.18 : vue pastilles_dernier (un sticker par téléphone, borne et jour ; date à midi).
            val r = call("$LIRE_PASTILLES&created_at=gte.$since&order=created_at.desc&limit=2000", "GET", null)
            if (r.body == null) { DiagLog.add("lecture pastilles : HTTP ${r.code} ${(r.err ?: "").take(90)}"); null } else r.body
        }
    } catch (e: Exception) {
        DiagLog.add("pastilles : ${e.javaClass.simpleName} ${(e.message ?: "").take(60)}")
        null
    }

    /** Vue « pastilles_par_borne » (SQL 1.3.2) : téléphones distincts par borne et par pastille. null si la vue manque ou si le réseau échoue. */
    fun fetchPastillePhones(): String? = try {
        val r = call("pastilles_par_borne?select=station_id,code,n_telephones&limit=3000", "GET", null)
        if (r.body == null) { DiagLog.add("lecture pastilles_par_borne : HTTP ${r.code}"); null } else r.body
    } catch (e: Exception) { DiagLog.add("pastilles_par_borne : ${e.javaClass.simpleName}"); null }

    // ---- Fiches de borne (table « fiches », SQL 1.0.4) : nombre de bornes, prises par borne, puissance déclarée. ----

    fun ficheRows(fiches: List<Fiche>, stations: Map<String, Station>, device: String, alreadySent: Set<String>, withV12: Boolean = false): JSONArray {
        val out = JSONArray()
        for (f in fiches) {
            if (f.id in alreadySent) continue
            val s = stations[f.stationId] ?: continue
            if (s.kind == "privee") continue
            out.put(JSONObject().put("client_id", f.id).put("device", device).put("station_id", s.id)
                .put("station_name", s.name.take(120)).put("lat", s.lat).put("lon", s.lon)
                .also { o -> f.points?.let { o.put("points", it) }; f.plugs?.let { o.put("plugs", it) }; f.kw?.let { o.put("kw", it) }; f.contact?.let { o.put("contact", it) }; if (withV12) f.pastille?.let { o.put("pastille", it) } })
        }
        return out
    }

    fun fichesFromRows(json: String): List<Fiche> {
        val a = JSONArray(json)
        val out = ArrayList<Fiche>()
        for (i in 0 until a.length()) {
            val o = a.getJSONObject(i)
            val ts = try { java.time.OffsetDateTime.parse(o.optString("created_at", "")).toInstant().toEpochMilli() } catch (_: Exception) { continue }
            out.add(Fiche(o.getString("client_id"), o.getString("station_id"), o.optString("station_name", ""), o.optDouble("lat", 0.0), o.optDouble("lon", 0.0),
                if (o.has("points") && !o.isNull("points")) o.optInt("points") else null, if (o.has("plugs") && !o.isNull("plugs")) o.optInt("plugs") else null,
                if (o.has("kw") && !o.isNull("kw")) o.optDouble("kw").takeIf { v -> !v.isNaN() } else null, ts,
                Fiches.parsePhone(o.optString("contact", "")), o.optString("pastille", "").takeIf { c -> pastilleLabel(c) != null }))
        }
        return out
    }

    /** Envoie les fiches de l'utilisateur puis télécharge celles de la communauté. Ne lève jamais d'exception ; null si la table n'existe pas ou si le réseau échoue. */
    fun syncFiches(ctx: Context, mine: List<Fiche>, stations: Map<String, Station>): String? = try {
        val p = ctx.getSharedPreferences("prefs", Context.MODE_PRIVATE)
        val sent = p.getStringSet("synced_fiches", emptySet()) ?: emptySet()
        val v12r = probeV12()
        val rows = if (v12r == null) JSONArray() else ficheRows(mine, stations, deviceId(ctx), sent, v12r)
        if (rows.length() > 0) {
            val done = upload(rows) { body ->
                try { val r = call("fiches?on_conflict=client_id", "POST", body, PREFER); DiagLog.add("envoi fiches : HTTP ${r.code} ${(r.err ?: "").take(90)}"); classify(r.code, r.err) }
                catch (e: Exception) { DiagLog.add("envoi fiches : ${e.javaClass.simpleName}"); -1 }
            }
            p.edit().putStringSet("synced_fiches", sent + done).apply()
        }
        // 1.3.18 : vue fiches_publiques (date à midi) : created_at et contact de la table ne sont plus lisibles.
        val r = call("$LIRE_FICHES&order=created_at.desc&limit=2000", "GET", null)
        if (r.body == null) { DiagLog.add("lecture fiches : HTTP ${r.code} ${(r.err ?: "").take(90)}"); null } else r.body
    } catch (e: Exception) {
        DiagLog.add("fiches : ${e.javaClass.simpleName} ${(e.message ?: "").take(60)}")
        null
    }
}
