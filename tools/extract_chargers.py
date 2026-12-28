"""Extrae las estaciones de carga de un .osm.pbf a teselas comprimidas para la app.

Uso: python extract_chargers.py carpeta_salida entrada.osm.pbf [entrada2.osm.pbf ...]

Escribe en carpeta_salida un fichero por cuadro de 1° x 1° (t_<lat>_<lon>.bin, gzip de
JSON por líneas) más index.txt con los cuadros que existen. La app solo abre los cuadros
por los que pasa el coche. Cada línea lleva lat, lon y las etiquetas que lee
EvRouteEngine.parsePowerKw; se guardan todas las estaciones y la app filtra las rápidas.

Dos pasadas para no necesitar un índice de nodos de toda Europa: la primera guarda los
nodos-estación y las vías-estación (con sus ids de nodo); la segunda busca solo la
posición de esos nodos para calcular el centro de cada vía.

Los datos son de OpenStreetMap (ODbL), © colaboradores de OpenStreetMap.
"""
import gzip
import json
import math
import os
import sys
from collections import defaultdict

import osmium

KEEP = [
    "name", "operator", "brand", "network", "output", "maxpower",
    "socket:type2_combo", "socket:ccs", "socket:chademo", "socket:tesla_supercharger",
    "socket:type2_combo:output", "socket:ccs:output", "socket:chademo:output",
    "socket:type2:output",
]


def keep_tags(tags):
    return {k: tags[k] for k in KEEP if k in tags}


def main():
    out_dir = sys.argv[1]
    sources = sys.argv[2:]
    rows = []
    ways = []          # (tags, [node ids])
    for src in sources:
        print("pasada 1:", src, flush=True)
        fp = osmium.FileProcessor(src, osmium.osm.NODE | osmium.osm.WAY) \
            .with_filter(osmium.filter.TagFilter(("amenity", "charging_station")))
        for o in fp:
            tags = {t.k: t.v for t in o.tags}
            if o.is_node():
                if o.location.valid():
                    rows.append((o.location.lat, o.location.lon, keep_tags(tags)))
            elif o.is_way():
                ways.append((keep_tags(tags), [n.ref for n in o.nodes]))
        print("  nodos:", len(rows), "vías:", len(ways), flush=True)

    if ways:
        wanted = {nid for _, ids in ways for nid in ids}
        loc = {}
        for src in sources:
            print("pasada 2:", src, "buscando", len(wanted), "nodos", flush=True)
            fp = osmium.FileProcessor(src, osmium.osm.NODE) \
                .with_filter(osmium.filter.IdFilter(wanted))
            for n in fp:
                if n.location.valid():
                    loc[n.id] = (n.location.lat, n.location.lon)
        for tags, ids in ways:
            pts = [loc[i] for i in ids if i in loc]
            if pts:
                rows.append((sum(p[0] for p in pts) / len(pts), sum(p[1] for p in pts) / len(pts), tags))

    tiles = defaultdict(list)
    seen = set()
    for lat, lon, tags in rows:
        key = (round(lat, 4), round(lon, 4), tags.get("name", ""))
        if key in seen:
            continue
        seen.add(key)
        tiles[(math.floor(lat), math.floor(lon))].append(
            {"lat": round(lat, 5), "lon": round(lon, 5), "tags": tags})

    os.makedirs(out_dir, exist_ok=True)
    total = 0
    for (la, lo), items in sorted(tiles.items()):
        with gzip.open(os.path.join(out_dir, f"t_{la}_{lo}.bin"), "wt", encoding="utf-8", compresslevel=9) as f:
            for r in items:
                f.write(json.dumps(r, ensure_ascii=False, separators=(",", ":")) + "\n")
        total += len(items)
    with open(os.path.join(out_dir, "index.txt"), "w", encoding="utf-8") as f:
        f.write("\n".join(f"{la}_{lo}" for la, lo in sorted(tiles)) + "\n")
    print("guardadas", total, "estaciones en", len(tiles), "cuadros en", out_dir)


main()
