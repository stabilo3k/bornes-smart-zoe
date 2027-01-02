#!/usr/bin/env python3
"""Réduit la couche WFS flamande (beleid:laadpunten_public) : AC seulement, un enregistrement par position.
Usage : python3 maj/flandre_reduire.py <dossier de pages p*.json | fichier compact> <sortie.json.gz> <qualite.json> [numberMatched]
numberMatched = total annoncé par le serveur (facultatif mais recommandé : détecte une page perdue).
Sortie : une entrée par POSITION AC (5 décimales) : n = nombre de lignes AC (EVSE AC) ; kw = puissance MAXIMALE de la position
(pas la somme ; pour une position mono+tri elle vient du triphasé) ; op = exploitant, « A; B » si plusieurs, vide si inconnu.
Source : Departement Mobiliteit en Openbare Werken (Modellicentie voor gratis hergebruik)."""
import json, sys, os, glob, gzip, collections, datetime
sys.path.insert(0, os.path.dirname(__file__))
import qualite_listes as Q
BASE = "1970-01-01"
JOURS = 105   # comme publier.py : l'application affiche 90 jours, marge de 15 jours

def dater(sites, out, aujourdhui=None):
    """Essai186 : la couche flamande n'a AUCUNE date de mise en service (vérifié le 06/12/2026 : pas de champ date).
    Registre de première vue par position (data/vues-flandre.json, clé « lat,lon » à 5 décimales) ; une position neuve à moins de 25 m d'une
    position déjà vue hérite de sa date (pas de fausse nouveauté par décalage de coordonnées). Date = jour de la copie (précision : un mois).
    Première exécution sans registre : on part de l'ancienne copie si elle existe (ses positions = BASE), sinon tout est BASE.
    Le champ « d » n'est écrit que pour les entrées de moins de 105 jours."""
    import math
    aujourdhui = aujourdhui or datetime.date.today()
    reg_p = os.path.join(os.path.dirname(out) or ".", "vues-flandre.json")
    reg = {}
    try: reg = json.load(open(reg_p, encoding="utf-8")).get("v", {})
    except Exception: pass
    premiere = not reg
    if premiere:
        try:
            with gzip.open(out, "rt", encoding="utf-8") as f:
                for e in json.load(f)["sites"]: reg["%.5f,%.5f" % (e["lat"], e["lon"])] = BASE
            premiere = False   # ancienne copie lue : les positions neuves d'aujourd'hui sont de vraies nouveautés
        except Exception: pass
    def cell(la, lo): return (int(la / 0.0003), int(lo / 0.0003))
    grille = {}
    for k, dt in reg.items():
        la, lo = map(float, k.split(","))
        grille.setdefault(cell(la, lo), []).append((dt, la, lo))
    k0 = 111000.0
    nouveaux = 0
    limite = (aujourdhui - datetime.timedelta(days=JOURS)).isoformat()
    for e in sites:
        k = "%.5f,%.5f" % (e["lat"], e["lon"])
        if k not in reg:
            if premiere: reg[k] = BASE
            else:
                date = None
                cy, cx = cell(e["lat"], e["lon"])
                for dy in (-1, 0, 1):
                    for dx in (-1, 0, 1):
                        for dt, la2, lo2 in grille.get((cy + dy, cx + dx), ()):
                            if math.hypot((e["lat"] - la2) * k0, (e["lon"] - lo2) * k0 * math.cos(math.radians(e["lat"]))) <= 25.0 and (date is None or dt < date): date = dt
                reg[k] = date or aujourdhui.isoformat()
                if not date: nouveaux += 1
        if reg[k] >= limite: e["d"] = reg[k]
    json.dump({"version": 1, "note": "première vue par position (copie flamande) ; 1970-01-01 = déjà là au départ", "v": dict(sorted(reg.items()))},
              open(reg_p, "w", encoding="utf-8"), ensure_ascii=False, separators=(",", ":"))
    return nouveaux

def lire(p):
    if os.path.isdir(p):
        R = []; vues = set()   # le 02/01/2027 la couche répète des lignes à l'identique : une seule est gardée
        for f in sorted(glob.glob(os.path.join(p, "p*.json")), key=lambda x: int(''.join(c for c in os.path.basename(x) if c.isdigit()) or 0)):
            for ft in json.load(open(f))["features"]:
                q = ft["properties"]
                cle = json.dumps(q, sort_keys=True)
                if cle in vues: continue
                vues.add(cle)
                R.append({"id": q["uniek_identificatienummer"], "uitbater": q["uitbater"], "kw": q["maximaal_vermogen_kw"],
                          "stroom": q["stroomtype"], "lat": q["latitude"], "lon": q["longitude"], "gemeente": q["gemeente"],
                          "adres": q["adres"], "evse": q.get("evse"), "toegang": q["toegankelijkheid"]})
        return [r for r in R if not (round(r["lat"], 2) == r["lat"] and round(r["lon"], 2) == r["lon"])]  # positions « rondes » de remplissage (passe 5, B03)
    return Q.charge(p)
def main(src, out, qual, attendu=None):
    attendu = int(attendu) if attendu else None
    R = lire(src)
    m = Q.mesures(R)
    prev = None
    try: prev = json.load(open(qual))
    except Exception: pass
    m["alertes"] = Q.alertes(m, Q.reference_de(prev), attendu)
    if m["alertes"]:
        Q.ecrire(qual, m, prev)  # la référence n'avance pas
        print("ALERTE", m["alertes"]); sys.exit(1)
    inconnus = sorted({str(r["stroom"]) for r in R if r["stroom"] not in ("ac_1_phase", "ac_3_phase", "dc")})
    if inconnus:  # un nouveau type de courant ne doit pas passer en silence pour de l'AC
        m["alertes"] = ["stroomtype inconnu : " + ", ".join(inconnus)]
        Q.ecrire(qual, m, prev); print("ALERTE", m["alertes"]); sys.exit(1)
    P = collections.defaultdict(list)
    for r in R:
        if r["stroom"] != "dc": P[(Q.arr5(r["lat"]), Q.arr5(r["lon"]))].append(r)
    sites = []
    for (la, lo), v in sorted(P.items()):
        ops = sorted({x["uitbater"] or "" for x in v})
        sites.append({"lat": la, "lon": lo, "op": ops[0] if len(ops) == 1 else "; ".join(ops), "n": len(v),
                      "kw": max((x["kw"] or 0) for x in v),
                      "c": "".join(sorted({"1" if x["stroom"] == "ac_1_phase" else "3" for x in v})),
                      "adr": v[0]["adres"], "com": v[0]["gemeente"],
                      "s": 1 if any((x.get("toegang") or "publiek") != "publiek" for x in v) else 0})
    ref = Q.reference_de(prev)
    if ref and ref.get("positions_ac") and abs(len(sites) - ref["positions_ac"]) > 0.1 * ref["positions_ac"]:
        m["alertes"] = ["variation positions AC > 10 %"]
        Q.ecrire(qual, m, prev)  # même comportement que l'alerte « lignes » : rapport écrit, référence inchangée
        print("ALERTE variation > 10 %"); sys.exit(1)
    nouveaux = dater(sites, out)
    print(nouveaux, "position(s) neuve(s) datée(s) d'aujourd'hui")
    d = {"source": "Departement Mobiliteit en Openbare Werken, Vlaanderen — Modellicentie voor gratis hergebruik",
         "mention": "Bron: Departement Mobiliteit en Openbare Werken", "date": datetime.date.today().isoformat(),
         "note": "AC seulement ; c = courant déclaré par l'exploitant (1 = mono, 3 = tri, 13 = les deux), pas une mesure ; s = 1 si au moins un point semi-public ; une entrée = une position ; n = nombre de lignes AC (EVSE AC) ; kw = puissance MAXIMALE de la position (pas la somme) ; op = « A; B » si plusieurs exploitants",
         "sites": sites}
    # R35 : en-tête gzip SANS horodatage (mtime=0) : deux exécutions sur les mêmes données donnent le même fichier (empreinte stable)
    import io
    with open(out, "wb") as raw, gzip.GzipFile(filename="", mode="wb", fileobj=raw, mtime=0) as gz, io.TextIOWrapper(gz, encoding="utf-8") as f:
        json.dump(d, f, ensure_ascii=False, separators=(",", ":"))
    m["positions_ac"] = len(sites)
    Q.ecrire(qual, m, prev)
    print(len(sites), "sites ->", out)
if __name__ == "__main__": main(*sys.argv[1:5])
