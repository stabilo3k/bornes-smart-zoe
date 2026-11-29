#!/usr/bin/env python3
"""Rapport de qualité des listes (A) — lecture seule, sans réseau.
Usage : python3 -I qualite_listes.py <flandre-complete.json> [sortie.json] [numberMatched]
Écrit data/qualite-listes.json ; code de sortie 1 si un seuil d'alerte est dépassé.
numberMatched (facultatif) = total annoncé par le serveur WFS : s'il diffère du nombre de lignes reçues, alerte (page perdue).
La RÉFÉRENCE (clé « reference ») n'est mise à jour que par un passage SANS alerte : une alerte ne disparaît donc pas d'elle-même au passage suivant (contre-expertise Opus du 29/11, P2)."""
import json, sys, math, collections, datetime, decimal
# Seuils resserrés le 29/11 (valeurs du jour : id doubles 39, exploitants vides 10, DC <= 22 kW 44, AC mixtes 1,3 %)
SEUILS = {"communes_min": 280, "lignes_hausse_max_pct": 10, "lignes_baisse_max_pct": 3, "id_doubles_max": 80,
          "exploitants_vides_max": 25, "ac_mixtes_max_pct": 3.0, "dc_faible_kw_max": 100,
          "coord_entieres_max": 12, "communes_changees_max": 5}
def charge(p):
    d = json.load(open(p)); F = d["fields"]
    return [dict(zip(F, r)) for r in d["rows"]]
def arr5(x):
    """Arrondi à 5 décimales IDENTIQUE à String.format("%.5f") de l'app (Java : moitié vers le haut sur l'écriture décimale la plus courte ; round() de Python arrondit la valeur binaire exacte : 354 écarts sur 4 438 couples mesurés le 29/11, passe Fable n° 31 P1-1)."""
    return float(decimal.Decimal(repr(float(x))).quantize(decimal.Decimal("0.00001"), rounding=decimal.ROUND_HALF_UP))
def mesures(R):
    C = collections.Counter
    sans_coord = [r for r in R if r.get("lat") is None or r.get("lon") is None]
    R0 = R
    R = [r for r in R if r.get("lat") is not None and r.get("lon") is not None]
    pos = collections.defaultdict(list)
    for r in R: pos[(arr5(r["lat"]), arr5(r["lon"]))].append(r)
    ids = C(r["id"] for r in R0)
    mixtes = sum(1 for v in pos.values() if len({x["stroom"] for x in v if x["stroom"] != "dc"}) > 1)
    ac = [k for k, v in pos.items() if any(x["stroom"] != "dc" for x in v)]
    communes = sorted({(r["gemeente"] or "").strip() for r in R0 if (r.get("gemeente") or "").strip()})
    evse = C(r.get("evse") for r in R0 if r.get("evse") is not None)
    return {"date": datetime.date.today().isoformat(), "lignes": len(R0), "positions": len(pos),
            "positions_ac": len(ac), "communes": len(communes), "communes_liste": communes,
            "sans_coordonnees": len(sans_coord),
            "coord_entieres": sum(1 for r in R if float(r["lat"]).is_integer() or float(r["lon"]).is_integer()),
            "evse_doubles": sum(1 for v in evse.values() if v > 1),
            "stroom": dict(C(r["stroom"] for r in R0)),
            "id_doubles": sum(1 for v in ids.values() if v > 1),
            "exploitants_vides": sum(1 for r in R0 if not (r["uitbater"] or "").strip()),
            "positions_ac_mixtes": mixtes,
            "ac_mixtes_pct": round(100 * mixtes / max(1, len(ac)), 2),
            "dc_kw_faible": sum(1 for r in R0 if r["stroom"] == "dc" and (r["kw"] or 0) <= 22)}
def alertes(m, precedent=None, attendu=None):
    """precedent = RÉFÉRENCE (dernier passage sans alerte) ; attendu = numberMatched du serveur."""
    a = []
    if m["communes"] < SEUILS["communes_min"]: a.append("communes %d" % m["communes"])
    if m["id_doubles"] > SEUILS["id_doubles_max"]: a.append("id doubles %d" % m["id_doubles"])
    if m["exploitants_vides"] > SEUILS["exploitants_vides_max"]: a.append("exploitants vides")
    if m["ac_mixtes_pct"] > SEUILS["ac_mixtes_max_pct"]: a.append("positions AC mixtes %s %%" % m["ac_mixtes_pct"])
    if m["dc_kw_faible"] > SEUILS["dc_faible_kw_max"]: a.append("DC <= 22 kW")
    if m.get("sans_coordonnees"): a.append("lignes sans coordonnées %d" % m["sans_coordonnees"])
    if m.get("coord_entieres", 0) > SEUILS["coord_entieres_max"]: a.append("coordonnées entières %d" % m["coord_entieres"])
    if m.get("evse_doubles"): a.append("evse en double %d" % m["evse_doubles"])
    if attendu is not None and m["lignes"] != attendu:
        a.append("lignes reçues %d != numberMatched %d (page perdue ?)" % (m["lignes"], attendu))
    if precedent and precedent.get("lignes"):
        d = 100 * (m["lignes"] - precedent["lignes"]) / precedent["lignes"]
        if d > SEUILS["lignes_hausse_max_pct"] or -d > SEUILS["lignes_baisse_max_pct"]:
            a.append("variation lignes %.1f %%" % d)
    if precedent and precedent.get("communes_liste"):
        # alerte dans les DEUX sens : nom disparu ou nouveau nom (fusion, graphie parasite)
        diff = set(m["communes_liste"]) ^ set(precedent["communes_liste"])
        if len(diff) > SEUILS["communes_changees_max"]: a.append("communes changées %d" % len(diff))
    return a
def reference_de(prev):
    """Référence = dernier passage sans alerte ; à défaut, le dernier fichier lu (ancien format)."""
    if not prev: return None
    return prev.get("reference") or ({k: v for k, v in prev.items() if k != "alertes"} if not prev.get("alertes") else None)
def ecrire(out, m, prev):
    """Écrit le rapport. La référence n'avance que sans alerte."""
    ref = reference_de(prev)
    m["reference"] = None if m["alertes"] and ref is None else (ref if m["alertes"] else
        {k: m[k] for k in ("date", "lignes", "positions_ac", "communes_liste")})
    if out: json.dump(m, open(out, "w"), ensure_ascii=False, indent=1)
if __name__ == "__main__":
    m = mesures(charge(sys.argv[1]))
    out = sys.argv[2] if len(sys.argv) > 2 else None
    attendu = int(sys.argv[3]) if len(sys.argv) > 3 else None
    prev = None
    try: prev = json.load(open(out)) if out else None
    except Exception: pass
    m["alertes"] = alertes(m, reference_de(prev), attendu)
    ecrire(out, m, prev)
    print(json.dumps({k: v for k, v in m.items() if k not in ("communes_liste", "reference")}, ensure_ascii=False, indent=1))
    sys.exit(1 if m["alertes"] else 0)
