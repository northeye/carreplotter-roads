#!/usr/bin/env python3
"""変換した地域の情報（meta/*.json）を前回の manifest.json に重ねて、新しい manifest.json を作る。

今回変換できなかった地域は前回の項目（前の月のファイル）を残す。
使い方：manifest.py <meta のフォルダー> <前回の manifest.json（なければ存在しないパス）> <出力>
"""
import datetime
import glob
import json
import os
import sys

FORMAT = 1


def merge(previous, metas, now):
    regions = {r["id"]: r for r in (previous or {}).get("regions", [])}
    for meta in metas:
        regions[meta["id"]] = meta
    return {
        "format": FORMAT,
        "generated": now,
        "license": "ODbL-1.0",
        "attribution": "© OpenStreetMap contributors",
        "regions": sorted(regions.values(), key=lambda r: r["id"]),
    }


if __name__ == "__main__":
    meta_dir, previous_path, output = sys.argv[1:4]
    metas = []
    for path in sorted(glob.glob(os.path.join(meta_dir, "**", "*.json"), recursive=True)):
        with open(path) as f:
            metas.append(json.load(f))
    previous = None
    if os.path.exists(previous_path):
        with open(previous_path) as f:
            previous = json.load(f)
    now = datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
    with open(output, "w") as f:
        json.dump(merge(previous, metas, now), f, ensure_ascii=False, indent=1)
    print(f"regions: {len(metas)} updated")
