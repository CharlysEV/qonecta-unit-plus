"""Fast chargers of Germany for the built-in list, from the official register of the Bundesnetzagentur.

Usage: python build_german_chargers.py Ladesaeulenregister.csv ne_10m_admin_0_countries.geojson assets/chargers

Data: Ladesäulenregister, Bundesnetzagentur.de, CC BY 4.0 (https://www.bundesnetzagentur.de/ladesaeulenkarte).
Edited here: only stations in service with a CCS plug, the points of one site joined, operator names shortened.
Border: Natural Earth 1:10m (public domain).

The two sources are never mixed in a file: d_<lat>_<lon>.bin holds the official stations, and the OpenStreetMap
stations inside Germany are taken out of t_<lat>_<lon>.bin (written by extract_chargers.py). index.txt lists the
squares that have either of them.
"""
import csv
import glob
import gzip
import json
import math
import os
import re
import sys
from collections import Counter, defaultdict

BRANDS = [(re.compile(p, re.I), b) for p, b in [
    (r"^EnBW", "EnBW"), (r"^Tesla", "Tesla Supercharger"), (r"^BP Europa", "Aral pulse"), (r"^IONITY", "IONITY"),
    (r"^Shell", "Shell Recharge"), (r"^EWE Go", "EWE Go"), (r"^Allego", "Allego"), (r"^Pfalzwerke", "Pfalzwerke"),
    (r"^Lidl", "Lidl"), (r"^Kaufland", "Kaufland"), (r"^E\.?ON ", "E.ON Drive"), (r"^Vattenfall", "Vattenfall InCharge"),
    (r"^Mer Germany", "Mer Germany"), (r"^ALDI S", "ALDI SÜD"), (r"^ALDI N", "ALDI Nord"), (r"^TEAG", "TEAG Mobil"),
    (r"^TotalEnergies", "TotalEnergies"), (r"^Circle K", "Circle K"), (r"^Electra ", "Electra"),
    (r"^EDEKA", "EDEKA"), (r"^Fastned", "Fastned"), (r"^Plenitude", "Plenitude"), (r"^Comfortcharge", "Comfortcharge"),
    (r"^Atlante", "Atlante"), (r"^Powerdot", "Powerdot"), (r"^JET ", "JET"), (r"^ORLEN", "ORLEN"),
]]
LEGAL = re.compile(
    r"[\s,]+(gemeinnützige\s+)?(GmbH|AG|SE|KG|KGaA|mbH|e\.?\s?G\.?|e\.?\s?K\.?|e\.?\s?V\.?|OHG|oHG|UG|Aktiengesellschaft"
    r"|S\.r\.l\.|B\.V\.|Ltd\.?|Stiftung|\(haftungsbeschränkt\))(?=[\s,&]|$).*$", re.I)
# Words that would make the app take a street for a charging network («Nikola-Tesla-Straße»).
NETWORK_WORDS = re.compile(r"tesla|supercharger|ionity|enel|galp|electra|allego|shell|enbw|atlante|lidl|aral\b|fastned|repsol|wenea|"
                           r"destination|zunder|endesa|cepsa|etecnic|naturgy|acciona|kaufland|aldi\b|ewe\b|mer\b|edeka|jet\b", re.I)


def brand(operator):
    op = " ".join(operator.split())
    for rx, name in BRANDS:
        if rx.search(op):
            return name
    return LEGAL.sub("", op).strip(" ,&-") or op


def number(s):
    return float(s.strip().replace(",", "."))


def ccs_kw(row, plugs):
    """(number of CCS plugs, kW of the strongest) of one device."""
    n, best = 0, 0.0
    for i in plugs:
        kinds = [k.strip() for k in row[i].split(";")]
        kws = [k.strip() for k in row[i + 1].split(";")]
        hits = [j for j, k in enumerate(kinds) if "CCS" in k]
        if not hits:
            continue
        n += 1
        for j in hits:
            try:
                best = max(best, number(kws[j] if j < len(kws) else kws[-1]))
            except ValueError:
                pass
    return n, best


def metres(a, b):
    return math.hypot((a[0] - b[0]) * 111320, (a[1] - b[1]) * 111320 * math.cos(math.radians(a[0])))


def germany(path):
    for f in json.load(open(path, encoding="utf-8"))["features"]:
        if f["properties"].get("ADM0_A3") == "DEU":
            g = f["geometry"]
            return g["coordinates"] if g["type"] == "MultiPolygon" else [g["coordinates"]]
    raise SystemExit("Germany not found")


def inside(polys, lat, lon):
    def ring(r):
        c = False
        for (x1, y1), (x2, y2) in zip(r, r[1:]):
            if (y1 > lat) != (y2 > lat) and lon < (x2 - x1) * (lat - y1) / (y2 - y1) + x1:
                c = not c
        return c
    return any(ring(p[0]) and not any(ring(h) for h in p[1:]) for p in polys)


def write(path, items):
    with open(path, "wb") as raw, gzip.GzipFile(fileobj=raw, mode="wb", compresslevel=9, mtime=0, filename="") as f:
        for r in items:
            f.write((json.dumps(r, ensure_ascii=False, separators=(",", ":")) + "\n").encode("utf-8"))


def main():
    sys.stdout.reconfigure(encoding="utf-8")
    src, borders, out = sys.argv[1:4]
    rows = list(csv.reader(open(src, encoding="utf-8-sig", newline=""), delimiter=";"))
    h = next(i for i, r in enumerate(rows) if "Betreiber" in r)
    head = rows[h]
    col = head.index
    plugs = [i for i, x in enumerate(head) if x.startswith("Steckertypen")]
    updated = next(m.group(1) for r in rows[:h] for m in [re.search(r"vom:\s*([\d.]+)", r[0])] if m)

    sites = defaultdict(list)       # brand -> sites
    grid = defaultdict(list)
    skipped = Counter()
    for r in rows[h + 1:]:
        n, kw = ccs_kw(r, plugs)
        if not n:
            skipped["no CCS"] += 1
            continue
        if r[col("Status")] != "In Betrieb":
            skipped["not in service"] += 1
            continue
        try:
            lat, lon = number(r[col("Breitengrad")]), number(r[col("Längengrad")])
            total = number(r[col("Nennleistung Ladeeinrichtung [kW]")] or "0")
        except ValueError:
            skipped["bad number"] += 1
            continue
        if not (47.2 < lat < 55.1 and 5.8 < lon < 15.1):
            skipped["outside Germany"] += 1
            continue
        if total > 0:
            kw = min(kw, total) if kw > 0 else total
        kw = min(kw, 400.0)     # a few give the power of the whole cabinet
        b = brand(r[col("Betreiber")])
        cx, cy = int(lat * 500), int(lon * 320)
        near = [s for i in (-1, 0, 1) for j in (-1, 0, 1) for s in grid[(b, cx + i, cy + j)] if metres(s["pos"], (lat, lon)) <= 120]
        if near:
            s = min(near, key=lambda s: metres(s["pos"], (lat, lon)))
            s["n"] += n
            s["kw"] = max(s["kw"], kw)
            continue
        street = " ".join((r[col("Straße")] + " " + r[col("Hausnummer")]).split())
        town = r[col("Ort")].strip()
        where = ", ".join(x for x in (street, town) if x and not NETWORK_WORDS.search(x))
        s = {"pos": (lat, lon), "n": n, "kw": kw, "b": b, "where": where}
        grid[(b, cx, cy)].append(s)
        sites[b].append(s)

    tiles = defaultdict(list)
    for b in sites:
        for s in sites[b]:
            lat, lon = s["pos"]
            tiles[(math.floor(lat), math.floor(lon))].append({
                "lat": round(lat, 5), "lon": round(lon, 5), "tags": {
                    "name": b + (" · " + s["where"] if s["where"] else ""), "operator": b,
                    "socket:type2_combo": str(s["n"]), "socket:type2_combo:output": f"{s['kw']:g} kW", "source": "BNetzA"}})
    total = sum(map(len, tiles.values()))
    print("register of", updated, "| sites", total, "| skipped", dict(skipped))
    print(Counter({b: len(v) for b, v in sites.items()}).most_common(45))
    if total < 15000:
        raise SystemExit("too few sites: is it the whole register?")

    polys = germany(borders)
    removed = 0
    for p in glob.glob(os.path.join(out, "t_*.bin")):
        la, lo = map(int, re.search(r"t_(-?\d+)_(-?\d+)\.bin$", p).groups())
        if not (47 <= la <= 55 and 5 <= lo <= 15):
            continue
        items = [json.loads(x) for x in gzip.open(p, "rt", encoding="utf-8") if x.strip()]
        keep = [e for e in items if not inside(polys, e["lat"], e["lon"])]
        if len(keep) == len(items):
            continue
        removed += len(items) - len(keep)
        if keep:
            write(p, keep)
        else:
            os.remove(p)
    for p in glob.glob(os.path.join(out, "d_*.bin")):
        os.remove(p)
    for (la, lo), items in tiles.items():
        write(os.path.join(out, f"d_{la}_{lo}.bin"), sorted(items, key=lambda e: (e["lat"], e["lon"])))
    keys = {tuple(map(int, re.search(r"_(-?\d+)_(-?\d+)\.bin$", p).groups())) for p in glob.glob(os.path.join(out, "*.bin"))}
    with open(os.path.join(out, "index.txt"), "w", encoding="utf-8", newline="\n") as f:
        f.write("\n".join(f"{a}_{b}" for a, b in sorted(keys)) + "\n")
    print("OpenStreetMap stations taken out:", removed, "| squares:", len(keys))


main()
