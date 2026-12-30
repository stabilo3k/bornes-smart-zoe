package org.borneneutre.app

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.heading
import androidx.compose.runtime.produceState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.LinearProgressIndicator
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import androidx.core.view.WindowCompat
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.ButtonDefaults
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import kotlinx.coroutines.withContext
import android.widget.Toast
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import org.json.JSONArray
import org.json.JSONObject
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource
import java.time.LocalDate
import java.util.UUID

/** Fond de carte principal : OpenFreeMap (gratuit, sans clé ; attribution obligatoire). Repli : tuiles OpenStreetMap. */
private const val OFM_STYLE_URL = "https://tiles.openfreemap.org/styles/liberty"
private const val OSM_STYLE = """{"version":8,"sources":{"osm":{"type":"raster","tiles":["https://tile.openstreetmap.org/{z}/{x}/{y}.png"],"tileSize":256,"maxzoom":19,"attribution":"© OpenStreetMap"}},"layers":[{"id":"osm","type":"raster","source":"osm"}]}"""
private const val EMPTY = """{"type":"FeatureCollection","features":[]}"""

const val DEMO_LAT = 50.8467 // mode démo : Grand-Place de Bruxelles (lieu public), jamais la vraie position
const val DEMO_LON = 4.3525

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        DiagLog.init(this)
        super.onCreate(savedInstanceState)
        MapLibre.getInstance(this)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF1B7F5B))) { App() }
        }
    }
}

fun stationsGeoJson(stations: List<Station>, releves: List<Releve>, ev: List<Evidence>, priors: Map<String, Double>, etats: List<Etat> = emptyList(), myCar: String? = null, pw: (Station) -> Int = { 0 }, busy: (Station) -> Boolean = { false }, estimate: Boolean = true, pastMarks: Map<String, Int> = emptyMap()): String {
    val feats = JSONArray()
    val byStation = releves.groupBy { it.stationId }
    val etatsBy = etats.groupBy { it.stationId }
    for (s in stations) {
        val mine = (byStation[s.id] ?: emptyList()).filterNot { it.horsVerdict() }
        val forCar = if (myCar == null) mine else mine.filter { (canonicalCar(it.car) ?: DEFAULT_CAR) == myCar }
        val st = if (forCar.isNotEmpty()) simpleStatus(forCar) else if (mine.isNotEmpty()) simpleStatus(mine) else if (!estimate) SimpleStatus("Pas encore essayée", "#6b7280", 0, false) else {
            val e = Estimation.estimate(s.lat, s.lon, ev, priors[s.id])
            SimpleStatus("Pas encore essayée : " + e.label.lowercase(), if (e.confidence < 0.3) "#6b7280" else if (e.p >= 0.65) "#8fd19e" else if (e.p <= 0.35) "#f4a6a6" else "#c9cdd2", 0, false)
        }
        val f = JSONObject()
        f.put("type", "Feature")
        f.put("geometry", JSONObject().put("type", "Point").put("coordinates", JSONArray().put(s.lon).put(s.lat)))
        f.put("properties", JSONObject().put("id", s.id).put("color", st.color).put("r", if (st.tried) 11 else 6).put("tried", st.tried).put("sym", if (st.tried) statusSymbol(st.color) else "").put("other", st.tried && forCar.isEmpty() && myCar != null).put("ring", ringFor(etatsBy[s.id], mine).ifEmpty { if (s.anneau400(forCar)) "e" else if (s.anneau230()) "t" else if (s.anneauEv(forCar)) "v" else "" }).put("busy", busy(s)).put("pw", pw(s)).put("new", StationInfo.recentlyAdded(s) != null).put("pv", pastMarks[s.id] ?: 0))
        feats.put(f)
    }
    return JSONObject().put("type", "FeatureCollection").put("features", feats).toString()
}

/** Anneau autour d'une borne : « p » = panne signalée (trait plein), « d » = déclaré par un tiers sans essai réel (pointillés) ; sinon vide. Jamais d'effet sur la couleur du verdict. */
fun ringFor(etats: List<Etat>?, releves: List<Releve>): String {
    val shown = etats ?: return ""
    if (shown.isEmpty()) return ""
    val live = Etats.shown(shown, shown[0].stationId, releves)
    return when {
        live.any { it.kind == EtatKind.PANNE } -> "p"
        releves.isEmpty() && live.any { it.declared } -> "d"
        else -> ""
    }
}

fun gridGeoJson(cells: List<GridCell>): String {
    val feats = JSONArray()
    for (c in cells) {
        val ring = JSONArray()
            .put(JSONArray().put(c.lon0).put(c.lat0)).put(JSONArray().put(c.lon1).put(c.lat0))
            .put(JSONArray().put(c.lon1).put(c.lat1)).put(JSONArray().put(c.lon0).put(c.lat1))
            .put(JSONArray().put(c.lon0).put(c.lat0))
        val f = JSONObject()
        f.put("type", "Feature")
        f.put("geometry", JSONObject().put("type", "Polygon").put("coordinates", JSONArray().put(ring)))
        f.put("properties", JSONObject().put("color", Estimation.colorFor(c.est.p)).put("op", minOf(0.45, 0.12 + c.est.confidence * 0.35)))
        feats.put(f)
    }
    return JSONObject().put("type", "FeatureCollection").put("features", feats).toString()
}

fun pointGeoJson(p: LatLng?): String {
    if (p == null) return EMPTY
    return JSONObject().put("type", "FeatureCollection").put(
        "features", JSONArray().put(
            JSONObject().put("type", "Feature").put("properties", JSONObject())
                .put("geometry", JSONObject().put("type", "Point").put("coordinates", JSONArray().put(p.longitude).put(p.latitude)))
        )
    ).toString()
}


/** Un relevé en attente de confirmation : résultat + bornes candidates les plus proches de la position GPS. */
/** phase : 0 = attente du GPS, 1 = recherche de la borne, 2 = prêt. */
data class Pending(val result: Result, val lat: Double, val lon: Double, val candidates: List<Pair<Station, Double>>, val phase: Int)

/** Puce du haut de la carte : fond opaque et liseré, pour rester lisible par-dessus les points ; 40 dp de haut (zone tactile de 48 dp). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TopChip(selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, label: @Composable () -> Unit) {
    androidx.compose.material3.FilterChip(
        selected = selected, onClick = onClick, label = label, modifier = modifier.heightIn(min = 40.dp),
        colors = androidx.compose.material3.FilterChipDefaults.filterChipColors(containerColor = Color.White, selectedContainerColor = Color(0xFFD5EBDD), labelColor = Color(0xFF1F2937), selectedLabelColor = Color(0xFF0F3D2B)),
        border = androidx.compose.material3.FilterChipDefaults.filterChipBorder(enabled = true, selected = selected, borderColor = Color(0xFF9CA3AF), selectedBorderColor = Color(0xFF1B7F5B)),
        elevation = androidx.compose.material3.FilterChipDefaults.filterChipElevation(elevation = 2.dp)
    )
}

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun App() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val seedStations = remember { Store.loadSeedStations(ctx) }
    val seedReleves = remember { Store.loadSeedReleves(ctx) }
    val priors = remember { Store.loadPriors(ctx) }
    val userInit = remember { Store.loadUser(ctx) }
    var userStations by remember { mutableStateOf(userInit.first) }
    var userReleves by remember { mutableStateOf(userInit.second) }
    var userEtats by remember { mutableStateOf(Store.loadEtats(ctx)) }
    var commuEtats by remember { mutableStateOf(Store.loadCommunityEtats(ctx)) }
    var userPastilles by remember { mutableStateOf(Store.loadPastilles(ctx)) }
    var commuPastilles by remember { mutableStateOf(Store.loadCommunityPastilles(ctx)) }
    var pastPhones by remember { mutableStateOf(Store.loadPhones(ctx)) }
    val allPastilles = remember(userPastilles, commuPastilles) { (userPastilles + commuPastilles).distinctBy { it.id } }
    var showPastille by remember { mutableStateOf(false) }
    var confirmReport by remember { mutableStateOf<Result?>(null) }
    var nowTick by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(60_000); nowTick = System.currentTimeMillis() } }
    val activeEtats = remember(userEtats, commuEtats, nowTick) { Etats.active((userEtats + commuEtats).distinctBy { it.id }, nowTick) }
    var userFiches by remember { mutableStateOf(Store.loadFiches(ctx)) }
    var commuFiches by remember { mutableStateOf(Store.loadCommunityFiches(ctx)) }
    val allFiches = remember(userFiches, commuFiches) { (userFiches + commuFiches).distinctBy { it.id } }
    val ficheMap = remember(allFiches) { Fiches.merge(allFiches) }
    var showFiche by remember { mutableStateOf(false) }
    var newStationAt by remember { mutableStateOf<LatLng?>(null) }
    var showEtat by remember { mutableStateOf(false) }
    var showWarn by remember { mutableStateOf(false) }
    var showRename by remember { mutableStateOf(false) }
    var showUrgence by remember { mutableStateOf(false) }
    // Trois écrans d'explication après le choix de la voiture, au tout premier lancement seulement ; raccourci d'icône « Urgence batterie » : ouvre directement la fenêtre Urgence.
    var showIntro by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val urgenceIntent = (ctx as? Activity)?.intent?.action == "org.borneneutre.app.URGENCE"
    var qrFor by remember { mutableStateOf<Station?>(null) }
    var qrTexts by remember { mutableStateOf<List<String>?>(null) }
    var qrLearned by remember { mutableStateOf(QrBorne.learnedFromJson(ctx.getSharedPreferences("prefs", Context.MODE_PRIVATE).getString("qr_associations", null))) }
    var fetchedOsm by remember { mutableStateOf<List<Station>>(emptyList()) }
    var embeddedOsm by remember { mutableStateOf<List<Station>>(emptyList()) }
    var bxStations by remember { mutableStateOf<List<Station>>(emptyList()) }
    var walStations by remember { mutableStateOf<List<Station>>(emptyList()) }
    LaunchedEffect(Unit) { walStations = withContext(Dispatchers.Default) { Wallonie.loadEmbedded(ctx) } }
    LaunchedEffect(Unit) { bxStations = withContext(Dispatchers.Default) { Brussels.loadEmbedded(ctx) } }
    LaunchedEffect(Unit) {
        if (DataUpdate.due(ctx)) {
            val (changed, _) = withContext(Dispatchers.IO) { DataUpdate.update(ctx) }
            if (changed) { embeddedOsm = withContext(Dispatchers.Default) { Store.loadEmbeddedOsm(ctx) }; bxStations = withContext(Dispatchers.Default) { Brussels.loadEmbedded(ctx) } }
        }
    }
    LaunchedEffect(Unit) { embeddedOsm = withContext(Dispatchers.Default) { Store.loadEmbeddedOsm(ctx) } }
    var appUpd by AppUpdate.request
    var updDl by remember { mutableStateOf(-1L) }
    var updState by remember { mutableStateOf("") } // "", "cours", "pret", "echec"
    var updInfoTxt by remember { mutableStateOf("") }
    LaunchedEffect(updDl) {
        if (updDl < 0) return@LaunchedEffect
        updState = "cours"
        while (true) {
            val (st, got, tot) = AppUpdate.progress(ctx, updDl)
            if (st == android.app.DownloadManager.STATUS_SUCCESSFUL) {
                updState = "pret"
                if (!AppUpdate.install(ctx, updDl)) updInfoTxt = "Le fichier est téléchargé mais l'installation ne s'ouvre pas toute seule : ouvrez Fichiers > Téléchargements et touchez BorneNeutre-" + (appUpd?.versionName ?: "") + ".apk."
                break
            }
            if (st == android.app.DownloadManager.STATUS_FAILED) { updState = "echec"; break }
            updInfoTxt = if (tot > 0) "Téléchargement : ${got * 100 / tot} %" else "Téléchargement en cours…"
            delay(700)
        }
    }
    appUpd?.let { u ->
        AlertDialog(
            onDismissRequest = { if (updState == "") AppUpdate.snooze(ctx); appUpd = null; updDl = -1L; updState = "" },
            title = { Text("Nouvelle version ${u.versionName}") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Une version plus récente de l'application est disponible (vous avez la ${BuildConfig.VERSION_NAME}).", fontSize = 14.sp)
                if (u.notes.isNotBlank()) Text(u.notes, fontSize = 13.sp)
                when (updState) {
                    "" -> Text("Rien n'est téléchargé tant que vous n'appuyez pas sur « Télécharger ». Ensuite l'installation s'ouvre toute seule ; Android vous demande de confirmer (et, la première fois, d'autoriser l'installation depuis cette application : autorisez, puis revenez ici et touchez « Installer »). Vos relevés sont conservés.", fontSize = 12.sp, color = Color(0xFF4B5563))
                    "cours" -> { Text(updInfoTxt, fontSize = 13.sp); LinearProgressIndicator(Modifier.fillMaxWidth()) }
                    "pret" -> Text(if (updInfoTxt.startsWith("Le fichier")) updInfoTxt else "Téléchargement terminé. Si l'installation ne s'est pas ouverte, ou après avoir autorisé l'installation dans les réglages, touchez « Installer ».", fontSize = 13.sp)
                    else -> Text("Le téléchargement a échoué (réseau ?). Réessayez, ou ouvrez la page de la version pour télécharger le fichier à la main.", fontSize = 13.sp, color = Color(0xFFB42318))
                }
            } },
            confirmButton = {
                when (updState) {
                    "" -> TextButton(onClick = { val id = AppUpdate.download(ctx, u); if (id < 0) { ctx.safeStart(Intent(Intent.ACTION_VIEW, Uri.parse(u.pageUrl))); appUpd = null } else { updInfoTxt = ""; updDl = id } }) { Text("Télécharger") }
                    "pret" -> TextButton(onClick = { if (!AppUpdate.install(ctx, updDl)) ctx.safeStart(Intent(Intent.ACTION_VIEW, Uri.parse(u.pageUrl))) }) { Text("Installer") }
                    "echec" -> TextButton(onClick = { ctx.safeStart(Intent(Intent.ACTION_VIEW, Uri.parse(u.pageUrl))); appUpd = null; updDl = -1L; updState = "" }) { Text("Page de la version") }
                    else -> TextButton(onClick = { appUpd = null; updDl = -1L; updState = "" }) { Text("Fermer") }
                }
            },
            dismissButton = { if (updState == "") Row { TextButton(onClick = { AppUpdate.snooze(ctx); appUpd = null }) { Text("Plus tard") }; TextButton(onClick = { AppUpdate.disable(ctx, true); appUpd = null }) { Text("Ne plus vérifier") } } }
        )
    }
    val osmStations = remember(fetchedOsm, embeddedOsm) { (fetchedOsm + embeddedOsm).distinctBy { it.id } }
    var commuStations by remember { mutableStateOf<List<Station>>(emptyList()) }
    var commuReleves by remember { mutableStateOf<List<Releve>>(emptyList()) }
    var screenOsm by remember { mutableStateOf<List<Station>>(emptyList()) }
    var cacheOsm by remember { mutableStateOf<List<Station>>(emptyList()) }
    var flStations by remember { mutableStateOf<List<Station>>(emptyList()) }
    val stations = remember(userStations, commuStations, allFiches, osmStations, bxStations, walStations, flStations, screenOsm, cacheOsm) {
        val osmIds = (osmStations + bxStations + walStations + flStations + screenOsm + cacheOsm).map { it.id }.toSet()
        val s0 = (seedStations + userStations).let { base -> base + commuStations.filter { c -> c.id !in osmIds && base.none { it.id == c.id } } }
        s0 + Fiches.extraStations(allFiches, s0.map { it.id }.toSet() + osmIds)
    }
    // Fusion graduée (Fusion.kt) : une seule règle ; alias pour TOUTE borne écartée, y compris les zones OSM de l'écran et du cache.
    val fusion = remember(stations, osmStations, flStations, bxStations, walStations) { Fusion.build(stations, listOf(osmStations, flStations, bxStations, walStations)) }
    val masterIds = remember(stations) { stations.map { it.id }.toSet() }
    val baseUnf = fusion.all
    val aliasMap = remember(fusion, screenOsm, cacheOsm) { fusion.alias + Fusion.aliasOnly(fusion.all, screenOsm + cacheOsm, masterIds) }
    val pastillesM = remember(allPastilles, aliasMap) { allPastilles.map { p -> aliasMap[p.stationId]?.let { p.copy(stationId = it) } ?: p } }
    val phonesM = remember(pastPhones, aliasMap) { val o = HashMap<String, Int>(); for ((k, v) in pastPhones) { val i = k.lastIndexOf('|'); val sid = k.substring(0, i); val nk = (aliasMap[sid] ?: sid) + k.substring(i); o[nk] = maxOf(o[nk] ?: 0, v) }; o }
    val activeEtatsM = remember(activeEtats, aliasMap) { activeEtats.map { e -> aliasMap[e.stationId]?.let { e.copy(stationId = it) } ?: e } }
    val releves = remember(userReleves, commuReleves, aliasMap) { (seedReleves + userReleves + commuReleves).map { r -> aliasMap[r.stationId]?.let { r.copy(stationId = it) } ?: r } }
    val otherSources = remember(flStations, bxStations, walStations, screenOsm, cacheOsm) { flStations + bxStations + walStations + screenOsm + cacheOsm }
    val byId = remember(stations, osmStations, otherSources) { (otherSources + osmStations + stations).associateBy { it.id } }
    var myCar by remember { mutableStateOf(Store.loadCar(ctx)) }

    var demo by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) } // mode démo : position fictive, rien n'est enregistré ni envoyé ; jamais conservé après fermeture
    val ev = remember(releves, byId, demo) { Estimation.evidenceFrom(if (demo) releves.filter { byId[it.stationId]?.kind != "privee" } else releves, byId) } // en démo, les bornes privées ne comptent pas (pas de tache autour du domicile)
    var cells by remember { mutableStateOf<List<GridCell>>(emptyList()) }
    LaunchedEffect(ev) { cells = withContext(Dispatchers.Default) { Estimation.grid(ev) } }
    var showGrid by remember { mutableStateOf(false) } // éteint par défaut : estimation expérimentale (audit 19/11)
    var tapEstimate by remember { mutableStateOf<Pair<LatLng, Estimate>?>(null) }
    var selectedId by remember { mutableStateOf<String?>(null) }
    var pending by remember { mutableStateOf<Pending?>(null) }
    var showFaq by remember { mutableStateOf(false) }
    var showWelcome by remember { mutableStateOf(!ctx.getSharedPreferences("prefs", Context.MODE_PRIVATE).getBoolean("welcomed", false)) }
    LaunchedEffect(showWelcome) { if (!showWelcome && appUpd == null && AppUpdate.due(ctx)) appUpd = withContext(Dispatchers.IO) { AppUpdate.check(ctx).first } }
    var showCar by remember { mutableStateOf(false) }
    var showAbout by remember { mutableStateOf(false) }
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var style by remember { mutableStateOf<Style?>(null) }
    var myPos by remember { mutableStateOf<LatLng?>(null) }
    var myPosTs by remember { mutableStateOf(0L) }

    val prefs = remember { ctx.getSharedPreferences("prefs", Context.MODE_PRIVATE) }
    var essaiN by remember { mutableStateOf(prefs.getStringSet("essai_ids", emptySet())?.size ?: 0) }
    var essai by remember { mutableStateOf(prefs.getBoolean("essai", false)) } // mode essai : tout reste sur ce téléphone, jamais envoyé ; conservé entre les lancements
    var mode by remember { mutableStateOf(prefs.getInt("display_mode", 0)) }
    var autoRefresh by remember { mutableStateOf(prefs.getBoolean("auto_refresh", false)) }
    var showModes by remember { mutableStateOf(false) }
    var fltKw by remember { mutableStateOf(prefs.getInt("flt_kw", 0)) }
    var fltOk by remember { mutableStateOf(prefs.getBoolean("flt_ok", false)) }
    var fltNew by remember { mutableStateOf(prefs.getBoolean("flt_new", false)) }
    var loadingScreen by remember { mutableStateOf(false) }
    var screenError by remember { mutableStateOf<String?>(null) }
    var lastScreen by remember { mutableStateOf<Triple<Double, Double, Int>?>(null) }
    // Dernières zones OpenStreetMap reçues en ligne : relues au lancement (la carte ne repart pas de zéro si le serveur est en panne).
    LaunchedEffect(Unit) {
        val f = java.io.File(ctx.filesDir, "osm-ecran-cache.json")
        if (f.exists()) screenOsm = withContext(Dispatchers.IO) { runCatching { Flanders.fromJson(f.readText()) }.getOrDefault(emptyList()) }
    }

    val baseAll = remember(baseUnf, myCar, demo) { val dcOk = carAcceptsDc(myCar); baseUnf.filter { (it.current != "DC" || dcOk) && !(demo && it.kind == "privee") } }
    val visibleAll = remember(baseAll, baseUnf, mode, screenOsm, cacheOsm, myPos, releves, byId, myCar, demo) {
        fun withOsm(): List<Station> = baseAll + (Fusion.dedupe(baseUnf, screenOsm, masterIds) + Fusion.dedupe(baseUnf, cacheOsm, masterIds)).distinctBy { it.id }.filter { it.current != "DC" || carAcceptsDc(myCar) }
        when (mode) {
            1 -> { val tried = releves.mapNotNull { byId[it.stationId] }.filter { !(demo && it.kind == "privee") }.distinctBy { it.id }
                   baseAll.filter { s -> tried.any { Geo.distanceM(s.lat, s.lon, it.lat, it.lon) <= 1000 } } }
            2 -> withOsm()
            3 -> { val pos = myPos; val done = releves.filterNot { it.horsVerdict() }.map { it.stationId }.toSet()
                   if (pos == null) emptyList() else withOsm().filter { it.id !in done && Geo.distanceM(pos.latitude, pos.longitude, it.lat, it.lon) <= 2000 } }
            else -> baseAll
        }
    }
    // test14f : filtres enregistrés (puissance minimale ; seulement les bornes où ça a déjà chargé pour ma voiture). Puissance inconnue = la borne reste affichée.
    // « Nouvelles bornes » : entrées dans notre liste depuis 45 jours (date « d » du workflow) + bornes trouvées en ligne (OpenStreetMap, écran ou cache) et absentes de notre liste.
    val extraOnline = remember(baseUnf, screenOsm, cacheOsm, masterIds, myCar) {
        (Fusion.dedupe(baseUnf, screenOsm, masterIds) + Fusion.dedupe(baseUnf, cacheOsm, masterIds)).distinctBy { it.id }.filter { it.current != "DC" || carAcceptsDc(myCar) }
    }
    val extraIds = remember(extraOnline) { extraOnline.map { it.id }.toSet() }
    val newPool = remember(fltNew, visibleAll, extraOnline, mode, myPos, releves) {
        if (!fltNew) visibleAll else {
            // Les bornes trouvées en ligne respectent le même critère que le mode d'affichage choisi (près d'un relevé : aucune ; éclaireur : à moins de 2 km et pas encore essayées).
            val extra = when (mode) {
                1 -> emptyList()
                3 -> { val pos = myPos; val done = releves.filterNot { it.horsVerdict() }.map { it.stationId }.toSet()
                       if (pos == null) emptyList() else extraOnline.filter { it.id !in done && Geo.distanceM(pos.latitude, pos.longitude, it.lat, it.lon) <= 2000 } }
                else -> extraOnline
            }
            (visibleAll + extra).distinctBy { it.id }.filter { StationInfo.recentlyAdded(it) != null || it.id in extraIds }
        }
    }
    // test14f : filtres enregistrés (puissance minimale ; seulement les bornes où ça a déjà chargé pour ma voiture ; seulement les nouvelles). Puissance inconnue = la borne reste affichée.
    val visible = remember(newPool, fltKw, fltOk, fltNew, releves, ficheMap, myCar) {
        if (fltKw == 0 && !fltOk) newPool else {
            val okIds = if (fltOk) releves.filter { it.result == Result.OK && (canonicalCar(it.car) ?: DEFAULT_CAR) == myCar }.map { it.stationId }.toSet() else emptySet()
            newPool.filter { s ->
                (fltKw == 0 || (StationInfo.powerKw(s) ?: ficheMap[s.id]?.kw).let { it == null || it >= fltKw }) && (!fltOk || s.id in okIds)
            }
        }
    }
    val nReleves = remember(releves, byId) { releves.filter { byId[it.stationId]?.kind != "privee" } }
    val nBornes = remember(nReleves) { nReleves.map { it.stationId }.distinct().size }
    val pastMarks = remember(pastillesM, phonesM) { Pastilles.markers(pastillesM, phonesM, System.currentTimeMillis()) }
    val stationsJson by produceState(EMPTY, visible, releves, ev, priors, activeEtatsM, myCar, ficheMap, showGrid, pastMarks) {
        value = withContext(Dispatchers.Default) {
            val now = System.currentTimeMillis()
            stationsGeoJson(visible, releves, ev, priors, activeEtatsM, myCar, { s -> powerTier(StationInfo.powerKw(s) ?: ficheMap[s.id]?.kw, carAcceptsDc(myCar)) }, { _ -> false }, showGrid, pastMarks)
        }
    }
    val gridJson = remember(cells, showGrid) { if (showGrid) gridGeoJson(cells) else EMPTY }

    LaunchedEffect(style, stationsJson, gridJson, myPos) {
        style?.getSourceAs<GeoJsonSource>("grid")?.setGeoJson(gridJson)
        style?.getSourceAs<GeoJsonSource>("stations")?.setGeoJson(stationsJson)
        style?.getSourceAs<GeoJsonSource>("me")?.setGeoJson(pointGeoJson(myPos))
    }

    fun hasLocation() =
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** Position GPS : dernière position connue si elle a moins de 60 s, sinon une mise à jour unique (délai 12 s). */
    fun locate(onFail: () -> Unit = {}, onFix: (Location) -> Unit) {
        if (demo) { onFix(Location("demo").apply { latitude = DEMO_LAT; longitude = DEMO_LON; accuracy = 5f; time = System.currentTimeMillis() }); return }
        val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER).filter {
            try { lm.isProviderEnabled(it) } catch (_: Exception) { false }
        }
        if (providers.isEmpty()) { Toast.makeText(ctx, "Activez la localisation du téléphone.", Toast.LENGTH_LONG).show(); onFail(); return }
        try {
            val now = System.currentTimeMillis()
            // Position récente et assez précise : on l'utilise tout de suite.
            val fresh = providers.mapNotNull { try { lm.getLastKnownLocation(it) } catch (_: SecurityException) { null } }
                .filter { now - it.time < 60_000 && it.accuracy <= 50f }.minByOrNull { it.accuracy }
            if (fresh != null) { onFix(fresh); return }
            var done = false
            var best: Location? = null
            val handler = android.os.Handler(android.os.Looper.getMainLooper())
            val listeners = ArrayList<android.location.LocationListener>()
            fun finish(loc: Location?) {
                if (done) return
                done = true
                listeners.forEach { lm.removeUpdates(it) }
                if (demo) return // le mode démo a été activé pendant la recherche : on ne montre pas la vraie position
                if (loc != null && loc.accuracy <= 150f) onFix(loc)
                else { Toast.makeText(ctx, "Position GPS trop imprécise ou introuvable. Réessayez à l'extérieur.", Toast.LENGTH_LONG).show(); onFail() }
            }
            providers.forEach { p ->
                val l = object : android.location.LocationListener {
                    override fun onLocationChanged(location: Location) {
                        if (best == null || location.accuracy < best!!.accuracy) best = location
                        if (location.accuracy <= 50f) finish(location)
                    }
                    @Deprecated("Deprecated in Java")
                    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
                    override fun onProviderEnabled(provider: String) {}
                    override fun onProviderDisabled(provider: String) {}
                }
                listeners.add(l)
                @Suppress("DEPRECATION")
                try { lm.requestLocationUpdates(p, 0L, 0f, l, android.os.Looper.getMainLooper()) } catch (_: SecurityException) {}
            }
            handler.postDelayed({ finish(best) }, 15_000)
        } catch (_: SecurityException) {
        }
    }

    fun showMe() = locate { loc ->
        val ll = LatLng(loc.latitude, loc.longitude)
        myPos = ll; myPosTs = System.currentTimeMillis()
        map?.animateCamera(CameraUpdateFactory.newLatLngZoom(ll, 16.0))
    }

    var reportToken by remember { mutableStateOf(0L) }

    /** Relevé en un geste : GPS (15 s max) → bornes connues proches (listes du téléphone) → sinon nouvelle borne. */
    fun startReport(result: Result) {
        val token = System.nanoTime()
        reportToken = token
        pending = Pending(result, 0.0, 0.0, emptyList(), 0)
        locate(onFail = { if (reportToken == token) pending = null }) { loc ->
            if (reportToken != token) return@locate
            val ll = LatLng(loc.latitude, loc.longitude)
            myPos = ll; myPosTs = System.currentTimeMillis()
            map?.animateCamera(CameraUpdateFactory.newLatLngZoom(ll, 17.0))
            // La position GPS n'est jamais envoyée à un serveur tiers : la borne est cherchée dans les listes du téléphone.
            val known = Overpass.candidates(loc.latitude, loc.longitude, stations, osmStations + otherSources, 150.0).distinctBy { it.first.id }
            pending = Pending(result, loc.latitude, loc.longitude, known, 2)
        }
    }

    var afterPermission by remember { mutableStateOf<(() -> Unit)?>(null) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        val todo = afterPermission
        afterPermission = null
        if (grants.values.any { it }) (todo ?: { showMe() })()
    }
    fun requireLocation(then: () -> Unit) {
        if (demo || hasLocation()) then()
        else { afterPermission = then; permission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)) }
    }
    // Raccourci d'icône « Urgence batterie » : même chemin que la puce (demande la localisation si besoin).
    LaunchedEffect(urgenceIntent) { if (urgenceIntent) { showUrgence = true; (ctx as? Activity)?.intent?.action = null; requireLocation { locate { loc -> myPos = LatLng(loc.latitude, loc.longitude); myPosTs = System.currentTimeMillis() } } } }

    fun loadScreen(lat: Double, lon: Double, radius: Int) {
        if (loadingScreen) return
        loadingScreen = true
        lastScreen = Triple(lat, lon, radius); screenError = null; Overpass.lastError = ""
        scope.launch {
            // Flandre et OpenStreetMap partent ensemble (au lieu de l'un après l'autre)
            val flJob = async { if (!Flanders.isOn(ctx)) null else withTimeoutOrNull(25_000) { withContext(Dispatchers.IO) { Flanders.fetch(lat, lon, maxOf(radius, 2500)) } } }
            val osmJob = async { withTimeoutOrNull(15_000) { withContext(Dispatchers.IO) { Overpass.fetch(lat, lon, radius) } } }
            val fl = flJob.await()
            if (fl != null && fl.isNotEmpty()) { flStations = (flStations + fl).distinctBy { it.id }; withContext(Dispatchers.IO) { runCatching { java.io.File(ctx.filesDir, "flandre-cache.json").writeTextAtomic(Flanders.toJson(flStations)) } } }
            val found = osmJob.await()
            loadingScreen = false
            // Chargement demandé par l'utilisateur : une panne est toujours dite à l'écran, avec la raison technique (test7)
            val raison = Overpass.lastError.takeIf { it.isNotBlank() }?.let { " Raison : $it." } ?: ""
            if (fl != null && fl.isNotEmpty() && found == null) screenError = "${fl.size} borne(s) flamande(s) ajoutée(s) (données ouvertes). OpenStreetMap ne répond pas : la liste intégrée (extraite le ${DataUpdate.currentDate(ctx)}) reste affichée ; seules les bornes ajoutées depuis peuvent manquer.$raison"
            else if (found == null) screenError = "Le complément en ligne ne répond pas (serveurs OpenStreetMap occupés ou réseau faible). La liste intégrée de la Belgique (extraite le ${DataUpdate.currentDate(ctx)}) reste affichée : seules les bornes ajoutées à OpenStreetMap depuis cette date peuvent manquer. Détails : ⓘ → Journal de diagnostic.$raison"
            else {
                screenOsm = (screenOsm + found).distinctBy { it.id }
                withContext(Dispatchers.IO) { runCatching { java.io.File(ctx.filesDir, "osm-ecran-cache.json").writeTextAtomic(Flanders.toJson(screenOsm.takeLast(4000))) } }
            }
        }
    }

    fun chooseMode(m: Int) {
        mode = m
        prefs.edit().putInt("display_mode", m).apply()
        if (m == 2) {
            val cp = map?.cameraPosition
            val t = cp?.target
            if (cp != null && t != null && cp.zoom >= 12.0) loadScreen(Math.round(t.latitude * 200) / 200.0, Math.round(t.longitude * 200) / 200.0, 2000) // centre arrondi (≈ 500 m) : jamais la position exacte
            else Toast.makeText(ctx, "Zoomez sur la zone voulue (rue ou quartier), puis choisissez de nouveau ce mode.", Toast.LENGTH_LONG).show()
        }
        // « À essayer près de moi » : listes intégrées seulement, aucun appel réseau ici (les bornes flamandes se complètent par cellule de grille, LaunchedEffect(myPos))
        if (m == 3) requireLocation { locate { loc -> myPos = LatLng(loc.latitude, loc.longitude); myPosTs = System.currentTimeMillis() } }
    }

    // Liste mensuelle (case « Actualiser la liste de bornes ») : une seule requête par mois, zone Bruxelles-Enghien, gardée sur le téléphone.
    LaunchedEffect(autoRefresh) {
        val f = java.io.File(ctx.filesDir, "osm-cache.json")
        if (f.exists()) cacheOsm = withContext(Dispatchers.IO) { runCatching { Overpass.parse(f.readText()) }.getOrDefault(emptyList()) }
        if (autoRefresh && System.currentTimeMillis() - prefs.getLong("last_refresh", 0L) > 30L * 24 * 3600 * 1000) {
            val c0 = LatLng(50.85, 4.35) // zone fixe : la position de l'utilisateur n'est pas envoyée
            val raw = withContext(Dispatchers.IO) { Overpass.fetchBox(c0.latitude - 0.2, c0.longitude - 0.3, c0.latitude + 0.2, c0.longitude + 0.3) }
            if (raw != null) {
                val parsed = runCatching { Overpass.parse(raw) }.getOrNull()
                if (parsed != null && parsed.isNotEmpty()) {
                    withContext(Dispatchers.IO) { runCatching { f.writeTextAtomic(raw) } }
                    cacheOsm = parsed
                    prefs.edit().putLong("last_refresh", System.currentTimeMillis()).apply()
                }
            }
        }
    }

    LaunchedEffect(map) {
        if (map != null && hasLocation()) showMe()
    }

    // Bornes flamandes (données ouvertes) : cache local, puis rafraîchissement discret autour de la position (au plus une fois par jour et par zone).
    LaunchedEffect(Unit) {
        val f = java.io.File(ctx.filesDir, "flandre-cache.json")
        if (f.exists()) flStations = withContext(Dispatchers.IO) { runCatching { Flanders.fromJson(f.readText()) }.getOrDefault(emptyList()) }
    }
    LaunchedEffect(myPos) {
        val p = myPos ?: return@LaunchedEffect
        // Grille de 0,04° (≈ 4 km) : le serveur flamand ne voit qu'une cellule, jamais le point exact ; les anciennes clés sont purgées après 7 jours.
        val gLat = Math.round(p.latitude / 0.04) * 0.04; val gLon = Math.round(p.longitude / 0.04) * 0.04
        Flanders.clesAPurger(prefs.all, System.currentTimeMillis()).forEach { prefs.edit().remove(it).apply() }
        val key = "fl_%.2f_%.2f".format(java.util.Locale.US, gLat, gLon)
        if (System.currentTimeMillis() - prefs.getLong(key, 0L) < 24L * 3600 * 1000) return@LaunchedEffect
        if (!Flanders.isOn(ctx)) return@LaunchedEffect
        val fl = withContext(Dispatchers.IO) { Flanders.fetch(gLat, gLon, 4500) }
        if (fl != null) {
            prefs.edit().putLong(key, System.currentTimeMillis()).apply()
            if (fl.isNotEmpty()) { flStations = (flStations + fl).distinctBy { it.id }.takeLast(6000); withContext(Dispatchers.IO) { runCatching { java.io.File(ctx.filesDir, "flandre-cache.json").writeTextAtomic(Flanders.toJson(flStations)) } } }
        }
    }

    var syncStatus by remember { mutableStateOf("") }
    var lastSyncTry by remember { mutableStateOf(0L) } // 1.3.18 : dernier lancement de l'envoi
    fun markEssai(id: String) { if (essai) { prefs.edit().putStringSet("essai_ids", (prefs.getStringSet("essai_ids", emptySet()) ?: emptySet()) + id).apply(); essaiN = prefs.getStringSet("essai_ids", emptySet())?.size ?: 0 } }
    fun clearEssai() {
        if (demo) return
        val ex = prefs.getStringSet("essai_ids", emptySet()) ?: emptySet()
        userReleves = userReleves.filter { it.id !in ex }
        val reelles = userReleves.map { it.stationId }.toSet() // une borne créée en essai mais citée par un vrai relevé est gardée
        userStations = userStations.filter { it.id !in ex || it.id in reelles }; Store.saveUser(ctx, userStations, userReleves)
        userEtats = userEtats.filter { it.id !in ex }; Store.saveEtats(ctx, userEtats)
        userPastilles = userPastilles.filter { it.id !in ex }; Store.savePastilles(ctx, userPastilles)
        userFiches = userFiches.filter { it.id !in ex }; Store.saveFiches(ctx, userFiches)
        prefs.edit().remove("essai_ids").apply(); essaiN = 0
    }
    fun runSync() {
        if (demo) return
        lastSyncTry = System.currentTimeMillis()
        scope.launch {
            val ex = prefs.getStringSet("essai_ids", emptySet()) ?: emptySet()
            val local = (seedStations + userStations).associateBy { it.id }
            val res = withContext(Dispatchers.IO) { Sync.sync(ctx, userReleves.filter { it.id !in ex }, local + osmStations.associateBy { it.id }) }
            syncStatus = Sync.status
            // 1.3.18 : si la lecture des relevés échoue, on saute seulement cette lecture : les états, stickers et fiches en attente partent quand même.
            val parsed = if (res == null) null else runCatching { Sync.fromRows(res.first, (seedReleves + userReleves).map { it.id }.toSet() + (prefs.getStringSet("replaced_rids", emptySet()) ?: emptySet()), local.keys, Sync.ownCounts(userReleves, Sync.loadSynced(ctx))) }.getOrNull()
            if (res != null && parsed != null) { commuStations = parsed.first; commuReleves = parsed.second; Store.saveCommunity(ctx, res.first) }
            val raw = withContext(Dispatchers.IO) { Sync.syncEtats(ctx, userEtats.filter { it.id !in ex }, local + osmStations.associateBy { it.id }) }
            if (raw != null) runCatching { Sync.etatsFromRows(raw) }.getOrNull()?.let { commuEtats = it; Store.saveCommunityEtats(ctx, it) }
            val rawP = withContext(Dispatchers.IO) { Sync.syncPastilles(ctx, userPastilles.filter { it.id !in ex }, local + osmStations.associateBy { it.id }) }
            if (rawP != null) runCatching { Sync.pastillesFromRows(rawP) }.getOrNull()?.let { commuPastilles = it; Store.saveCommunityPastilles(ctx, it) }
            withContext(Dispatchers.IO) { Sync.fetchPastillePhones() }?.let { j -> runCatching { Pastilles.phonesFromRows(j) }.getOrNull()?.let { pastPhones = it; Store.savePhones(ctx, j) } }
            val rawF = withContext(Dispatchers.IO) { Sync.syncFiches(ctx, userFiches.filter { it.id !in ex }, local + osmStations.associateBy { it.id }) }
            if (rawF != null) runCatching { Sync.fichesFromRows(rawF) }.getOrNull()?.let { commuFiches = it; Store.saveCommunityFiches(ctx, it) }
        }
    }
    var lastSaved by remember { mutableStateOf<String?>(null) }
    var lastPast by remember { mutableStateOf<String?>(null) }
    var secondsPast by remember { mutableStateOf(0) }
    var lastReplaced by remember { mutableStateOf<List<Releve>>(emptyList()) } // 1.3.18 : relevés du jour remplacés par le dernier, rendus par « Annuler »
    fun saveReleve(stationId: String?, lat: Double, lon: Double, result: Result, newName: String = "", share: Boolean = true, remote: Boolean = false, ts: String = LocalDate.now().toString(), kw: Double? = null, motif: String = "", demarrage: String = "") {
        if (demo) { Toast.makeText(ctx, "Mode démo : rien n'est enregistré ni envoyé.", Toast.LENGTH_SHORT).show(); return }
        var sid = stationId
        var us = userStations
        if (sid == null) {
            sid = "user-" + UUID.randomUUID().toString().take(12)
            markEssai(sid) // borne créée en mode essai : marquée, donc jamais exportée ni envoyée
            us = us + Station(sid, newName.trim().ifBlank { "Nouvelle borne" }, "", lat, lon, "AC", "", if (share) "user" else "privee")
        } else if (seedStations.none { it.id == sid } && us.none { it.id == sid }) {
            val o = byId[sid]
            if (o != null) us = us + o
        }
        val rid = "u" + UUID.randomUUID().toString().replace("-", "").take(16)
        markEssai(rid)
        val exE = prefs.getStringSet("essai_ids", emptySet()) ?: emptySet() // un relevé d'essai ne remplace jamais un vrai relevé, et inversement
        val replaced = userReleves.filter { it.stationId == sid && it.ts == ts && it.car == myCar && !it.seed && ((it.id in exE) == essai) }
        lastReplaced = replaced
        // Un relevé corrigé le même jour : l'ancien reste sur le serveur ; on retient son identifiant pour ne pas le réafficher comme relevé « de la communauté ».
        if (replaced.isNotEmpty()) prefs.edit().putStringSet("replaced_rids", (prefs.getStringSet("replaced_rids", emptySet()) ?: emptySet()) + replaced.map { it.id }).apply()
        val ur = userReleves.filterNot { it.stationId == sid && it.ts == ts && it.car == myCar && !it.seed && ((it.id in exE) == essai) } + Releve(rid, sid, ts, result, "", false, myCar, remote, kw, motif, demarrage)
        userStations = us
        userReleves = ur
        Store.saveUser(ctx, us, ur)
        selectedId = sid
        lastSaved = rid
    }
    var secondsLeft by remember { mutableStateOf(0) }
    // Envoi différé de 8 s avec décompte visible : le temps d'annuler une erreur.
    LaunchedEffect(lastSaved) {
        if (lastSaved == null) return@LaunchedEffect
        secondsLeft = 8
        while (secondsLeft > 0) { delay(1000); secondsLeft-- }
        lastSaved = null
        runSync()
    }
    fun undoLast() {
        val rid = lastSaved ?: return
        // 1.3.18 : annuler rend aussi le relevé que celui-ci remplaçait.
        userReleves = Annulation.releves(userReleves, rid, lastReplaced)
        if (lastReplaced.isNotEmpty()) prefs.edit().putStringSet("replaced_rids", Annulation.masques(prefs.getStringSet("replaced_rids", emptySet()) ?: emptySet(), lastReplaced)).apply()
        lastReplaced = emptyList()
        Store.saveUser(ctx, userStations, userReleves)
        lastSaved = null
    }
    LaunchedEffect(lastPast) {
        if (lastPast == null) return@LaunchedEffect
        secondsPast = 8
        while (secondsPast > 0) { delay(1000); secondsPast-- }
        lastPast = null
        runSync()
    }
    fun undoPast() {
        val pid = lastPast ?: return
        userPastilles = userPastilles.filter { it.id != pid }
        Store.savePastilles(ctx, userPastilles)
        lastPast = null
    }

    fun saveFiche(s: Station, points: Int?, plugs: Int?, kw: Double?, contact: String? = null, pastille: String? = null) {
        if (demo) { Toast.makeText(ctx, "Mode démo : rien n'est enregistré ni envoyé.", Toast.LENGTH_SHORT).show(); return }
        val us = if (seedStations.none { it.id == s.id } && userStations.none { it.id == s.id }) userStations + s else userStations
        if (us !== userStations) { userStations = us; Store.saveUser(ctx, us, userReleves) }
        userFiches = userFiches + Fiche("f" + UUID.randomUUID().toString().replace("-", "").take(16), s.id, s.name, s.lat, s.lon, points, plugs, kw, System.currentTimeMillis(), contact, pastille)
        userFiches.lastOrNull()?.let { markEssai(it.id) }
        Store.saveFiches(ctx, userFiches)
        Toast.makeText(ctx, "Fiche enregistrée, merci.", Toast.LENGTH_SHORT).show()
        runSync()
    }

    /** Enregistre une pastille vue (constat visuel) ; une fois par borne, pastille et jour. */
    fun savePastille(s: Station, code: String, tested: Boolean) {
        if (demo) { Toast.makeText(ctx, "Mode démo : rien n'est enregistré ni envoyé.", Toast.LENGTH_SHORT).show(); return }
        val now = System.currentTimeMillis()
        if (Pastilles.isDup(userPastilles, s.id, code, now)) { Toast.makeText(ctx, "Déjà enregistré aujourd'hui pour cette borne.", Toast.LENGTH_SHORT).show(); return }
        val us = if (seedStations.none { it.id == s.id } && userStations.none { it.id == s.id }) userStations + s else userStations
        if (us !== userStations) { userStations = us; Store.saveUser(ctx, us, userReleves) }
        val pid = "p" + UUID.randomUUID().toString().replace("-", "").take(16)
        markEssai(pid)
        userPastilles = userPastilles + Pastille(pid, s.id, code, tested, now)
        Store.savePastilles(ctx, userPastilles)
        lastPast = pid // envoi différé de 8 s (voir LaunchedEffect), comme pour un relevé : le temps d'annuler
    }

    fun addStationHere(ll: LatLng, name: String, points: Int?, plugs: Int?, kw: Double?) {
        if (demo) { Toast.makeText(ctx, "Mode démo : rien n'est enregistré ni envoyé.", Toast.LENGTH_SHORT).show(); return }
        val s = Station("user-" + UUID.randomUUID().toString().take(12), name, "", ll.latitude, ll.longitude, "AC", "", "user")
        markEssai(s.id)
        userStations = userStations + s
        Store.saveUser(ctx, userStations, userReleves)
        selectedId = s.id; tapEstimate = null
        if (points != null || plugs != null || kw != null) saveFiche(s, points, plugs, kw) else runSync()
        Toast.makeText(ctx, "Borne ajoutée : vous pouvez maintenant signaler son état ou un essai.", Toast.LENGTH_LONG).show()
    }

    /** Enregistre un état de borne (une fois par borne, état et jour) ; envoi immédiat en arrière-plan. */
    fun saveEtat(s: Station, kind: EtatKind, declared: Boolean, car: String, source: String, at: Long = System.currentTimeMillis()) {
        if (demo) { Toast.makeText(ctx, "Mode démo : rien n'est enregistré ni envoyé.", Toast.LENGTH_SHORT).show(); return }
        val today = LocalDate.now().toString()
        val atDay = java.time.Instant.ofEpochMilli(at).atZone(java.time.ZoneId.systemDefault()).toLocalDate().toString()
        val dup = userEtats.any { it.stationId == s.id && it.kind == kind && it.declared == declared && java.time.Instant.ofEpochMilli(it.ts).atZone(java.time.ZoneId.systemDefault()).toLocalDate().toString() == atDay }
        if (dup) { Toast.makeText(ctx, "Déjà signalé aujourd'hui pour cette borne.", Toast.LENGTH_SHORT).show(); return }
        val us = if (seedStations.none { it.id == s.id } && userStations.none { it.id == s.id }) { userStations + s } else userStations
        if (us !== userStations) { userStations = us; Store.saveUser(ctx, us, userReleves) }
        // « Panne réglée » doit toujours être plus récente que la panne qu'elle annule, même si l'heure du téléphone est en retard sur celle du serveur.
        val atFinal = if (kind == EtatKind.REPARE) maxOf(at, (activeEtatsM.filter { it.stationId == s.id && (it.kind == EtatKind.PANNE || it.kind == EtatKind.NEMARCHEPAS) }.maxOfOrNull { it.ts } ?: 0L) + 1000L) else at
        val e = Etat("e" + UUID.randomUUID().toString().replace("-", "").take(16), s.id, kind, declared, car, source, atFinal)
        userEtats = userEtats + e
        markEssai(e.id)
        Store.saveEtats(ctx, userEtats)
        Toast.makeText(ctx, if (declared) "Enregistré : déclaré, non vérifié." else if (kind == EtatKind.REPARE) "Panne effacée." else "Signalement enregistré.", Toast.LENGTH_SHORT).show()
        runSync()
    }

    LaunchedEffect(Unit) {
        // Copie locale des relevés partagés : la carte reste complète hors ligne.
        Store.loadCommunity(ctx)?.let { txt ->
            runCatching { Sync.fromRows(txt, (seedReleves + userReleves).map { it.id }.toSet() + (prefs.getStringSet("replaced_rids", emptySet()) ?: emptySet()), (seedStations + userStations).map { it.id }.toSet(), Sync.ownCounts(userReleves, Sync.loadSynced(ctx))) }.getOrNull()?.let { commuStations = it.first; commuReleves = it.second }
        }
        runSync()
    }

    // 1.3.18 : au retour dans l'application, un envoi resté « en attente » repart (réseau revenu entre-temps). Pas pendant le délai d'annulation : l'envoi part de toute façon à la fin des 8 s.
    val cycle = LocalLifecycleOwner.current.lifecycle
    var retours by remember { mutableStateOf(0) }
    DisposableEffect(cycle) {
        val o = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) retours++ }
        cycle.addObserver(o)
        onDispose { cycle.removeObserver(o) }
    }
    LaunchedEffect(retours) { if (lastSaved == null && lastPast == null && Sync.aRelancer(syncStatus, lastSyncTry, System.currentTimeMillis())) runSync() }

    androidx.activity.compose.BackHandler(enabled = selectedId != null || tapEstimate != null) { selectedId = null; tapEstimate = null }

    Box(Modifier.fillMaxSize()) {
        MapContainer(
            modifier = Modifier.fillMaxSize(),
            onReady = { m, st -> map = m; style = st },
            onStationTap = { id -> selectedId = id; tapEstimate = null },
            onMapTap = { ll -> selectedId = null; tapEstimate = Pair(ll, Estimation.estimate(ll.latitude, ll.longitude, ev)) }
        )

        Text(
            (if (demo) "Mode démo : position fictive, rien n'est enregistré ni envoyé" else if (essai) "Mode essai : vos saisies restent sur ce téléphone, rien n'est envoyé" else "${nReleves.size} relevés · $nBornes bornes couvertes${if (syncStatus.isNotBlank()) " · $syncStatus" else ""}") + " · © OpenStreetMap contributors · OpenFreeMap · v${BuildConfig.VERSION_NAME}",
            fontSize = 12.sp, color = Color(0xFF374151), maxLines = 4, lineHeight = 14.sp,
            modifier = Modifier.align(Alignment.BottomStart).windowInsetsPadding(WindowInsets.systemBars.only(WindowInsetsSides.Bottom)).padding(start = 8.dp, bottom = 128.dp, end = 80.dp).background(Color(0xE6FFFFFF)).padding(horizontal = 4.dp)
        )

        Column(Modifier.align(Alignment.TopStart).windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)).padding(8.dp)) {
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                TopChip(selected = false, onClick = { showCar = true }, modifier = Modifier.widthIn(max = 200.dp)) { Text(myCar, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) }
                TopChip(selected = false, onClick = { showAbout = true }, modifier = Modifier.semantics { contentDescription = "À propos, licences et diagnostic" }) { Text("ⓘ") }
                TopChip(selected = false, onClick = { showFaq = true }) { Text("FAQ") }
                TopChip(selected = showGrid, onClick = { showGrid = !showGrid }) { Text("Zones (expérimental)") }
                TopChip(selected = mode != 0 || fltKw != 0 || fltOk || fltNew, onClick = { showModes = true }) { Text(if (loadingScreen) "Bornes…" else (when (mode) { 1 -> "Bornes : près d'un relevé"; 2 -> "Bornes : + en ligne"; 3 -> "Bornes : éclaireur"; else -> "Bornes" }) + (if (fltKw != 0 || fltOk || fltNew) " · filtrées" else "")) }
                TopChip(selected = false, onClick = { showUrgence = true; requireLocation { locate { loc -> myPos = LatLng(loc.latitude, loc.longitude); myPosTs = System.currentTimeMillis() } } }, modifier = Modifier.semantics { contentDescription = "Urgence batterie : bornes proches pour votre voiture" }) { Text("🔋 Urgence") }
            }
            if (visible.isEmpty() && !loadingScreen && !showWelcome) {
                val why = when {
                    fltNew && newPool.isEmpty() -> "Aucune nouvelle borne pour le moment. « Nouvelle » = entrée dans notre liste depuis 45 jours, ou trouvée en ligne et absente de la liste (choisissez « Compléter en ligne » sur une zone, puis revenez). Notre registre des premières vues ne date que de fin novembre : il est vide tant qu'aucune borne n'a été ajoutée depuis."
                    visibleAll.isNotEmpty() && (fltKw != 0 || fltOk) -> "Aucune borne ne correspond à vos filtres (puissance minimale, « ça a déjà chargé »)."
                    mode == 3 && myPos == null -> "« Bornes : éclaireur » a besoin de votre position : touchez le bouton bleu en bas à droite pour vous localiser."
                    mode == 3 -> "Aucune borne non essayée à moins de 2 km de vous."
                    mode == 1 -> "Aucun relevé n'est encore enregistré : « Bornes : près d'un relevé » n'a rien à montrer."
                    fltKw != 0 || fltOk || fltNew -> "Aucune borne ne correspond à vos filtres (puissance minimale, « ça a déjà chargé », « nouvelles bornes »)."
                    else -> "Aucune borne à afficher pour le moment (les données sont peut-être encore en cours de chargement)."
                }
                Card(Modifier.padding(top = 6.dp).fillMaxWidth()) {
                    Column(Modifier.padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 2.dp)) {
                        Text("Carte vide : $why", fontSize = 13.sp)
                        TextButton(onClick = { showModes = true }) { Text("Changer l'affichage (Bornes)") }
                    }
                }
            }
            var legendOpen by remember { mutableStateOf(prefs.getBoolean("legend_open2", false)) }
            Column(
                Modifier.padding(top = 6.dp).clip(MaterialTheme.shapes.medium).background(Color(0xF2FFFFFF)).heightIn(max = 380.dp).verticalScroll(rememberScrollState()).clickable { legendOpen = !legendOpen; prefs.edit().putBoolean("legend_open2", legendOpen).apply() }.heightIn(min = 48.dp).padding(horizontal = 10.dp, vertical = 4.dp)
                    .semantics { contentDescription = if (legendOpen) "Légende de la carte, touchez pour replier" else "Légende de la carte, touchez pour déplier" },
                verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically)
            ) {
                Text(if (legendOpen) "Légende ▾" else "Légende ▸", fontSize = 13.sp, color = Color(0xFF111827), fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                if (legendOpen) {
                    Text("Zones estimées (bouton « Zones ») : du rouge au vert, plus pâle = moins sûr", fontSize = 12.sp, color = Color(0xFF374151))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { for (z in LEGEND_ZONES) Legend(z.color, z.text, square = true) }
                    Legend(COLOR_OK, "✓ ça charge"); Legend(COLOR_NO, "✕ ne charge pas"); Legend(COLOR_MIX, "± essais opposés"); Legend(COLOR_NONE, "pas essayée")
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(16.dp).clip(CircleShape).background(Color(0xFF8FBF98)).border(3.dp, Color(0xFF374151), CircleShape))
                        Text("Contour gris foncé épais = essayée seulement avec un autre modèle que le vôtre (la couleur est celle de ces essais)", fontSize = 12.sp, color = Color(0xFF374151), modifier = Modifier.weight(1f).padding(start = 8.dp))
                    }
                    LegendRing(dashed = false, color = "#7e22ce", double = true, text = "Double anneau violet = borne à essayer, classée « 400 V » par la concession de Bruxelles Mobilité : probablement compatible (hypothèse, non vérifié) ; vérifiez le sticker vert sur place")
                    LegendRing(dashed = true, color = "#4b5563", text = "Anneau gris pointillé = borne de la liste « 230 V » de TotalEnergies (données du 16/11) : mono ou 3×230 V non précisé, probablement non compatible (hypothèse)")
                    LegendRing(dashed = false, color = "#b42318", text = "Anneau rouge = panne signalée (non vérifiée)")
                    LegendRing(dashed = true, color = "#1a56c4", text = "Anneau bleu pointillé = déclaré, non testé")
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(14.dp).clip(CircleShape).background(Color(0xFFBFE0C0))); Box(Modifier.padding(start = 2.dp).size(14.dp).clip(CircleShape).background(Color(0xFFEEBDBD))); Box(Modifier.padding(start = 2.dp).size(14.dp).clip(CircleShape).background(Color(0xFFC9CDD2)))
                        Text("Pour une borne pas encore essayée, l'application estime un résultat d'après les essais des bornes voisines (si « Zones » est activé) : point vert pâle = plutôt compatible, rose pâle = plutôt non, gris clair = estimation indécise (ni plutôt oui, ni plutôt non). C'est une estimation, pas un essai.", fontSize = 12.sp, color = Color(0xFF374151), modifier = Modifier.weight(1f).padding(start = 8.dp))
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(8.dp)).background(Color(0xFF1F2937)).padding(horizontal = 5.dp, vertical = 1.dp)) { Text("⚡20+", fontSize = 11.sp, color = Color.White, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold) }
                        Text("Puissance connue d'au moins 11 kW, 20 kW (ou 43 kW pour les voitures qui l'acceptent) ; sans badge : inconnue ou moins de 11 kW", fontSize = 12.sp, color = Color(0xFF374151), modifier = Modifier.weight(1f).padding(start = 8.dp))
                    }
                }
            }
        }

        Column(Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.systemBars.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)).padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            androidx.compose.material3.FloatingActionButton(
                onClick = { requireLocation { showMe() } },
                modifier = Modifier.align(Alignment.End).size(60.dp).semantics { contentDescription = "Centrer la carte sur ma position" },
                shape = CircleShape, containerColor = Color(0xFF1A73E8), contentColor = Color.White
            ) { LocateIcon() }
            val sel = selectedId?.let { byId[it] }
            if (sel != null) {
                StationCard(sel, releves, myCar, Etats.lines(Etats.shown(activeEtatsM, sel.id, releves)), nowTick, ficheMap[sel.id], onClose = { selectedId = null },
                    onReport = { r -> confirmReport = r }, pastilleText = Pastilles.summary(pastillesM, sel.id, phonesM), onPastille = { showPastille = true }, onQr = { qrFor = sel; qrTexts = null },
                    indice = Indice.of(sel, releves.filter { it.stationId == sel.id && (canonicalCar(it.car) ?: DEFAULT_CAR) == myCar }, ficheMap[sel.id]?.pastille, pastillesM),
                    onEtat = { showEtat = true }, onWarn = { showWarn = true }, onFiche = { showFiche = true },
                    onRename = if (sel.id.startsWith("user-")) ({ showRename = true }) else null,
                    voisinText = remember(sel.id, baseUnf, releves, myCar) { Voisins.hint(sel, baseUnf, releves, myCar) })
            }
            screenError?.let { msg ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(start = 12.dp, end = 4.dp, top = 8.dp)) {
                        Text(msg, fontSize = 13.sp)
                        Row {
                            TextButton(enabled = !loadingScreen, onClick = { lastScreen?.let { (a, b, c) -> loadScreen(a, b, c) } }) { Text(if (loadingScreen) "Nouvel essai…" else "Réessayer") }
                            TextButton(onClick = { screenError = null }) { Text("Fermer") }
                        }
                    }
                }
            }
            if (lastSaved != null) {
                Card(Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Relevé enregistré ✓ · envoi dans $secondsLeft s", Modifier.weight(1f))
                        TextButton(onClick = { undoLast() }) { Text("Annuler") }
                    }
                }
            }
            if (lastPast != null) {
                Card(Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Sticker enregistré ✓ · envoi dans $secondsPast s", Modifier.weight(1f))
                        TextButton(onClick = { undoPast() }) { Text("Annuler") }
                    }
                }
            }
            val te = tapEstimate
            if (sel == null && te != null) {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text("Estimation à cet endroit", style = MaterialTheme.typography.titleSmall)
                        Text(if (te.second.zone == Zone.INCONNUE) te.second.label else "${te.second.label} · ${te.second.zone.label}")
                        Text("Estimation expérimentale, fondée sur les relevés voisins : aucune garantie.", fontSize = 11.sp, color = Color.Gray)
                        Row {
                            TextButton(onClick = { newStationAt = te.first }) { Text("Ajouter une borne ici") }
                            TextButton(onClick = { tapEstimate = null }) { Text("Fermer") }
                        }
                    }
                }
            }
            if (sel == null) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { requireLocation { startReport(Result.OK) } },
                    modifier = Modifier.weight(1f).height(64.dp).semantics { contentDescription = "Ça charge : enregistrer un essai réussi ici" }, shape = MaterialTheme.shapes.extraLarge,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF15803D))
                ) { Text("✅ Ça charge", fontSize = 15.sp, maxLines = 1, softWrap = false) }
                Button(
                    onClick = { requireLocation { startReport(Result.REFUS) } },
                    modifier = Modifier.weight(1f).height(64.dp).semantics { contentDescription = "Ne charge pas : enregistrer un refus ici" }, shape = MaterialTheme.shapes.extraLarge,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD62728))
                ) { Text("❌ Ne charge pas", fontSize = 15.sp, maxLines = 1, softWrap = false) }
            }
        }
    }

    if (showWelcome) AlertDialog(
        onDismissRequest = {},
        title = { Text("Bienvenue") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Votre voiture :", style = MaterialTheme.typography.labelLarge)
                CARS.forEach { c -> ChoiceRow(myCar == c, c) { myCar = c } }
                Text("Smart : cette application ne concerne que le chargeur 22 kW triphasé (option d'origine), pas les versions 4,6 kW. Ne comptez jamais sur une seule borne : gardez une marge de batterie.", fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
                Text("Après une recharge, appuyez sur « Ça charge » ou « Ne charge pas » : l'app trouve la borne grâce au GPS. Votre relevé (borne, résultat, date, modèle) est partagé avec les autres conductrices et conducteurs ; jamais votre nom ni votre trajet. Votre position n\'est envoyée que si vous ajoutez une nouvelle borne et choisissez de la partager.", fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
            }
        },
        confirmButton = { TextButton(onClick = {
            Store.saveCar(ctx, myCar)
            ctx.getSharedPreferences("prefs", Context.MODE_PRIVATE).edit().putBoolean("welcomed", true).apply()
            showWelcome = false; showIntro = true
        }) { Text("Commencer") } }
    )

    if (showModes) AlertDialog(
        onDismissRequest = { showModes = false },
        title = { Text("Bornes affichées") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                SectionHead("1 · Que montrer sur la carte ?", top = 0)
                val opts = listOf(
                    "Toutes les bornes connues" to "Belgique, par défaut, hors ligne",
                    "Près des relevés" to "Seulement les bornes à moins de 1 km d'un relevé (là où quelqu'un a déjà essayé)",
                    "Compléter en ligne" to "OpenStreetMap et données ouvertes de Flandre, pour la zone affichée (réseau requis)",
                    "Éclaireur : essayer pour les autres" to "Bornes sans relevé à moins de 2 km de vous. En les essayant, vous aidez toute la communauté (sans garantie)"
                )
                opts.forEachIndexed { i, (t, d) ->
                    HorizontalDivider(color = Color(0xFFE5E7EB))
                    ChoiceRow(mode == i, t, 14, d) { chooseMode(i); showModes = false }
                }
                HorizontalDivider(color = Color(0xFFE5E7EB))
                Surface(color = Color(0xFFF3E8FF), shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    Column(Modifier.padding(10.dp)) {
                        Text("Le violet du mode « Éclaireur »", fontSize = 12.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, color = Color(0xFF581C87))
                        Text("◎ Double anneau violet : classée « 400 V » par la concession de Bruxelles Mobilité.", fontSize = 12.sp, color = Color(0xFF374151), modifier = Modifier.padding(top = 4.dp))
                        Text("Non vérifié, seul le sticker vert prouve.", fontSize = 12.sp, color = Color(0xFF374151), modifier = Modifier.padding(top = 4.dp))
                    }
                }
                SectionHead("2 · Filtres (enregistrés)", top = 20)
                listOf(0 to "Toutes les puissances", 11 to "Au moins 11 kW", 20 to "Au moins 20 kW", 43 to "Au moins 43 kW").filter { it.first != 43 || carAcceptsDc(myCar) || fltKw == 43 }.forEach { (v, t) -> ChoiceRow(fltKw == v, t, 13) { fltKw = v; prefs.edit().putInt("flt_kw", v).apply() } }
                CheckRow(fltOk, "Seulement les bornes où ça a déjà chargé avec ma voiture", 13) { fltOk = it; prefs.edit().putBoolean("flt_ok", it).apply() }
                CheckRow(fltNew, "Seulement les nouvelles bornes (ajoutées à la liste depuis 45 jours, ou trouvées en ligne et absentes de la liste)", 13) { fltNew = it; prefs.edit().putBoolean("flt_new", it).apply() }
                Text("Une borne récente a peut-être plus de chances d'être en 3×400 V + N : hypothèse, pas une mesure.", fontSize = 12.sp, color = Color(0xFF4B5563))
                Text("Une borne dont la puissance est inconnue reste affichée.", fontSize = 12.sp, color = Color(0xFF4B5563))
                SectionHead("3 · Mise à jour de la liste", top = 20)
                CheckRow(autoRefresh, "Actualiser les bornes de Bruxelles une fois par mois (1 à 2 Mo depuis OpenStreetMap ; zone fixe, votre position n'est pas envoyée). La liste de Belgique est déjà dans l'application.", 13) { autoRefresh = it; prefs.edit().putBoolean("auto_refresh", it).apply() }
                Text("Pour une autre zone du mode « zone affichée » : zoomez, puis rechoisissez ce mode.", fontSize = 12.sp, color = Color(0xFF4B5563), modifier = Modifier.padding(top = 6.dp))
            }
        },
        confirmButton = { TextButton(onClick = { showModes = false }) { Text("Fermer") } }
    )

    if (showFaq) FaqDialog(onDismiss = { showFaq = false })

    if (showIntro) IntroDialog(onDone = { showIntro = false })
    if (showCar) CarDialog(myCar, onDismiss = { showCar = false }) { c -> myCar = c; Store.saveCar(ctx, c); showCar = false }

    if (showAbout) AboutDialog(onDismiss = { showAbout = false },
        demo = demo,
        essai = essai, essaiCount = essaiN, onClearEssai = { clearEssai() }, onEssai = { on -> essai = on; prefs.edit().putBoolean("essai", on).apply() },
        onDemo = { on -> demo = on; if (on) { tapEstimate = null; val ll = LatLng(DEMO_LAT, DEMO_LON); myPos = ll; myPosTs = System.currentTimeMillis(); selectedId = null; map?.animateCamera(CameraUpdateFactory.newLatLngZoom(ll, 14.5)); showAbout = false } else { myPos = null; selectedId = null } },
        exportText = { val ex = prefs.getStringSet("essai_ids", emptySet()) ?: emptySet() // les saisies du mode essai ne sortent jamais du téléphone
            val reelles = userReleves.filter { it.id !in ex }; val rs = reelles.map { it.stationId }.toSet()
            Store.userJson(userStations.filter { it.id !in ex || it.id in rs }, reelles) },
        importText = { txt ->
            if (demo) "Mode démo : l'import est désactivé (rien n'est enregistré)." else if (essai) "Mode essai : l'import est désactivé, car il rendrait vos relevés « jamais envoyés » et exclus des exports. Quittez le mode essai (en bas de ⓘ), puis importez." else try {
                val (us, ur) = Store.importUser(txt, userStations, userReleves)
                val oldIds = userReleves.map { it.id }.toSet(); val oldSt = userStations.map { it.id }.toSet()
                val n = ur.size - userReleves.size; val nSt = us.size - userStations.size
                userStations = us; userReleves = ur
                Store.saveUser(ctx, us, ur)
                if (n > 0) runSync()
                if (n > 0 || nSt > 0) "$n relevé(s) et $nSt borne(s) ajouté(s)." + (if (n > 0) " Les relevés seront envoyés au serveur comme les vôtres (les bornes seules ne sont pas envoyées)." else "") else "Rien de nouveau : tout ce que contient ce fichier est déjà sur ce téléphone, ou n'est pas valide (position hors Belgique, date illisible)."
            } catch (e: Exception) { DiagLog.add("Import : ${e.javaClass.simpleName}"); "Ce fichier n'est pas un export de l'application." }
        },
        onListsUpdated = { scope.launch { embeddedOsm = withContext(Dispatchers.Default) { Store.loadEmbeddedOsm(ctx) }; bxStations = withContext(Dispatchers.Default) { Brussels.loadEmbedded(ctx) } } })

    selectedId?.let { byId[it] }?.let { sel ->
        if (showEtat) EtatDialog(sel, myCar, onQr = { showEtat = false; qrFor = sel; qrTexts = null }, hasPanne = Etats.shown(activeEtatsM, sel.id, releves).any { it.kind == EtatKind.PANNE || it.kind == EtatKind.NEMARCHEPAS }, onDismiss = { showEtat = false },
            onEtat = { kind, declared, car, source -> saveEtat(sel, kind, declared, car, source); showEtat = false },
            onPast = { result, date ->
                if (result != null) saveReleve(sel.id, sel.lat, sel.lon, result, remote = true, ts = date)
                else saveEtat(sel, EtatKind.PANNE, false, myCar, "plus sur place",
                    if (date == LocalDate.now().toString()) System.currentTimeMillis() else LocalDate.parse(date).atTime(12, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli())
                showEtat = false })
        if (showPastille) PastilleDialog(sel, onDismiss = { showPastille = false }, onFaq = { showPastille = false; showFaq = true }, onSave = { c, t -> savePastille(sel, c, t); showPastille = false })
        confirmReport?.let { r ->
            AlertDialog(onDismissRequest = { confirmReport = null },
                title = { Text(if (r == Result.OK) "Enregistrer « Ça charge » ?" else "Enregistrer « Ne charge pas » ?", maxLines = 2) },
                text = { Text("Relevé pour « ${sel.name} », avec votre $myCar. À n'utiliser que si vous avez vraiment essayé de charger ici : un relevé faux fausse la carte pour tout le monde.", fontSize = 14.sp) },
                confirmButton = { TextButton(onClick = { confirmReport = null; saveReleve(sel.id, sel.lat, sel.lon, r, remote = true) }) { Text("Enregistrer") } },
                dismissButton = { TextButton(onClick = { confirmReport = null }) { Text("Annuler") } })
        }
        if (showRename) RenameDialog(sel.name, onDismiss = { showRename = false }) { n -> if (!demo) { userStations = userStations.map { if (it.id == sel.id) it.copy(name = n) else it }; Store.saveUser(ctx, userStations, userReleves) }; showRename = false }
        if (showWarn) WarnDialog(sel, ficheMap[sel.id]?.contact, myCar, onDismiss = { showWarn = false })
        if (showFiche) FicheDialog(sel, ficheMap[sel.id], StationInfo.osmPoints(sel), onDismiss = { showFiche = false }, onSave = { p, q, k, c, pa -> saveFiche(sel, p, q, k, c, pa); showFiche = false })
    }
    newStationAt?.let { ll -> NewStationDialog(onDismiss = { newStationAt = null }, onSave = { n, p, q, k -> addStationHere(ll, n, p, q, k); newStationAt = null }) }
    qrFor?.let { qs ->
        val texts = qrTexts
        if (texts == null) QrScanDialog(onTexts = { t -> qrTexts = t }, onDismiss = { qrFor = null })
        else AlertDialog(onDismissRequest = { qrFor = null; qrTexts = null },
            title = { Row(verticalAlignment = Alignment.CenterVertically) { QrIcon(22.dp); Text("  QR lu(s) : ${texts.size}") } },
            text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                texts.forEach { txt ->
                    val found = QrBorne.find(txt, qrLearned)
                    val target: Station? = when (found) {
                        is QrBorne.Found.Station -> byId[found.id]?.takeIf { !(demo && it.kind == "privee") }
                        is QrBorne.Found.Concession -> baseAll.filter { Geo.distanceM(it.lat, it.lon, found.lat, found.lon) < 60.0 }.minByOrNull { Geo.distanceM(it.lat, it.lon, found.lat, found.lon) }
                        QrBorne.Found.Unknown -> null
                    }
                    Text("Code : ${QrBorne.key(txt).take(40)}", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    when {
                        target != null && target.id == qs.id -> Text("✓ C'est bien cette borne.", fontSize = 13.sp)
                        target != null -> {
                            Text("Ce code correspond à une autre borne : ${target.name}.", fontSize = 13.sp)
                            TextButton(onClick = { selectedId = target.id; tapEstimate = null; map?.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(target.lat, target.lon), 17.0)); qrFor = null; qrTexts = null }) { Text("Voir cette borne") }
                        }
                        found is QrBorne.Found.Concession -> Text("Référence reconnue (concession de Bruxelles Mobilité), mais aucune borne de la carte à moins de 60 m.", fontSize = 13.sp)
                        else -> {
                            Text(if (demo) "Code inconnu (mode démo : l'association est désactivée)." else "Code inconnu. Vous pouvez l'associer à cette borne, sur ce téléphone seulement : le prochain scan la retrouvera.", fontSize = 13.sp)
                            if (!demo) TextButton(onClick = {
                                qrLearned = qrLearned + (QrBorne.key(txt) to qs.id)
                                prefs.edit().putString("qr_associations", QrBorne.learnedToJson(qrLearned)).apply()
                                Toast.makeText(ctx, "Code associé à cette borne (sur ce téléphone).", Toast.LENGTH_SHORT).show()
                            }) { Text("Associer à « ${qs.name.take(30)} »") }
                        }
                    }
                }
                Text("Aucune photo n'est gardée : seul le texte du code est lu sur ce téléphone.", fontSize = 11.sp, color = Color(0xFF4B5563))
            } },
            confirmButton = { TextButton(onClick = { qrTexts = null }) { Text("Lire un autre QR") } },
            dismissButton = { TextButton(onClick = { qrFor = null; qrTexts = null }) { Text("Fermer") } })
    }
    if (showUrgence) UrgenceDialog(myPos, myPosTs, nowTick, baseAll, releves, myCar, activeEtatsM.filter { it.kind == EtatKind.PANNE }.map { it.stationId }.distinct().filter { id -> Etats.shown(activeEtatsM, id, releves).any { it.kind == EtatKind.PANNE } }.toSet(), ev, priors,
        ficheMap.mapNotNull { (k, v) -> v.kw?.let { k to it } }.toMap(),
        indiceOf = { st -> Indice.of(st, releves.filter { it.stationId == st.id && (canonicalCar(it.car) ?: DEFAULT_CAR) == myCar }, ficheMap[st.id]?.pastille, pastillesM) }, demo = demo, onRetry = { requireLocation { locate { loc -> myPos = LatLng(loc.latitude, loc.longitude); myPosTs = System.currentTimeMillis() } } }, onDismiss = { showUrgence = false })

    pending?.let { p ->
        ConfirmDialog(p, myCar, onDismiss = { pending = null }) { stationId, name, share, kw, motif, demarrage ->
            saveReleve(stationId, p.lat, p.lon, p.result, name, share, remote = stationId != null && (p.candidates.firstOrNull { it.first.id == stationId }?.second ?: 0.0) > 60.0, kw = kw, motif = motif, demarrage = demarrage)
            pending = null
        }
    }
}

/** Cible de géolocalisation dessinée (sans dépendance d'icônes). */
@Composable
fun LocateIcon() {
    androidx.compose.foundation.Canvas(Modifier.size(30.dp)) {
        val c = center; val r = size.minDimension * 0.30f; val w = size.minDimension * 0.09f
        drawCircle(Color.White, radius = r, center = c, style = androidx.compose.ui.graphics.drawscope.Stroke(w))
        drawCircle(Color.White, radius = size.minDimension * 0.12f, center = c)
        val o = size.minDimension * 0.5f; val i = r + w
        listOf(0f to -1f, 0f to 1f, -1f to 0f, 1f to 0f).forEach { (dx, dy) ->
            drawLine(Color.White, androidx.compose.ui.geometry.Offset(c.x + dx * i, c.y + dy * i), androidx.compose.ui.geometry.Offset(c.x + dx * o, c.y + dy * o), strokeWidth = w)
        }
    }
}

/** Entrées « zones » de la légende : toujours des carrés arrondis, aux teintes pâles de la carte (vérifié par un test). */
data class LegendEntry(val color: String, val text: String, val square: Boolean)
val LEGEND_ZONES = listOf(LegendEntry("#bfe0c0", "favorable", true), LegendEntry("#f1e3a8", "incertaine", true), LegendEntry("#eebdbd", "défavorable", true))

@Composable
fun LegendRing(dashed: Boolean, color: String, text: String, double: Boolean = false) {
    val bmp = remember(dashed, color, double) { ringBitmap(dashed, android.graphics.Color.parseColor(color), double).asImageBitmap() }
    Row(verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.foundation.Image(bitmap = bmp, contentDescription = null, modifier = Modifier.size(22.dp))
        Text(text, fontSize = 12.sp, color = Color(0xFF374151), modifier = Modifier.weight(1f).padding(start = 8.dp))
    }
}

@Composable
fun LegendHatched(text: String) {
    val bmp = remember { hatchedDiscBitmap(android.graphics.Color.parseColor("#7e22ce")).asImageBitmap() }
    Row(verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.foundation.Image(bitmap = bmp, contentDescription = null, modifier = Modifier.size(22.dp))
        Text(text, fontSize = 12.sp, color = Color(0xFF374151), modifier = Modifier.weight(1f).padding(start = 8.dp))
    }
}

@Composable
fun Legend(color: String, text: String, square: Boolean = false) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(12.dp).clip(if (square) androidx.compose.foundation.shape.RoundedCornerShape(2.dp) else CircleShape).background(Color(android.graphics.Color.parseColor(color))))
        Text(" $text", fontSize = 12.sp, maxLines = 1, softWrap = false)
    }
}


@Composable
fun StationCard(s: Station, releves: List<Releve>, myCar: String, etatLines: List<EtatLine>, now: Long, fiche: Fiche?, onClose: () -> Unit, onReport: (Result) -> Unit, onEtat: () -> Unit, onWarn: () -> Unit, onFiche: () -> Unit, onRename: (() -> Unit)? = null, pastilleText: String? = null, onPastille: () -> Unit = {}, indice: IndiceInfo? = null, onQr: () -> Unit = {}, voisinText: String? = null) {
    val ctx = LocalContext.current
    val mine = releves.filter { it.stationId == s.id }
    val verdicts = remember(mine, myCar) { verdictsByModel(mine, myCar) }
    var more by remember { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth()) {
        Box {
        Column(Modifier.padding(12.dp)) {
        val cardScroll = rememberScrollState()
        Column(Modifier.heightIn(max = 260.dp).verticalScroll(cardScroll)) {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f).padding(end = 48.dp)) {
                    Text(s.name, style = MaterialTheme.typography.titleMedium)
                    if (s.operator.isNotBlank() && !s.name.trim().equals(s.operator.trim(), ignoreCase = true)) Text(s.operator, fontSize = 13.sp, color = Color(0xFF4B5563))
                }
            }
            // Verdict pour ma voiture d'abord, puis les autres modèles : jamais de mélange entre modèles.
            verdicts.forEachIndexed { i, v ->
                val sym = when (statusSymbol(v.status.color)) { "ok" -> "✓ "; "no" -> "✕ "; "mix" -> "± "; else -> "" }
                val col = Color(android.graphics.Color.parseColor(v.status.color))
                if (i == 0) Text("Pour votre ${v.car} : $sym${v.status.label}", color = col, style = MaterialTheme.typography.titleSmall)
                else Text("${if (i == 1) "Autres modèles — " else ""}${v.car} : $sym${v.status.label}", color = col, fontSize = 13.sp)
            }
            StationInfo.addedLabel(s)?.let { Text("+ $it", fontSize = 13.sp, color = Color(0xFF0F5132)) }
            indice?.let { ind -> if (ind.niveau != Indice.ESSAYEE) {
                val full = "${ind.niveau} : ${ind.texte}"
                val key = Regex("(Hypothèse|Constat visuel) : probablement non compatible\\.").find(full)
                Text(
                    androidx.compose.ui.text.buildAnnotatedString {
                        append(full)
                        key?.let { addStyle(androidx.compose.ui.text.SpanStyle(color = Color(0xFFB42318), fontWeight = FontWeight.Bold), it.range.first, it.range.last + 1) }
                    },
                    fontSize = 13.sp, color = when (ind.favorable) { true -> Color(0xFF7E22CE); else -> Color(0xFF4B5563) }, fontWeight = if (ind.favorable == null) null else FontWeight.Medium
                )
            } }
            voisinText?.let { Text("📍 $it", fontSize = 13.sp, color = Color(0xFF1A4F8B), modifier = Modifier.padding(top = 2.dp)) }
            val h = StationInfo.history(mine, myCar)
            if (h.n > 0) Text((if (h.lastOk != null) "Dernière charge réussie ($myCar) : ${h.lastOk} · " else "Aucune charge réussie ($myCar) · ") + "${h.ok} sur ${h.n} essai${if (h.n > 1) "s" else ""}", fontSize = 13.sp)
            PlugRow(StationInfo.powerLabel(s, fiche?.kw, mine.mapNotNull { it.kw }.maxOrNull()), Plugs.of(s), StationInfo.sourceLabel(s), fiche?.points ?: StationInfo.osmPoints(s) ?: 1)
            (Fiches.describe(fiche?.points, fiche?.plugs) ?: StationInfo.osmPoints(s)?.let { "${it} point${if (it > 1) "s" else ""} de charge (${StationInfo.sourceLabel(s) ?: "source ouverte"})" })?.let { Text("🔌 $it", fontSize = 13.sp) }
            StationInfo.address(s)?.let { Text("📍 $it", fontSize = 13.sp) }
            StationInfo.phases(s)?.let { Text("⚡ Courant alternatif $it (supposé, d'après les données ouvertes de Bruxelles : à confirmer sur la borne ; selon charge.brussels, le sticker vert indique 3×400 V + N)", fontSize = 13.sp) }
            if (s.anneauEv(mine.filter { (canonicalCar(it.car) ?: DEFAULT_CAR) == myCar })) Text("🟣 Triphasée 22 kW ou 11 kW d'après le flux d'EnergyVision (20/11) : à essayer (hypothèse). Le flux ne dit rien du neutre ; le sticker vert reste la seule preuve.", fontSize = 13.sp, color = Color(0xFF7E22CE))
            val pastilleLine = pastilleText ?: fiche?.pastille?.let { pastilleLabel(it) }?.let { "Sticker vu sur la borne : $it (constat visuel, non vérifié)" }
            if (pastilleLine != null) {
                // étiquette : rond de la couleur de l'autocollant (bleu, vert, blanc à contour rouge ; gris si autre ou aucune)
                val dot = when {
                    pastilleLine.contains("bleu", true) -> Color(0xFF1D4ED8)
                    pastilleLine.contains("vert", true) -> Color(0xFF16A34A)
                    pastilleLine.contains("blanc", true) -> Color.White
                    else -> Color(0xFF9CA3AF)
                }
                val edge = if (pastilleLine.contains("blanc", true)) Color(0xFFB91C1C) else dot
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(16.dp).clip(CircleShape).background(dot).border(2.dp, edge, CircleShape))
                    Text(pastilleLine, fontSize = 13.sp, modifier = Modifier.padding(start = 6.dp))
                }
            }
            val limited = StationInfo.accessLabel(s)?.let { it.startsWith("Semi") || it.startsWith("Accès") } == true
            StationInfo.accessLabel(s)?.let { Text((if (limited) "⚠ " else "🔒 ") + it, fontSize = 13.sp, color = if (limited) Color(0xFFB42318) else Color(0xFFB45309), fontWeight = if (limited) FontWeight.Medium else null) }
            StationInfo.openingHours(s)?.let { val h24 = it.trim() == "24/7"; Text((if (h24) "Horaires : " else "⚠ Horaires (à vérifier avant d'y aller) : ") + it, fontSize = 13.sp, color = if (h24) Color(0xFF4B5563) else Color(0xFFB42318)) }
            etatLines.forEach { l ->
                Text((if (l.declared) "◌ " else if (l.kind == EtatKind.PANNE) "⚠ " else "• ") + Etats.lineText(l, now), fontSize = 13.sp,
                    color = if (l.kind == EtatKind.PANNE || l.kind == EtatKind.NEMARCHEPAS) Color(0xFFB42318) else Color.DarkGray)
            }
            Column(Modifier.heightIn(max = 90.dp).verticalScroll(rememberScrollState())) {
                mine.sortedByDescending { it.ts }.forEach {
                    val r = if (it.result == Result.OK) "✓ ça charge" else if (it.result == Result.REFUS) "✕ ne charge pas" else "limité"
                    val c = canonicalCar(it.car) ?: DEFAULT_CAR
                    Text("• ${if (it.ts.length == 7) it.ts.substring(5, 7) + "/" + it.ts.substring(0, 4) else it.ts} : $r" + (if (c != myCar) " ($c)" else "") + (if (it.remote) " · à distance" else "") + (motifLabel(it.motif)?.let { m -> " · $m" } ?: "") + (if (it.kw != null) " · ${String.format(java.util.Locale.FRANCE, "%.1f", it.kw)} kW" else ""), fontSize = 13.sp)
                }
            }
        }
        if (cardScroll.canScrollForward) Text("▾ la fiche continue : faites défiler", fontSize = 12.sp, color = Color(0xFF1A4F8B), modifier = Modifier.padding(top = 4.dp))
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Button(onClick = { onReport(Result.OK) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp).semantics { contentDescription = "Ça charge sur cette borne" }, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF15803D))) { Text("✅ Ça charge", fontSize = 13.sp, maxLines = 1, softWrap = false) }
            Button(onClick = { onReport(Result.REFUS) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp).semantics { contentDescription = "Ne charge pas sur cette borne" }, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFB91C1C))) { Text("❌ Ne charge pas", fontSize = 13.sp, maxLines = 1, softWrap = false) }
            Column(Modifier.width(78.dp).clickable(onClick = onPastille).semantics { contentDescription = "Sticker sur la borne : déclarer le sticker de compatibilité collé sur la borne (simple constat visuel)" }, horizontalAlignment = Alignment.CenterHorizontally) {
                StickerIcon(34.dp)
                Text("Sticker sur la borne", fontSize = 11.sp, maxLines = 2, textAlign = androidx.compose.ui.text.style.TextAlign.Center, lineHeight = 12.sp)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = {
                val uri = Uri.parse("geo:${s.lat},${s.lon}?q=${s.lat},${s.lon}(${Uri.encode(s.name)})")
                ctx.safeStart(Intent(Intent.ACTION_VIEW, uri))
            }, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp)) { Text("Itinéraire", maxLines = 1, softWrap = false, fontSize = 13.sp) }
            TextButton(onClick = onEtat, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp)) { Text("État / panne…", maxLines = 1, softWrap = false, fontSize = 13.sp) }
            TextButton(onClick = onQr, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp), modifier = Modifier.semantics { contentDescription = "Lire le QR code ou code-barres de cette borne" }) { QrIcon(18.dp); Text(" QR") }
            Box {
                TextButton(onClick = { more = true }, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp)) { Text("Plus…", maxLines = 1, softWrap = false, fontSize = 13.sp) }
                DropdownMenu(expanded = more, onDismissRequest = { more = false }) {
                    DropdownMenuItem(text = { Text("Compléter la fiche") }, onClick = { more = false; onFiche() })
                    if (onRename != null) DropdownMenuItem(text = { Text("Renommer la borne (adresse)") }, onClick = { more = false; onRename() })
                    if (s.kind != "privee" && !s.id.startsWith("priv") && StationInfo.accessLabel(s) != "Accès privé") DropdownMenuItem(text = { Text("Prévenir l'exploitant") }, onClick = { more = false; onWarn() })
                }
            }
        }
        }
        // Croix de fermeture épinglée (ne défile pas avec la fiche), grande et contrastée.
        Box(
            Modifier.align(Alignment.TopEnd).size(48.dp).clickable(onClick = onClose).semantics { contentDescription = "Fermer la fiche" },
            contentAlignment = Alignment.Center
        ) {
            Box(Modifier.size(34.dp).clip(CircleShape).background(Color(0xFF374151)), contentAlignment = Alignment.Center) {
                Text("✕", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
        }
        }
    }
}

@Composable
fun Countdown(total: Int, key: Any): Int {
    var left by remember(key) { mutableStateOf(total) }
    LaunchedEffect(key) { while (left > 0) { delay(1000); left-- } }
    return left
}

@Composable
fun ConfirmDialog(p: Pending, car: String, onDismiss: () -> Unit, onConfirm: (String?, String, Boolean, Double?, String, String) -> Unit) {
    var motif by remember { mutableStateOf("") }
    var demarrage by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var kwText by remember { mutableStateOf("") }
    var share by remember { mutableStateOf(false) } // une nouvelle borne prend la position GPS : non partagée tant que l'utilisateur ne coche pas
    var chosen by remember(p.candidates) { mutableStateOf<String?>(p.candidates.firstOrNull()?.first?.id) }
    var isNew by remember(p.candidates) { mutableStateOf(p.candidates.isEmpty()) }
    val verdict = if (p.result == Result.OK) "✅ Ça charge" else "❌ Ne charge pas"
    val left = Countdown(if (p.phase == 0) 15 else 10, p.phase)
    val ready = p.phase == 2 || (p.phase == 1 && p.candidates.isNotEmpty())
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(verdict) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Voiture : $car", fontSize = 13.sp, color = Color(0xFF4B5563))
                if (p.phase == 0) {
                    Text("Étape 1 sur 2 · position GPS (au plus ${left} s)", fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 8.dp))
                    LinearProgressIndicator(progress = { (15 - left) / 15f }, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp))
                    Text("Placez-vous près de la borne, à l'extérieur si possible. « Enregistrer » s'activera dès que la position est connue ; sans position, annulez et touchez la borne sur la carte.", fontSize = 13.sp)
                } else {
                    if (p.phase == 1) {
                        Text("Étape 2 sur 2 · recherche de la borne (au plus ${left} s)", fontWeight = FontWeight.Medium, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
                        LinearProgressIndicator(progress = { (10 - left) / 10f }, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp))
                        if (!ready) Text("« Enregistrer » s'activera dès qu'une borne est trouvée, ou après ce délai.", fontSize = 13.sp)
                    }
                    Text("Borne :", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 6.dp))
                    p.candidates.distinctBy { it.first.id }.take(4).forEach { (s, d) -> ChoiceRow(!isNew && chosen == s.id, "${s.name} (${d.toInt()} m)", 13) { isNew = false; chosen = s.id } }
                    ChoiceRow(isNew, "Nouvelle borne à ma position", 13) { isNew = true }
                    if (p.result == Result.OK) {
                        OutlinedTextField(value = kwText, onValueChange = { kwText = it.take(6) }, label = { Text("Puissance vue, en kW (facultatif)") }, singleLine = true, modifier = Modifier.padding(top = 6.dp))
                        Text("Notez la valeur maximale lue à l'écran de la voiture ou de la borne. Elle peut varier (charge intelligente).", fontSize = 12.sp, color = Color(0xFF4B5563))
                    }
                    if (p.result == Result.REFUS) {
                        Text("Que s'est-il passé ? (facultatif, une touche)", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
                        MOTIFS.forEach { (code, lib) -> ChoiceRow(motif == code, lib, 13) { motif = if (motif == code) "" else code } }
                    }
                    Text("Comment la charge a-t-elle été démarrée ? (facultatif)", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
                    DEMARRAGES.forEach { (code, lib) -> ChoiceRow(demarrage == code, lib, 13) { demarrage = if (demarrage == code) "" else code } }
                    if (isNew) {
                        OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Nom ou adresse (facultatif)") }, singleLine = true)
                        CheckRow(share, "Partager cette borne (sa position) avec les autres. À cocher seulement pour une borne publique ; laissez décoché pour une borne privée ou à domicile.", 13) { share = it }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(if (isNew) null else chosen, name, share, Etats.parseKw(kwText), motif, demarrage) }, enabled = ready) { Text("Enregistrer") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } }
    )
}

/** Titre de section en bandeau : sépare nettement les parties d'une longue fenêtre. */
@Composable
fun SectionHead(text: String, top: Int = 16) {
    Surface(color = Color(0xFFE5ECF6), shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth().padding(top = top.dp, bottom = 4.dp)) {
        Text(text, fontSize = 14.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, color = Color(0xFF1F2937), modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp).semantics { heading() })
    }
}

@Composable
fun AboutDialog(onDismiss: () -> Unit, demo: Boolean = false, onDemo: (Boolean) -> Unit = {}, essai: Boolean = false, essaiCount: Int = 0, onClearEssai: () -> Unit = {}, onEssai: (Boolean) -> Unit = {}, onListsUpdated: () -> Unit = {}, exportText: () -> String = { "" }, importText: (String) -> String = { "" }) {
    val ctx = LocalContext.current
    val aScope = rememberCoroutineScope()
    var dataMsg by remember { mutableStateOf("") }
    val exportLauncher = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) dataMsg = try {
            val txt = exportText()
            ctx.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(txt.toByteArray(Charsets.UTF_8)) }
            "Fichier enregistré. Gardez-le (courriel, nuage, ordinateur) : vous pourrez le réimporter."
        } catch (e: Exception) { DiagLog.add("Export : ${e.javaClass.simpleName}"); "Échec de l'enregistrement du fichier." }
    }
    val importLauncher = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) dataMsg = try {
            val bytes = ctx.contentResolver.openInputStream(uri)!!.use { ins -> val buf = java.io.ByteArrayOutputStream(); val chunk = ByteArray(65536); var tot = 0
                while (true) { val k = ins.read(chunk); if (k < 0) break; tot += k; if (tot > 5_000_000) break; buf.write(chunk, 0, k) }
                if (tot > 5_000_000) ByteArray(5_000_001) else buf.toByteArray() }
            if (bytes.size > 5_000_000) "Fichier trop gros pour être un export de l'application." else importText(String(bytes, Charsets.UTF_8))
        } catch (e: Exception) { DiagLog.add("Import : ${e.javaClass.simpleName}"); "Fichier illisible ou qui n'est pas un export de l'application." }
    }
    var updMsg by remember { mutableStateOf("") }
    var updBusy by remember { mutableStateOf(false) }
    var showLog by remember { mutableStateOf(false) }
    var showRaccordA by remember { mutableStateOf(false) }
    if (showRaccordA) RaccordDialog { showRaccordA = false }
    if (showLog) {
        var txt by remember { mutableStateOf(DiagLog.text()) }
        var confirmClear by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { showLog = false },
            title = { Text("Journal de diagnostic") },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) { Text(txt, fontSize = 11.sp, lineHeight = 14.sp) } },
            confirmButton = { TextButton(onClick = {
                val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                cm.setPrimaryClip(android.content.ClipData.newPlainText("journal", DiagLog.copyText()))
                Toast.makeText(ctx, "Journal copié (les plus récentes lignes)", Toast.LENGTH_SHORT).show()
            }) { Text("Copier") } },
            dismissButton = { Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { if (confirmClear) { DiagLog.clear(); txt = DiagLog.text(); confirmClear = false } else confirmClear = true },
                    colors = ButtonDefaults.textButtonColors(contentColor = Color(0xFFB42318))) { Text(if (confirmClear) "Toucher encore : effacer" else "Effacer") }
                androidx.compose.foundation.layout.Spacer(Modifier.width(28.dp))
                TextButton(onClick = { showLog = false }) { Text("Fermer") }
            } }
        )
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Bornes Smart et Zoé") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Version ${BuildConfig.VERSION_NAME} · licence GPL-3.0", fontSize = 13.sp, color = Color(0xFF4B5563))
                SectionHead("Mises à jour", top = 4)
                TextButton(enabled = !updBusy, onClick = { updBusy = true; updMsg = "Vérification…"; aScope.launch { val (ch, m) = withContext(Dispatchers.IO) { DataUpdate.update(ctx) }; updMsg = m; updBusy = false; if (ch) onListsUpdated() } }) { Text("Mettre à jour les listes de bornes maintenant") }
                if (updMsg.isNotEmpty()) Text(updMsg, fontSize = 13.sp)
                if (!AppUpdate.enabled || AppUpdate.isStoreInstall(AppUpdate.installer(ctx))) Text("Installée par un magasin d'applications : c'est lui qui gère les mises à jour de l'application.", fontSize = 13.sp, color = Color(0xFF4B5563))
                else {
                    var appUpdMsg by remember { mutableStateOf("") }
                    var appOff by remember { mutableStateOf(AppUpdate.isDisabled(ctx)) }
                    var found by remember { mutableStateOf<AppUpdate.Info?>(null) }
                    TextButton(onClick = { appUpdMsg = "Vérification…"; found = null; aScope.launch { val (i, m) = withContext(Dispatchers.IO) { AppUpdate.check(ctx, true) }; appUpdMsg = m; found = i } }) { Text("Vérifier les mises à jour de l'application") }
                    found?.let { f -> TextButton(onClick = { AppUpdate.request.value = f; found = null }) { Text("Télécharger la version ${f.versionName}") } }
                    if (appUpdMsg.isNotEmpty()) Text(appUpdMsg, fontSize = 13.sp)
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(value = !appOff, role = androidx.compose.ui.semantics.Role.Switch, onValueChange = { appOff = !it; AppUpdate.disable(ctx, appOff) }), verticalAlignment = Alignment.CenterVertically) {
                        Switch(checked = !appOff, onCheckedChange = null)
                        Text("  Vérifier au lancement", fontSize = 13.sp)
                    }
                }
                var flOn by remember { mutableStateOf(Flanders.isOn(ctx)) }
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(value = flOn, role = androidx.compose.ui.semantics.Role.Switch, onValueChange = { flOn = it; Flanders.setOn(ctx, it) }), verticalAlignment = Alignment.CenterVertically) {
                    Switch(checked = flOn, onCheckedChange = null)
                    Text("  Afficher aussi les bornes du registre flamand (envoie une zone d'environ 4 km à un serveur de la Région flamande)", fontSize = 13.sp)
                }
                androidx.compose.material3.HorizontalDivider(Modifier.padding(vertical = 4.dp))
                SectionHead("Avant d'utiliser", top = 8)
                Text("Cette application rassemble des relevés d'utilisateurs. Elle ne donne aucune garantie : une borne qui a chargé une fois peut refuser ensuite, et inversement. Elle ne remplace pas l'avis d'un électricien ni celui du constructeur. Ne modifiez jamais votre installation électrique sans un professionnel qualifié.", fontSize = 13.sp)
                SectionHead("Vos données", top = 8)
                Text("Vos relevés (borne, résultat, date, modèle de voiture) sont partagés sans nom ni plaque, identifiant aléatoire (pseudonyme), sans trajet. Voir la FAQ « Que deviennent mes relevés ? ».", fontSize = 13.sp)
                Text("Sauvegarde : « Exporter » crée un fichier avec vos relevés et les bornes que vous avez ajoutées (ni nom, ni plaque, ni trajet). « Importer » le relit sur ce téléphone ou un autre, sans doublon. Utile avant de désinstaller l'application ou de changer de téléphone.", fontSize = 13.sp)
                Row {
                    TextButton(onClick = { exportLauncher.launch("releves-bornes-smart-zoe-" + java.time.LocalDate.now() + ".json") }) { Text("Exporter mes relevés") }
                    TextButton(onClick = { importLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }) { Text("Importer") }
                }
                if (dataMsg.isNotEmpty()) Text(dataMsg, fontSize = 13.sp)
                Text("Mode démo (pour captures d'écran) : remplace votre position par un point fictif au centre de Bruxelles, masque vos bornes privées, n'enregistre et n'envoie rien. Remis à zéro quand l'application est fermée complètement. Le choix de voiture et les filtres restent enregistrés : vérifiez votre voiture après la démo.", fontSize = 13.sp)
                TextButton(onClick = { onDemo(!demo) }) { Text(if (demo) "Quitter le mode démo" else "Activer le mode démo") }
                SectionHead("Sources et licences", top = 8)
                Text("Projet indépendant, non affilié à Renault ni à Mercedes-Benz / smart. Cartes © contributeurs OpenStreetMap, fond OpenFreeMap. Anneaux violets : Bruxelles Mobilité (CC BY). Anneaux gris : liste « 230 V » de ${Te230.SOURCE}.", fontSize = 13.sp)
                Text("Liste de bornes embarquée : © contributeurs OpenStreetMap (licence ODbL), extraite le ${DataUpdate.currentDate(ctx)}${DataUpdate.ageLabel(ctx)}. Bornes de Flandre : données ouvertes du Departement Mobiliteit en Openbare Werken (source Eco-Movement), licence non précisée par la fiche (question posée au Département). Bornes de Bruxelles : données ouvertes de Bruxelles Mobilité (source Paradigm / Eco-Movement), licence CC BY. Bornes de Wallonie : ${Wallonie.SOURCE}, licence CC BY 4.0. Les relevés et signalements de la communauté sont des données propres à l'application.", fontSize = 13.sp)
                SectionHead("Agir", top = 8)
                TextButton(onClick = { showRaccordA = true }) { Text("Préparer ma demande au gestionnaire de réseau") }
                SectionHead("Liens et diagnostic", top = 8)
                TextButton(onClick = { ctx.safeStart(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/stabilo3k/bornes-smart-zoe/blob/main/DATA-LICENCE.md"))) }) { Text("Licences des données") }
                TextButton(onClick = { ctx.safeStart(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/stabilo3k/bornes-smart-zoe"))) }) { Text("Code source et signalement d'un problème") }
                TextButton(onClick = { showLog = true }) { Text("Journal de diagnostic") }
                androidx.compose.material3.HorizontalDivider(Modifier.padding(top = 8.dp))
                Text("Mode essai, réservé aux bêta-testeurs : pour tester l'application sans rien envoyer. Vos relevés, états et stickers saisis dans ce mode restent sur ce téléphone, ne sont JAMAIS envoyés (même après avoir quitté le mode) et peuvent fausser vos propres classements. À n'utiliser que si on vous l'a demandé ; il reste actif tant que vous ne le désactivez pas.", fontSize = 12.sp, fontStyle = androidx.compose.ui.text.font.FontStyle.Italic, color = Color(0xFF6B7280))
                TextButton(onClick = { onEssai(!essai) }) { Text(if (essai) "Quitter le mode essai" else "Activer le mode essai", fontStyle = androidx.compose.ui.text.font.FontStyle.Italic) }
                if (essaiCount > 0) {
                    var confirmEssai by remember { mutableStateOf(false) }
                    TextButton(onClick = { if (confirmEssai) { onClearEssai(); confirmEssai = false } else confirmEssai = true }, colors = ButtonDefaults.textButtonColors(contentColor = Color(0xFFB42318))) {
                        Text(if (confirmEssai) "Toucher encore : effacer ($essaiCount saisies d'essai)" else "Effacer mes saisies d'essai ($essaiCount)", fontStyle = androidx.compose.ui.text.font.FontStyle.Italic) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Fermer") } }
    )
}

@Composable
fun CarDialog(current: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by remember { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Ma voiture") },
        text = {
            Column {
                Text("L'app ne s'adresse qu'aux voitures signalées pour ce problème de recharge.", fontSize = 12.sp)
                CARS.forEach { c -> ChoiceRow(text == c, c) { text = c } }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(text) }) { Text("Enregistrer") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } }
    )
}

@Composable
fun FaqDialog(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val items = remember { runCatching { Faq.load(ctx) }.getOrDefault(emptyList()) }
    var open by remember { mutableStateOf<String?>(null) }
    var showRaccord by remember { mutableStateOf(false) }
    if (showRaccord) RaccordDialog { showRaccord = false }
    val faqScroll = rememberScrollState()
    val faqScope = rememberCoroutineScope()
    val secY = remember { mutableStateMapOf<String, Int>() }
    var zoom by remember { mutableStateOf<Pair<androidx.compose.ui.graphics.ImageBitmap, String>?>(null) }
    zoom?.let { z -> ImageZoomDialog(z.first, z.second) { zoom = null } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Column {
            Text("FAQ : bornes, réseau et recharge", style = MaterialTheme.typography.titleMedium)
            OutlinedButton(onClick = { showRaccord = true }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) { Text("Agir : préparer ma demande au gestionnaire de réseau", fontSize = 13.sp) }
        } },
        text = {
            Column(Modifier.verticalScroll(faqScroll), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (items.isEmpty()) Text("FAQ indisponible.")
                Text("Bornes Smart et Zoé · version ${BuildConfig.VERSION_NAME}", fontSize = 12.sp, color = Color(0xFF4B5563))
                val secs = items.map { it.sec }.filter { it.isNotBlank() }.distinct()
                if (secs.size > 1) Column(Modifier.padding(vertical = 2.dp)) {
                    Text("Sommaire (toucher pour aller à la section)", fontSize = 12.sp, color = Color(0xFF4B5563))
                    secs.forEach { sec ->
                        Text("› " + sec, fontSize = 14.sp, color = Color(0xFF1B4DB3), modifier = Modifier.fillMaxWidth().clickable(onClickLabel = "Aller à la section", role = androidx.compose.ui.semantics.Role.Button) { secY[sec]?.let { y -> faqScope.launch { faqScroll.animateScrollTo(y) } } }.padding(vertical = 8.dp))
                    }
                }
                var lastSec = ""
                items.forEach { it ->
                    if (it.sec.isNotBlank() && it.sec != lastSec) { lastSec = it.sec; Text(it.sec, style = MaterialTheme.typography.titleMedium, color = Color(0xFF1F2937), modifier = Modifier.padding(top = 10.dp).onGloballyPositioned { c -> secY[it.sec] = c.positionInParent().y.toInt() }) }
                    val isOpen = open == it.id
                    Card(Modifier.fillMaxWidth().clickable { open = if (isOpen) null else it.id }) {
                        Column(Modifier.padding(10.dp)) {
                            Text((if (isOpen) "▾ " else "▸ ") + it.q, style = MaterialTheme.typography.titleSmall)
                            if (isOpen) {
                                Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    faqBlocks(it.a).forEach { b ->
                                        when (b) {
                                            is FaqBlock.Para -> Text(faqStyled(b.text, Color(0xFF1B4DB3)), fontSize = if (b.lead) 14.sp else 13.sp, fontWeight = if (b.lead) FontWeight.Medium else FontWeight.Normal, lineHeight = if (b.lead) 20.sp else 18.sp)
                                            is FaqBlock.Item -> Row {
                                                Text(b.mark, fontSize = 13.sp, modifier = Modifier.width(if (b.mark == "•") 16.dp else 22.dp))
                                                Text(faqStyled(b.text, Color(0xFF1B4DB3)), fontSize = 13.sp, lineHeight = 18.sp)
                                            }
                                        }
                                    }
                                }
                                if (it.img.isNotBlank()) {
                                    val bmp = remember(it.img) { runCatching { android.graphics.BitmapFactory.decodeStream(ctx.assets.open(it.img))?.asImageBitmap() }.getOrNull() }
                                    if (bmp != null) {
                                        androidx.compose.foundation.Image(bmp, contentDescription = it.q, modifier = Modifier.fillMaxWidth().padding(top = 6.dp).clickable { zoom = bmp to it.q })
                                        Text("Toucher l'image pour l'agrandir", fontSize = 12.sp, color = Color(0xFF4B5563))
                                    }
                                }
                                if (it.id == "demander-changement") TextButton(onClick = { showRaccord = true }) { Text("Préparer ma demande…") }
                                if (it.src.isNotBlank()) Text("Sources : " + it.src, fontSize = 12.sp, color = Color(0xFF4B5563), modifier = Modifier.padding(top = 6.dp))
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Fermer") } }
    )
}


@Composable
fun MapContainer(
    modifier: Modifier,
    onReady: (MapLibreMap, Style) -> Unit,
    onStationTap: (String) -> Unit,
    onMapTap: (LatLng) -> Unit
) {
    val ctx = LocalContext.current
    val mapView = remember { MapView(ctx) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, mapView) {
        val obs = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_CREATE -> mapView.onCreate(null)
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                Lifecycle.Event.ON_DESTROY -> mapView.onDestroy()
                else -> {}
            }
        }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs) }
    }
    AndroidView(modifier = modifier, factory = {
        mapView.also { mv ->
            mv.getMapAsync { map ->
                map.uiSettings.isCompassEnabled = false
                val dens = ctx.resources.displayMetrics.density
                map.uiSettings.setAttributionMargins((8 * dens).toInt(), 0, 0, (124 * dens).toInt())
                map.uiSettings.setLogoMargins((8 * dens).toInt(), 0, 0, (124 * dens).toInt())
                map.cameraPosition = CameraPosition.Builder().target(LatLng(50.895, 4.32)).zoom(12.5).build()
                var usedFallback = false
                fun installLayers(st: Style) {
                    st.addSource(GeoJsonSource("grid"))
                    st.addLayer(
                        FillLayer("grid-fill", "grid").withProperties(
                            PropertyFactory.fillColor(Expression.toColor(Expression.get("color"))),
                            PropertyFactory.fillOpacity(Expression.get("op"))
                        )
                    )
                    st.addSource(GeoJsonSource("stations"))
                    // Points « pas essayés » (≈ 6 000) : visibles seulement à partir du zoom 11 pour ne pas noyer la carte à l'échelle du pays.
                    st.addLayer(
                        CircleLayer("st-un", "stations").withFilter(Expression.eq(Expression.get("tried"), false)).withProperties(
                            PropertyFactory.circleRadius(Expression.get("r")),
                            PropertyFactory.circleColor(Expression.toColor(Expression.get("color"))),
                            PropertyFactory.circleOpacity(Expression.switchCase(Expression.eq(Expression.get("busy"), Expression.literal(true)), Expression.literal(0.3f), Expression.literal(1f))),
                            PropertyFactory.circleStrokeOpacity(Expression.switchCase(Expression.eq(Expression.get("busy"), Expression.literal(true)), Expression.literal(0.3f), Expression.literal(1f))),
                            PropertyFactory.circleStrokeColor("#ffffff"),
                            PropertyFactory.circleStrokeWidth(2f)
                        ).also { it.minZoom = 11f }
                    )
                    st.addLayer(
                        CircleLayer("st", "stations").withFilter(Expression.eq(Expression.get("tried"), true)).withProperties(
                            PropertyFactory.circleRadius(Expression.get("r")),
                            PropertyFactory.circleColor(Expression.toColor(Expression.get("color"))),
                            PropertyFactory.circleOpacity(Expression.switchCase(Expression.eq(Expression.get("busy"), Expression.literal(true)), Expression.literal(0.3f), Expression.eq(Expression.get("other"), Expression.literal(true)), Expression.literal(0.7f), Expression.literal(1f))),
                            PropertyFactory.circleStrokeOpacity(Expression.switchCase(Expression.eq(Expression.get("busy"), Expression.literal(true)), Expression.literal(0.3f), Expression.literal(1f))),
                            // Essayée seulement avec un autre modèle que le mien : contour gris foncé épais, couleur un peu atténuée.
                            PropertyFactory.circleStrokeColor(Expression.switchCase(Expression.eq(Expression.get("other"), Expression.literal(true)), Expression.color(android.graphics.Color.parseColor("#374151")), Expression.color(android.graphics.Color.WHITE))),
                            PropertyFactory.circleStrokeWidth(Expression.switchCase(Expression.eq(Expression.get("other"), Expression.literal(true)), Expression.literal(4f), Expression.literal(2f)))
                        )
                    )
                    for (k in listOf("ok", "no", "mix")) st.addImage("sym-$k", symbolBitmap(k))
                    st.addLayer(
                        org.maplibre.android.style.layers.SymbolLayer("st-sym", "stations").withFilter(Expression.neq(Expression.get("sym"), "")).withProperties(
                            PropertyFactory.iconImage(Expression.concat(Expression.literal("sym-"), Expression.get("sym"))),
                            PropertyFactory.iconOpacity(Expression.switchCase(Expression.eq(Expression.get("busy"), Expression.literal(true)), Expression.literal(0.3f), Expression.literal(1f))),
                            PropertyFactory.iconAllowOverlap(true), PropertyFactory.iconIgnorePlacement(true)
                        )
                    )
                    for (k in listOf(1, 2, 3)) st.addImage("pw-$k", powerBitmap(k))
                    st.addLayer(
                        org.maplibre.android.style.layers.SymbolLayer("st-pw", "stations").withFilter(Expression.gt(Expression.get("pw"), 0)).withProperties(
                            PropertyFactory.iconImage(Expression.concat(Expression.literal("pw-"), Expression.toString(Expression.get("pw")))),
                            PropertyFactory.iconOffset(arrayOf(24f, -22f)),
                            PropertyFactory.iconAllowOverlap(true), PropertyFactory.iconIgnorePlacement(true)
                        ).also { it.minZoom = 13f }
                    )
                    st.addImage("ring-d", ringBitmap(dashed = true, color = android.graphics.Color.parseColor("#1a56c4")))
                    st.addImage("ring-p", ringBitmap(dashed = false, color = android.graphics.Color.parseColor("#b42318")))
                    st.addImage("ring-e", ringBitmap(dashed = false, color = android.graphics.Color.parseColor("#7e22ce"), double = true))
                    st.addImage("ring-t", ringBitmap(dashed = true, color = android.graphics.Color.parseColor("#4b5563")))
                    st.addImage("ring-v", hatchedDiscBitmap(android.graphics.Color.parseColor("#7e22ce")))
                    st.addImage("plus-new", plusBitmap())
                    st.addImage("pv-1", pastilleDotBitmap(false)); st.addImage("pv-2", pastilleDotBitmap(true))
                    // Autocollant vert/bleu vu : petite pastille pleine en bas à gauche du point (1 = vue 1 fois ; 2 = confirmée par 2 téléphones, avec un centre clair). Pas de 6e anneau.
                    st.addLayer(
                        org.maplibre.android.style.layers.SymbolLayer("st-pv", "stations").withFilter(Expression.gt(Expression.get("pv"), 0)).withProperties(
                            PropertyFactory.iconImage(Expression.concat(Expression.literal("pv-"), Expression.toString(Expression.get("pv")))), PropertyFactory.iconOffset(arrayOf(-11f, 11f)),
                            PropertyFactory.iconAllowOverlap(true), PropertyFactory.iconIgnorePlacement(true)
                        ).also { it.minZoom = 11f }
                    )
                    // Repère « Ajoutée » (45 jours) : petit « + » en forme, pas seulement en couleur ; visible à partir du zoom 11.
                    st.addLayer(
                        org.maplibre.android.style.layers.SymbolLayer("st-new", "stations").withFilter(Expression.eq(Expression.get("new"), true)).withProperties(
                            PropertyFactory.iconImage("plus-new"), PropertyFactory.iconOffset(arrayOf(11f, -11f)),
                            PropertyFactory.iconAllowOverlap(true), PropertyFactory.iconIgnorePlacement(true)
                        ).also { it.minZoom = 11f }
                    )
                    st.addLayer(
                        org.maplibre.android.style.layers.SymbolLayer("st-ring", "stations").withFilter(Expression.all(Expression.neq(Expression.get("ring"), ""), Expression.neq(Expression.get("ring"), "e"), Expression.neq(Expression.get("ring"), "t"), Expression.neq(Expression.get("ring"), "v"))).withProperties(
                            PropertyFactory.iconImage(Expression.concat(Expression.literal("ring-"), Expression.get("ring"))),
                            PropertyFactory.iconAllowOverlap(true), PropertyFactory.iconIgnorePlacement(true)
                        )
                    )
                    // Anneaux violets (bornes classées 400 V) : cachés en dessous du zoom 10 (ils fusionnaient en une tache pleine), réduits entre 10 et 13.
                    st.addLayer(
                        org.maplibre.android.style.layers.SymbolLayer("st-ring-e", "stations").withFilter(Expression.any(Expression.eq(Expression.get("ring"), "e"), Expression.eq(Expression.get("ring"), "t"), Expression.eq(Expression.get("ring"), "v"))).withProperties(
                            PropertyFactory.iconImage(Expression.concat(Expression.literal("ring-"), Expression.get("ring"))),
                            PropertyFactory.iconSize(Expression.interpolate(Expression.linear(), Expression.zoom(), Expression.stop(10f, 0.55f), Expression.stop(13f, 1f))),
                            PropertyFactory.iconAllowOverlap(true), PropertyFactory.iconIgnorePlacement(true)
                        ).also { it.minZoom = 10f }
                    )
                    st.addSource(GeoJsonSource("me"))
                    st.addLayer(
                        CircleLayer("me-dot", "me").withProperties(
                            PropertyFactory.circleRadius(7f),
                            PropertyFactory.circleColor("#1a73e8"),
                            PropertyFactory.circleStrokeColor("#ffffff"),
                            PropertyFactory.circleStrokeWidth(3f)
                        )
                    )
                    onReady(map, st)
                }
                mapView.addOnDidFailLoadingMapListener {
                    if (!usedFallback) {
                        usedFallback = true
                        map.setStyle(Style.Builder().fromJson(OSM_STYLE)) { st -> installLayers(st) }
                    }
                }
                map.setStyle(Style.Builder().fromUri(OFM_STYLE_URL)) { st -> installLayers(st) }
                map.addOnMapClickListener { ll ->
                    val pt = map.projection.toScreenLocation(ll)
                    // Cible tactile élargie (≈ 24 dp autour du doigt) ; on prend la borne la plus proche du toucher.
                    val rad = 24f * android.content.res.Resources.getSystem().displayMetrics.density
                    val feats = map.queryRenderedFeatures(android.graphics.RectF(pt.x - rad, pt.y - rad, pt.x + rad, pt.y + rad), "st", "st-un")
                    val id = feats.minByOrNull { f ->
                        val g = f.geometry() as? org.maplibre.geojson.Point
                        if (g == null) Float.MAX_VALUE else { val sp = map.projection.toScreenLocation(LatLng(g.latitude(), g.longitude())); Math.hypot((sp.x - pt.x).toDouble(), (sp.y - pt.y).toDouble()).toFloat() }
                    }?.getStringProperty("id")
                    if (id != null) onStationTap(id) else onMapTap(ll)
                    true
                }
            }
        }
    })
}

/** Anneau autour d'un marqueur : pointillés (déclaré, non testé) ou trait plein (panne signalée). */
/** Symbole blanc dessiné au tracé (sans police) : ✓ ça charge, ✕ ne charge pas, ± essais opposés. Doublonne la couleur pour le daltonisme. */
fun symbolBitmap(kind: String): android.graphics.Bitmap {
    val k = 1.5f // symboles plus grands (audit 19/11 : coche illisible sur écran dense) ; ajuster ici si besoin
    val size = (24 * k).toInt()
    val bmp = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
    val c = android.graphics.Canvas(bmp)
    c.scale(k, k)
    val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        style = android.graphics.Paint.Style.STROKE; strokeWidth = 3.2f; color = android.graphics.Color.WHITE
        strokeCap = android.graphics.Paint.Cap.ROUND; strokeJoin = android.graphics.Paint.Join.ROUND
    }
    when (kind) {
        "ok" -> { val path = android.graphics.Path(); path.moveTo(6.5f, 12.5f); path.lineTo(10.5f, 16.5f); path.lineTo(17.5f, 8f); c.drawPath(path, p) }
        "no" -> { c.drawLine(7.5f, 7.5f, 16.5f, 16.5f, p); c.drawLine(16.5f, 7.5f, 7.5f, 16.5f, p) }
        else -> { c.drawLine(12f, 6.5f, 12f, 13f, p); c.drawLine(8.5f, 9.75f, 15.5f, 9.75f, p); c.drawLine(8.5f, 17f, 15.5f, 17f, p) }
    }
    return bmp
}

/** Palier de puissance : 1 = au moins 11 kW, 2 = au moins 20 kW, 3 = au moins 43 kW ; 0 = inconnue ou moins de 11 kW (pas d'icône). */
fun powerTier(kw: Double?, high: Boolean = true): Int = when { kw == null -> 0; kw >= 43 && high -> 3; kw >= 20 -> 2; kw >= 11 -> 1; else -> 0 }

fun powerBitmap(tier: Int): android.graphics.Bitmap {
    val label = when (tier) { 3 -> "43+"; 2 -> "20+"; else -> "11+" }
    val w = 78; val h = 40
    val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
    val c = android.graphics.Canvas(bmp)
    val bg = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.parseColor("#1f2937") }
    c.drawRoundRect(android.graphics.RectF(1f, 1f, w - 1f, h - 1f), 14f, 14f, bg)
    val tp = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE; textSize = 26f; isFakeBoldText = true; textAlign = android.graphics.Paint.Align.CENTER }
    c.drawText("⚡$label", w / 2f, h / 2f + 9f, tp)
    return bmp
}

fun pastilleDotBitmap(confirmed: Boolean): android.graphics.Bitmap {
    val size = 32
    val bmp = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
    val c = android.graphics.Canvas(bmp)
    val f = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    f.color = android.graphics.Color.WHITE; c.drawCircle(size / 2f, size / 2f, 13f, f)
    f.color = android.graphics.Color.parseColor("#0f5132"); c.drawCircle(size / 2f, size / 2f, 10f, f)
    if (confirmed) { f.color = android.graphics.Color.WHITE; c.drawCircle(size / 2f, size / 2f, 4.5f, f) }
    return bmp
}

fun plusBitmap(): android.graphics.Bitmap {
    val size = 36
    val bmp = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
    val c = android.graphics.Canvas(bmp)
    val halo = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { style = android.graphics.Paint.Style.STROKE; strokeWidth = 11f; color = android.graphics.Color.WHITE; strokeCap = android.graphics.Paint.Cap.ROUND }
    val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { style = android.graphics.Paint.Style.STROKE; strokeWidth = 6f; color = android.graphics.Color.parseColor("#0f5132"); strokeCap = android.graphics.Paint.Cap.ROUND }
    for (q in listOf(halo, p)) { c.drawLine(size / 2f, 8f, size / 2f, size - 8f, q); c.drawLine(8f, size / 2f, size - 8f, size / 2f, q) }
    return bmp
}

fun ringBitmap(dashed: Boolean, color: Int, double: Boolean = false): android.graphics.Bitmap {
    val size = 64
    val bmp = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
    val c = android.graphics.Canvas(bmp)
    val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        style = android.graphics.Paint.Style.STROKE; strokeWidth = 5f; this.color = color
        if (dashed) pathEffect = android.graphics.DashPathEffect(floatArrayOf(7f, 7f), 0f)
    }
    c.drawCircle(size / 2f, size / 2f, size / 2f - 4f, p)
    if (double) c.drawCircle(size / 2f, size / 2f, size / 2f - 14f, p)
    return bmp
}


/** Pastille pleine hachurée violette (bornes EnergyVision triphasées « à essayer ») : bandes obliques violettes sur fond clair translucide, contour plein ;
 *  la couleur du verdict de la borne reste visible entre les bandes. Distincte du double anneau violet de la concession. */
fun hatchedDiscBitmap(color: Int): android.graphics.Bitmap {
    val size = 72
    val bmp = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
    val c = android.graphics.Canvas(bmp)
    val r = size / 2f - 3f
    val clip = android.graphics.Path().apply { addCircle(size / 2f, size / 2f, r, android.graphics.Path.Direction.CW) }
    c.save(); c.clipPath(clip)
    c.drawColor(android.graphics.Color.argb(70, 255, 255, 255))
    val stripe = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { this.color = color; strokeWidth = 7f; alpha = 215 }
    var x = -size.toFloat()
    while (x < size * 2f) { c.drawLine(x, size.toFloat(), x + size, 0f, stripe); x += 15f }
    c.restore()
    val edge = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { style = android.graphics.Paint.Style.STROKE; strokeWidth = 5f; this.color = color }
    c.drawCircle(size / 2f, size / 2f, r, edge)
    return bmp
}
