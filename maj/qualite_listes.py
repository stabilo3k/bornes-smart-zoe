#!/usr/bin/env python3
"""Rapport de qualité des listes (A) — lecture seule, sans réseau.
Usage : python3 -I qualite_listes.py <flandre-complete.json> [sortie.json]
Écrit data/qualite-listes.json ; code de sortie 1 si un seuil d'alerte est dépassé."""
import json, sys, math, collections, datetime
SEUILS = {"communes_min": 280, "lignes_delta_max_pct": 10, "id_doubles_max": 200,
          "exploitants_vides_max": 50, "ac_mixtes_max_pct": 3.0, "dc_faible_kw_max": 200}
def charge(p):
    d = json.load(open(p)); F = d["fields"]
    return [dict(zip(F, r)) for r in d["rows"]]
def mesures(R):
    C = collections.Counter
    pos = collections.defaultdict(list)
    for r in R: pos[(round(r["lat"], 5), round(r["lon"], 5))].append(r)
    ids = C(r["id"] for r in R)
    mixtes = sum(1 for v in pos.values() if len({x["stroom"] for x in v if x["stroom"] != "dc"}) > 1)
    ac = [k for k, v in pos.items() if any(x["stroom"] != "dc" for x in v)]
    return {"date": datetime.date.today().isoformat(), "lignes": len(R), "positions": len(pos),
            "positions_ac": len(ac), "communes": len({r["gemeente"] for r in R}),
            "stroom": dict(C(r["stroom"] for r in R)),
            "id_doubles": sum(1 for v in ids.values() if v > 1),
            "exploitants_vides": sum(1 for r in R if not (r["uitbater"] or "").strip()),
            "positions_ac_mixtes": mixtes,
            "ac_mixtes_pct": round(100 * mixtes / max(1, len(ac)), 2),
            "dc_kw_faible": sum(1 for r in R if r["stroom"] == "dc" and (r["kw"] or 0) <= 22)}
def alertes(m, precedent=None):
    a = []
    if m["communes"] < SEUILS["communes_min"]: a.append("communes %d" % m["communes"])
    if m["id_doubles"] > SEUILS["id_doubles_max"]: a.append("id doubles %d" % m["id_doubles"])
    if m["exploitants_vides"] > SEUILS["exploitants_vides_max"]: a.append("exploitants vides")
    if m["ac_mixtes_pct"] > SEUILS["ac_mixtes_max_pct"]: a.append("positions AC mixtes %s %%" % m["ac_mixtes_pct"])
    if m["dc_kw_faible"] > SEUILS["dc_faible_kw_max"]: a.append("DC <= 22 kW")
    if precedent and precedent.get("lignes"):
        d = 100 * (m["lignes"] - precedent["lignes"]) / precedent["lignes"]
        if abs(d) > SEUILS["lignes_delta_max_pct"]: a.append("variation lignes %.1f %%" % d)
    return a
if __name__ == "__main__":
    m = mesures(charge(sys.argv[1]))
    out = sys.argv[2] if len(sys.argv) > 2 else None
    prev = None
    try: prev = json.load(open(out)) if out else None
    except Exception: pass
    m["alertes"] = alertes(m, prev)
    if out: json.dump(m, open(out, "w"), ensure_ascii=False, indent=1)
    print(json.dumps(m, ensure_ascii=False, indent=1))
    sys.exit(1 if m["alertes"] else 0)
