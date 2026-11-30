#!/usr/bin/env python3
"""Note la date du dernier SUCCÈS de téléchargement d'une source (osm, bxl, wal) dans data/fraicheur.json.
Usage : python3 -I maj/fraicheur.py osm|bxl|wal. Lu par maj/alerte_age_listes.py (workflow alerte-age-listes)."""
import datetime, json, os, sys
P = "data/fraicheur.json"
def main():
    cle = sys.argv[1]
    assert cle in ("osm", "bxl", "wal"), cle
    d = json.load(open(P, encoding="utf-8")) if os.path.exists(P) else {}
    d[cle] = datetime.date.today().isoformat()
    json.dump(d, open(P, "w", encoding="utf-8"), ensure_ascii=False, indent=1, sort_keys=True)
if __name__ == "__main__":
    main()
