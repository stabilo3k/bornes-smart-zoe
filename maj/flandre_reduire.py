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
