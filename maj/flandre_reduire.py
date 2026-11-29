#!/usr/bin/env python3
"""Réduit la couche WFS flamande (beleid:laadpunten_public) : AC seulement, un enregistrement par position.
Usage : python3 maj/flandre_reduire.py <dossier de pages p*.json | fichier compact> <sortie.json.gz> <qualite.json>
Source : Departement Mobiliteit en Openbare Werken (Modellicentie voor gratis hergebruik)."""
import json, sys, os, glob, gzip, collections, datetime
sys.path.insert(0, os.path.dirname(__file__))
import qualite_listes as Q
def lire(p):
    if os.path.isdir(p):
        R = []
        for f in sorted(glob.glob(os.path.join(p, "p*.json")), key=lambda x: int(''.join(c for c in os.path.basename(x) if c.isdigit()) or 0)):
            for ft in json.load(open(f))["features"]:
                q = ft["properties"]
                R.append({"id": q["uniek_identificatienummer"], "uitbater": q["uitbater"], "kw": q["maximaal_vermogen_kw"],
                          "stroom": q["stroomtype"], "lat": q["latitude"], "lon": q["longitude"], "gemeente": q["gemeente"],
                          "adres": q["adres"], "evse": q["evse"], "toegang": q["toegankelijkheid"]})
        return R
    return Q.charge(p)
def main(src, out, qual):
    R = lire(src)
    m = Q.mesures(R)
    prev = None
    try: prev = json.load(open(qual))
    except Exception: pass
    m["alertes"] = Q.alertes(m, prev)
    if m["alertes"]:
        json.dump(m, open(qual, "w"), ensure_ascii=False, indent=1)
        print("ALERTE", m["alertes"]); sys.exit(1)
    P = collections.defaultdict(list)
    for r in R:
        if r["stroom"] != "dc": P[(round(r["lat"], 5), round(r["lon"], 5))].append(r)
    sites = []
    for (la, lo), v in sorted(P.items()):
        ops = sorted({x["uitbater"] or "" for x in v})
        sites.append({"lat": la, "lon": lo, "op": ops[0] if len(ops) == 1 else "; ".join(ops), "n": len(v),
                      "kw": max((x["kw"] or 0) for x in v),
                      "c": "".join(sorted({"1" if x["stroom"] == "ac_1_phase" else "3" for x in v})),
                      "adr": v[0]["adres"], "com": v[0]["gemeente"],
                      "s": 1 if any((x.get("toegang") or "publiek") != "publiek" for x in v) else 0})
    if prev and prev.get("positions_ac") and abs(len(sites) - prev["positions_ac"]) > 0.1 * prev["positions_ac"]:
        print("ALERTE variation > 10 %"); sys.exit(1)
    d = {"source": "Departement Mobiliteit en Openbare Werken, Vlaanderen — Modellicentie voor gratis hergebruik",
         "mention": "Bron: Departement Mobiliteit en Openbare Werken", "date": datetime.date.today().isoformat(),
         "note": "AC seulement ; c = courant déclaré par l'exploitant (1 = mono, 3 = tri), pas une mesure ; s = 1 si au moins un point semi-public ; une entrée = une position",
         "sites": sites}
    with gzip.open(out, "wt", encoding="utf-8") as f: json.dump(d, f, ensure_ascii=False, separators=(",", ":"))
    m["positions_ac"] = len(sites)
    json.dump(m, open(qual, "w"), ensure_ascii=False, indent=1)
    print(len(sites), "sites ->", out)
if __name__ == "__main__": main(*sys.argv[1:4])
