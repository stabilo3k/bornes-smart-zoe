#!/usr/bin/env python3
"""Archive cumulative (identifiants de ligne aléatoires, sans nom ni identifiant de téléphone) des données communautaires du serveur Supabase (releves, pastilles, fiches).

SUSPENDU le 02/12/2026 : la publication planifiée est désactivée (voir archive-communaute.yml) tant que moins de 5 personnes ont contribué.

Pourquoi : le serveur supprime les relevés, fiches et pastilles après 3 ans (tâche pg_cron `purge-donnees`). Ce script copie les
colonnes publiques (jamais la colonne `device`) dans data/archive-communaute/*.json, en AJOUT SEUL : une ligne déjà archivée n'est
jamais supprimée, même si elle disparaît du serveur. Licence des données : ODbL 1.0 (voir DATA-LICENCE.md).
Effacement sur demande : les identifiants de ligne (client_id) listés dans data/archive-communaute/exclusions.json sont retirés de
l'archive et jamais réarchivés (voir PRIVACY.md). Le fichier ne contient que des identifiants de ligne, aucune autre donnée.
Depuis le 02/12/2026 la lecture anonyme de la table des relevés et de releves_saines est FERMÉE : les relevés sont lus par la fonction serveur
export_sauvegarde(p_jeton), avec le jeton du secret de dépôt EXPORT_JETON (variable d'environnement du même nom ; jamais écrit dans un fichier ni affiché).
Sans ce secret, l'archivage des relevés s'arrête avec un message clair (pastilles et fiches restent lues par l'API publique).
Corrigé le 02/12/2026 (SQL avec go de P.F.) : la fonction renvoie maintenant kw, motif et remote ; ce script ne garde que les colonnes publiques listées dans TABLES (jamais device).
La clé ci-dessous est la clé PUBLIABLE de l'application (publique par conception ; accès limité par les règles de la base).
"""
import datetime, json, os, re, sys, urllib.request

URL = "https://evvoufjrzejumdpjgoek.supabase.co"
KEY = "sb_publishable_phgSpnbZ0xQSz93hzalZ9A_mWcgPrmx"
DEST = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "data", "archive-communaute")
TABLES = {
    "releves": ("client_id,station_id,station_name,lat,lon,current,result,car,ts,kw,motif", "ts"),  # kw et motif ajoutés le 26/11/2026 (essai58) : les lignes déjà archivées ne les portent pas (ajout seul)
    "pastilles": ("client_id,station_id,code,tested,created_at", "created_at"),
    "fiches": ("client_id,station_id,station_name,lat,lon,points,plugs,kw,pastille,created_at", "created_at"),
}
PAGE = 1000
SOURCES = {"releves": "releves_saines"}  # vue serveur sans les relevés marqués suspects (27/11/2026)
CARS = {"Smart EQ fortwo", "Smart EQ forfour", "Renault Zoé", "Renault Twingo électrique", "Renault Kangoo E-Tech", "Nissan Townstar EV", "Mercedes eCitan"}
CODES = {"verte", "bleue", "blanche", "aucune", "autre", "bleue_22_400", "bleue_74_230", "bleue_autre", "bleue_11_400"}  # = contraintes du serveur (pastilles.code, fiches.pastille) ; à tenir alignées
CTRL = re.compile(r"[\x00-\x1f\x7f<>]")
DATE = re.compile(r"^\d{4}-\d{2}-\d{2}")

def _txt(v, n=200):
    return v is None or (isinstance(v, str) and len(v) <= n and not CTRL.search(v))

def _geo(r):
    return isinstance(r.get("lat"), (int, float)) and isinstance(r.get("lon"), (int, float)) and 35 <= r["lat"] <= 72 and -12 <= r["lon"] <= 45

def valide(table, r):
    """Contrôle de forme avant archivage (jamais de correction : une ligne douteuse est écartée et comptée, pas recopiée).
    Les lignes valides par la base ont déjà passé ses contraintes ; ceci protège l'archive PUBLIQUE contre des valeurs hors liste, des textes
    de plus de 200 caractères ou contenant des caractères de contrôle, des coordonnées hors d'Europe et des dates dans le futur."""
    demain = (datetime.date.today() + datetime.timedelta(days=1)).isoformat()
    if not (isinstance(r.get("client_id"), str) and 0 < len(r["client_id"]) <= 80 and not CTRL.search(r["client_id"])):
        return False
    if not (_txt(r.get("station_id")) and _txt(r.get("station_name"))):
        return False
    d = str(r.get("ts") if table == "releves" else r.get("created_at") or "")
    if not DATE.match(d) or d[:10] > demain:
        return False
    if table == "releves":
        return _geo(r) and r.get("result") in ("OK", "REFUS", "LIMITE") and r.get("current") in (None, "", "AC", "DC", "?") and r.get("car") in CARS | {None, ""} \
            and (r.get("kw") is None or (isinstance(r["kw"], (int, float)) and not isinstance(r["kw"], bool) and 0 < r["kw"] <= 400)) and r.get("motif") in (None, "", "voyant", "voyant_rouge", "eteinte", "badge", "carte", "erreur")
    if table == "pastilles":
        return r.get("code") in CODES and isinstance(r.get("tested"), bool)
    return _geo(r) and (r.get("points") is None or isinstance(r["points"], int)) and (r.get("plugs") is None or isinstance(r["plugs"], int)) and (r.get("kw") is None or isinstance(r["kw"], (int, float))) \
        and (r.get("pastille") is None or r["pastille"] in CODES)

def minimiser(table, r):
    """Minimisation avant publication (25/11/2026) : la date est tronquée au jour (jamais l'heure : avec peu de contributeurs, des horaires et des
    lieux publics décrivent les déplacements d'une personne) et la position de la borne est arrondie à 5 décimales (environ 1 m)."""
    r = dict(r)
    if str(r.get("station_id", "")).startswith("user-") and "station_name" in r:
        r["station_name"] = "Borne ajoutée par un utilisateur"  # le nom saisi librement n'est pas publié
    if table != "releves" and isinstance(r.get("created_at"), str):
        r["created_at"] = r["created_at"][:10]
    if isinstance(r.get("ts"), str):
        r["ts"] = r["ts"][:10]
    if isinstance(r.get("kw"), (int, float)):
        r["kw"] = round(r["kw"], 1)
    for k in ("lat", "lon"):
        if isinstance(r.get(k), (int, float)):
            r[k] = round(r[k], 5)
    return r

def fetch_export(table):
    """Relevés via la fonction serveur export_sauvegarde (jeton en variable d'environnement, jamais affiché)."""
    jeton = os.environ.get("EXPORT_JETON", "")
    if not jeton:
        sys.exit("EXPORT_JETON absent : les relevés ne se lisent plus par l'API publique (fermée le 02/12/2026) ; ajouter le secret EXPORT_JETON au dépôt")
    req = urllib.request.Request(f"{URL}/rest/v1/rpc/export_sauvegarde", data=json.dumps({"p_jeton": jeton}).encode("utf-8"), method="POST",
        headers={"apikey": KEY, "Authorization": f"Bearer {KEY}", "Content-Type": "application/json"})
    with urllib.request.urlopen(req, timeout=120) as r:
        d = json.load(r)
    if not isinstance(d, dict) or not isinstance(d.get(table), list):
        sys.exit(f"réponse inattendue de export_sauvegarde pour {table}")
    cols = TABLES[table][0].split(",")
    return sorted(({c: r.get(c) for c in cols if c in r} for r in d[table]), key=lambda r: str(r.get("client_id")))

def fetch(table, cols):
    if table == "releves":
        return fetch_export(table)
    rows, start = [], 0
    while True:
        req = urllib.request.Request(
            f"{URL}/rest/v1/{SOURCES.get(table, table)}?select={cols}&order=client_id.asc",
            headers={"apikey": KEY, "Authorization": f"Bearer {KEY}", "Range-Unit": "items", "Range": f"{start}-{start + PAGE - 1}"})
        with urllib.request.urlopen(req, timeout=60) as r:
            part = json.load(r)
        if not isinstance(part, list):
            sys.exit(f"réponse inattendue pour {table}")
        rows += part
        if len(part) < PAGE:
            return rows
        start += PAGE

def exclusions():
    path = os.path.join(DEST, "exclusions.json")
    if not os.path.exists(path):
        return set()
    # liste de chaînes (client_id) ou d'objets {"client_id": ...} : les deux formes sont acceptées
    return {e["client_id"] if isinstance(e, dict) else e for e in json.load(open(path, encoding="utf-8"))}

def main():
    os.makedirs(DEST, exist_ok=True)
    excl = exclusions()
    total_ecartees = 0
    for table, (cols, sortkey) in TABLES.items():
        path = os.path.join(DEST, f"{table}.json")
        old = json.load(open(path, encoding="utf-8")) if os.path.exists(path) else []
        merged = {r["client_id"]: minimiser(table, r) for r in old if r["client_id"] not in excl}
        new = fetch(table, cols)
        ecartees = 0
        for r in new:
            if "device" in r:
                sys.exit("colonne device présente : arrêt")
            if r["client_id"] in excl:
                continue
            if not valide(table, r):
                ecartees += 1
                total_ecartees += 1
                print(f"::warning::{table} : ligne écartée (forme invalide), client_id={str(r.get('client_id'))[:40]!r}")
                continue
            merged.setdefault(r["client_id"], minimiser(table, r))
        out = sorted(merged.values(), key=lambda r: (str(r.get(sortkey, "")), r["client_id"]))
        with open(path, "w", encoding="utf-8") as f:
            json.dump(out, f, ensure_ascii=False, indent=1)
            f.write("\n")
        print(f"{table} : {len(new)} sur le serveur, {len(out)} archivés, {ecartees} écartés (forme invalide)")
    if total_ecartees:
        # code 3 : l'archive est écrite et publiée par le workflow, puis le workflow échoue pour alerter (une ligne légitime a pu être écartée)
        sys.exit(3)

if __name__ == "__main__":
    main()
