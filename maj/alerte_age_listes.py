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
    sys.exit(1 if a else 0)
if __name__ == "__main__":
    main()
