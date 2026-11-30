#!/usr/bin/env python3
"""Rapport de qualité des listes Bruxelles, Wallonie et OSM (lecture seule, sans réseau).
Usage : python3 -I maj/qualite_autres_listes.py [data] [sortie.json]
Écrit data/qualite-listes-autres.json ; code de sortie 1 si un seuil d'alerte est dépassé.
Les valeurs de phases (Bruxelles) et de courant (Wallonie) sont des DÉCLARATIONS, jamais des mesures.
« positions_identiques_meme_exploitant » est compté à 4 décimales (≈ 11 m) ; la liste flamande (qualite_listes.py) l'est à 5 : bases différentes, ne pas les comparer.
La RÉFÉRENCE (clé « reference ») n'avance que sur un passage SANS alerte (contre-expertise Opus du 29/11)."""
import json, sys, math, collections, datetime, os
S = {"bxl": {"vides_pct": 2.0, "variation_pct": 10, "plancher": 1500, "bbox": (50.76, 50.92, 4.24, 4.50)},
     "wal": {"vides_pct": 3.0, "variation_pct": 10, "plancher": 3000, "bbox": (49.45, 50.85, 2.8, 6.45)},
     "osm": {"vides_pct": 55.0, "variation_pct": 10, "plancher": 5000, "bbox": (49.4, 51.6, 2.5, 6.5)}}
def dist_m(a, b):
    return math.hypot((a[0]-b[0])*111320, (a[1]-b[1])*111320*math.cos(math.radians(a[0])))
def paires(pts, seuil=10):
    g = collections.defaultdict(list)
    for i, (la, lo, op) in enumerate(pts): g[(int(la/0.0001), int(lo/0.00015))].append(i)
    n = 0
    for (x, y), ids in g.items():
        for dx in (-1, 0, 1):
            for dy in (-1, 0, 1):
                for j in g.get((x+dx, y+dy), []):
                    for i in ids:
                        if i < j and pts[i][2] and pts[j][2] and pts[i][2] != pts[j][2] \
                           and dist_m(pts[i][:2], pts[j][:2]) <= seuil: n += 1
    return n
def mesure(cle, rows, la, lo, op, idk):
    s = S[cle]; b = s["bbox"]; C = collections.Counter
    ids = C(r.get(idk) for r in rows if r.get(idk) is not None)
    pts = [(r[la], r[lo], (r.get(op) or "").strip()) for r in rows if r.get(la) is not None]
    vides = sum(1 for p in pts if not p[2])
    hors = sum(1 for p in pts if not (b[0] <= p[0] <= b[1] and b[2] <= p[1] <= b[3]))
    pos = C((round(p[0], 4), round(p[1], 4), p[2]) for p in pts)
    return {"n": len(rows), "avec_position": len(pts), "id_doubles": sum(1 for v in ids.values() if v > 1),
            "sans_exploitant": vides, "sans_exploitant_pct": round(100*vides/max(1, len(pts)), 2),
            "hors_boite": hors, "positions_identiques_meme_exploitant": sum(1 for v in pos.values() if v > 1),
            "paires_exploitants_differents_10m": paires(pts)}
def charge(d):
    out = {}
    b = json.load(open(os.path.join(d, "bornes-bruxelles.json")))["stations"]
    m = mesure("bxl", b, "la", "lo", "o", "i")
    m["phases_declarees"] = dict(collections.Counter(r.get("c") for r in b)); out["bxl"] = m
    w = json.load(open(os.path.join(d, "bornes-wallonie.json")))["stations"]
    m = mesure("wal", w, "la", "lo", "o", "i")
    m["courant_declare"] = dict(collections.Counter(r.get("c") for r in w)); out["wal"] = m
    o = []
    for e in json.load(open(os.path.join(d, "bornes-be-osm.json")))["elements"]:
        c = e if "lat" in e else e.get("center", {})
        t = e.get("tags", {})
        o.append({"id": "%s/%s" % (e.get("type"), e.get("id")), "la": c.get("lat"), "lo": c.get("lon"),
                  "o": t.get("operator") or t.get("brand") or t.get("network")})
    out["osm"] = mesure("osm", o, "la", "lo", "o", "id")
    return out
def alertes(cur, prev):
    a = []
    for k, m in cur.items():
        s = S[k]
        if m["sans_exploitant_pct"] > s["vides_pct"]: a.append("%s : sans exploitant %.1f %%" % (k, m["sans_exploitant_pct"]))
        if m["n"] < s["plancher"]: a.append("%s : %d lignes sous le plancher absolu %d" % (k, m["n"], s["plancher"]))  # 30/11 : une liste vidée ne doit jamais passer en silence
        if m["hors_boite"]: a.append("%s : %d hors boîte" % (k, m["hors_boite"]))
        if m["id_doubles"]: a.append("%s : %d identifiants en double" % (k, m["id_doubles"]))
        p = (prev or {}).get(k, {}).get("n")
        if p and abs(100*(m["n"]-p)/p) > s["variation_pct"]: a.append("%s : variation %d -> %d" % (k, p, m["n"]))
    return a
if __name__ == "__main__":
    d = sys.argv[1] if len(sys.argv) > 1 else "data"
    out = sys.argv[2] if len(sys.argv) > 2 else os.path.join(d, "qualite-listes-autres.json")
    old = {}
    try: old = json.load(open(out))
    except Exception: pass
    prev = old.get("reference") or (old.get("listes") if not old.get("alertes") else None)
    cur = charge(d)
    res = {"date": datetime.date.today().isoformat(), "listes": cur, "alertes": alertes(cur, prev)}
    res["reference"] = prev if (res["alertes"] and prev) else cur
    json.dump(res, open(out, "w"), ensure_ascii=False, indent=1)
    print(json.dumps(res, ensure_ascii=False, indent=1))
    sys.exit(1 if res["alertes"] else 0)
