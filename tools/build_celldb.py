"""
Builds assets/celldb.bin for Pursuit Guard from an OpenCelliD per-country CSV (Bangladesh = 470.csv).

CSV columns (no header): radio,mcc,net,area,cell,unit,lon,lat,range,samples,changeable,created,updated,averageSignal

Output (big-endian, read by CellDb.java):
  int magic 'PGC1', int count, then count records sorted by key:
  long key, float lat, float lon, int range_m

Key layout (64 bit):  type(2) | mnc(8) | area(20) | cell(34)
  type 1 = exact cell          (mnc, area, cell)
  type 2 = 4G tower site       (mnc, eci >> 8)      - other antennas of the same tower share its position
  type 3 = area centroid       (mnc, area)          - TAC/LAC middle, coarse fallback
Usage: python -I build_celldb.py <470.csv> <out celldb.bin>
"""
import csv
import math
import struct
import sys
from collections import defaultdict


def key(t, mnc, area, cell):
    return (t << 62) | ((mnc & 0xFF) << 54) | ((area & 0xFFFFF) << 34) | (cell & 0x3FFFFFFFF)


def dist_m(lat1, lon1, lat2, lon2):
    dy = (lat2 - lat1) * 111_320
    dx = (lon2 - lon1) * 111_320 * math.cos(math.radians((lat1 + lat2) / 2))
    return math.hypot(dx, dy)


def main(src, dst):
    exact = {}
    sites = defaultdict(list)
    areas = defaultdict(list)
    with open(src, newline="") as f:
        for row in csv.reader(f):
            if len(row) < 9 or not row[1].isdigit():
                continue
            radio, mnc, area, cell = row[0], int(row[2]), int(row[3]), int(row[4])
            lon, lat, rng = float(row[6]), float(row[7]), int(float(row[8]) or 1000)
            rng = max(150, min(rng, 5000))
            exact[key(1, mnc, area, cell)] = (lat, lon, rng)
            if radio == "LTE":
                sites[(mnc, cell >> 8)].append((lat, lon, rng))
            areas[(mnc, area)].append((lat, lon))

    records = dict(exact)
    for (mnc, site), pts in sites.items():
        lat = sum(p[0] for p in pts) / len(pts)
        lon = sum(p[1] for p in pts) / len(pts)
        rng = max(p[2] for p in pts)
        records[key(2, mnc, 0, site)] = (lat, lon, rng)
    for (mnc, area), pts in areas.items():
        lat = sum(p[0] for p in pts) / len(pts)
        lon = sum(p[1] for p in pts) / len(pts)
        spread = max(dist_m(lat, lon, p[0], p[1]) for p in pts)
        records[key(3, mnc, area, 0)] = (lat, lon, int(max(1500, min(spread + 1000, 20000))))

    def signed(k):
        return k - (1 << 64) if k >= (1 << 63) else k

    # Java's Arrays.binarySearch works on signed longs, so sort by the signed value.
    keys = sorted(records, key=signed)
    with open(dst, "wb") as out:
        out.write(b"PGC1")
        out.write(struct.pack(">i", len(keys)))
        for k in keys:
            lat, lon, rng = records[k]
            out.write(struct.pack(">qffi", signed(k), lat, lon, rng))
    print(f"cells={len(exact)} sites={len(sites)} areas={len(areas)} records={len(keys)} -> {dst}")


if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2])
