#!/usr/bin/env python3
"""Alerte « aucun relevé depuis 7 jours » (FB7, 30/11/2026) : échoue (donc notification GitHub) si le relevé le plus récent
de l'archive communautaire (data/archive-communaute/releves.json, dates au jour) a plus de SEUIL jours.
L'archive n'est mise à jour que le dimanche : on tolère donc 3 jours de décalage (seuil 10 = 7 + 3). Lecture seule, aucun réseau.
Usage : python3 -I maj/alerte_releves.py [aujourd'hui AAAA-MM-JJ, pour les tests]"""
import datetime, json, sys
SEUIL = 10
def plus_recent(rows):
    d = [str(r.get("ts", ""))[:10] for r in rows if isinstance(r, dict)]
    d = [x for x in d if len(x) == 10]
    return max(d) if d else ""
def alerte(rows, auj):
    d = plus_recent(rows)
    try: age = (auj - datetime.date.fromisoformat(d)).days
    except Exception: return "aucun relevé daté dans l'archive"
    print("relevé le plus récent de l'archive : %s (%d jours, seuil %d)" % (d, age, SEUIL))
    return ("aucun relevé depuis %d jours (seuil %d)" % (age, SEUIL)) if age > SEUIL else None
def main():
    auj = datetime.date.fromisoformat(sys.argv[1]) if len(sys.argv) > 1 else datetime.date.today()
    a = alerte(json.load(open("data/archive-communaute/releves.json", encoding="utf-8")), auj)
    if a: print("ALERTE", a)
    sys.exit(1 if a else 0)
if __name__ == "__main__":
    main()
