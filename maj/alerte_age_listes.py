#!/usr/bin/env python3
"""Alerte d'ÂGE des listes (30/11/2026) : échoue (donc notification GitHub) si une liste n'a pas été rafraîchie à temps.
Seuils : OSM 3 jours, Bruxelles et Wallonie 10 jours (rythme hebdomadaire + marge), Flandre 45 jours (règle 29f).
Lit data/fraicheur.json (dernier succès par source) et data/meta.json (date de la copie flamande). Aucune requête réseau.
Usage : python3 -I maj/alerte_age_listes.py [aujourd'hui AAAA-MM-JJ, pour les tests]"""
import datetime, json, os, sys
SEUILS = {"osm": 3, "bxl": 10, "wal": 10, "fla": 45}
NOMS = {"osm": "OpenStreetMap", "bxl": "Bruxelles", "wal": "Wallonie", "fla": "Flandre (copie mensuelle)"}
def dates():
    f = json.load(open("data/fraicheur.json", encoding="utf-8")) if os.path.exists("data/fraicheur.json") else {}
    m = json.load(open("data/meta.json", encoding="utf-8"))
    f["fla"] = (m.get("files", {}).get("flandre-ac.json.gz") or {}).get("date", "")
    for k, nom, champ in (("bxl_contenu", "bornes-bruxelles.json", "contenu"), ("wal_contenu", "bornes-wallonie.json", "donnees")):
        try:
            f[k] = json.load(open("data/" + nom, encoding="utf-8")).get(champ, "")
        except Exception:
            f[k] = ""
    return f
def alertes(f, auj):
    a = []
    for k, seuil in SEUILS.items():
        d = f.get(k, "")
        try: age = (auj - datetime.date.fromisoformat(d)).days
        except Exception:
            a.append("%s : date inconnue" % NOMS[k]); continue
        print("%s : %s (%d jours, seuil %d)" % (NOMS[k], d, age, seuil))
        if age > seuil: a.append("%s : %d jours sans rafraîchissement (seuil %d)" % (NOMS[k], age, seuil))
    return a
def main():
    auj = datetime.date.fromisoformat(sys.argv[1]) if len(sys.argv) > 1 else datetime.date.today()
    a = alertes(dates(), auj)
    for x in a: print("ALERTE", x)
    f = dates()
    for k in ("bxl_contenu", "wal_contenu"):  # AVIS seulement : ne change jamais le code de sortie
        try:
            age = (auj - datetime.date.fromisoformat(f.get(k, ""))).days
        except ValueError:
            continue
        if age > 180:
            print("AVIS contenu ancien : %s, %s (%d jours)" % (k.split("_")[0], f[k], age))
    sys.exit(1 if a else 0)
if __name__ == "__main__":
    main()
