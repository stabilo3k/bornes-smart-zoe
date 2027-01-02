#!/bin/sh
# Télécharge la couche WFS flamande (pages contrôlées contre numberMatched) et écrit fl.tar.gz + FINI à côté de ce script.
# Les données brutes restent hors Box (dossier temporaire). Aucun contournement : un refus arrête tout.
set -u
DIR=$(cd "$(dirname "$0")" && pwd)
T=$(mktemp -d) || exit 1
UA="bornes-smart-zoe (https://github.com/stabilo3k/bornes-smart-zoe)"
B='https://geoserver.gis.cloud.mow.vlaanderen.be/geoserver/beleid/wfs?SERVICE=WFS&version=2.0.0&request=GetFeature&typeNames=beleid:laadpunten_public&outputFormat=application%2Fjson&srsName=EPSG:4326&sortBy=uniek_identificatienummer,latitude,longitude,laadpunt_teller,connector,adres&count=20000'
echo "EN COURS" > "$DIR/FINI"
s=0; tot=1
while [ $s -lt $tot ]; do
  curl -fsS -A "$UA" --retry 3 --max-time 120 "$B&startIndex=$s" -o "$T/p$s.json" || { echo "ERREUR page $s" > "$DIR/FINI"; exit 1; }
  set -- $(python3 -c 'import json,sys;d=json.load(open(sys.argv[1]));print(d["numberMatched"],len(d["features"]))' "$T/p$s.json")
  [ "${2:-0}" -gt 0 ] || { echo "ERREUR page vide $s" > "$DIR/FINI"; exit 1; }
  tot=$1; s=$((s+$2))
done
# contrôle : tout reçu, aucune ligne répétée (tri unique)
n=$(python3 -c 'import json,sys,glob;F=[f for p in glob.glob(sys.argv[1]+"/p*.json") for f in json.load(open(p))["features"]];print(len(F) if len(F)==int(sys.argv[2])==len({f["id"] for f in F}) else 0)' "$T" "$tot") || n=0
[ "$n" -gt 0 ] || { echo "ERREUR lignes repetees ou manquantes" > "$DIR/FINI"; exit 1; }
tar -C "$T" -czf "$DIR/fl.tar.gz" . || { echo "ERREUR archive" > "$DIR/FINI"; exit 1; }
rm -rf "$T"
echo "OK $n" > "$DIR/FINI"
