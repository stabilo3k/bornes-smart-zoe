#!/usr/bin/env python3
"""Télécharge les bornes de Bruxelles (data.mobility.brussels, CC BY, Paradigm / Eco-Movement)
et écrit un fichier compact bornes-bruxelles.json. Usage : make_bxl.py sortie.json
Source principale : WFS de Bruxelles Mobilité. SECOURS (décision de P.F., 15/12/2026) : seulement si la source principale échoue ou rend trop peu de bornes,
export GeoJSON de la copie du portail opendata.brussels.be de la Ville de Bruxelles (même jeu ; licence CC BY 4 indiquée par la Ville, réponse écrite du 15/12/2026).
Essai réel du 15/12/2026 : le secours rend les mêmes 1752 bornes (mêmes identifiants et champs) que la source principale. En cas de doute (champ absent, moins de 500 bornes) le script échoue plutôt que d'écrire un fichier douteux."""
import json, sys, urllib.request, datetime
import uuid
URL = ("https://data.mobility.brussels/geoserver/bm_equipment/wfs?service=WFS&version=2.0.0&request=GetFeature"
       "&typeNames=bm_equipment:evse&outputFormat=application/json&srsName=EPSG:4326")
URL_SECOURS = "https://opendata.brussels.be/api/explore/v2.1/catalog/datasets/bornes-de-recharge-pour-voitures-electriques-rbc/exports/geojson"
PLANCHER = 500  # même plancher que verif_release.py : moins de bornes = source en panne, jamais publié


def lire(url):
    return json.load(urllib.request.urlopen(urllib.request.Request(url, headers={"User-Agent": "BorneNeutre-maj/1.0"}), timeout=90))


def convertir(d):
    out = []
    for f in d["features"]:
        p = f["properties"]; x, y = f["geometry"]["coordinates"][:2]
        if not p.get("location_id"):
            raise ValueError("enregistrement sans location_id")
        out.append({"i": p["location_id"], "o": p.get("operator_name") or "", "la": round(y, 5), "lo": round(x, 5),
                    "p": p.get("charging_points") or 0, "c": p.get("connector_type") or "", "t": p.get("location_type") or ""})
    if len(out) < PLANCHER:
        raise ValueError("trop peu de bornes : %d" % len(out))
    out.sort(key=lambda r: r["i"])
    return out


def charger():
    try:
        return convertir(lire(URL)), "data.mobility.brussels bm_equipment:evse (Paradigm / Eco-Movement), CC BY"
    except Exception as e:
        print("Source principale en échec (%s) : essai du secours." % e, file=sys.stderr)
    out = convertir(lire(URL_SECOURS))  # une exception ici fait échouer l'étape : l'ancien fichier reste en place
    print("SECOURS utilisé : copie du portail opendata.brussels.be", file=sys.stderr)
    return out, "opendata.brussels.be (Ville de Bruxelles, copie du jeu de Bruxelles Mobilité bm_equipment:evse, Paradigm / Eco-Movement), CC BY 4 ; secours"


def contenu(out):
    """Date de la fiche la plus récente (identifiants UUID v1) : âge du CONTENU, pas du téléchargement."""
    ds = []
    for r in out:
        try:
            u = uuid.UUID(r["i"])
            if u.version == 1:
                ds.append(datetime.datetime(1582, 10, 15) + datetime.timedelta(microseconds=u.time // 10))
        except ValueError:
            pass
    return max(ds).date().isoformat() if ds else ""


if __name__ == "__main__":
    out, generator = charger()
    json.dump({"generator": generator, "date": datetime.date.today().isoformat(), "contenu": contenu(out), "count": len(out), "stations": out},
              open(sys.argv[1], "w"), ensure_ascii=False, separators=(",", ":"))
    print(len(out), "bornes")
