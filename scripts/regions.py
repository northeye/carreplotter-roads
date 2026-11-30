#!/usr/bin/env python3
"""Geofabrik の一覧（index-v1.json）から、変換する地域を選んでグループごとの JSON にする。

- 単位は国。米国だけは州（と自治領）ごとにする（国全体だと大きすぎるため）
- 対象外：中国・韓国（市場外）、南極
- 使い方：regions.py <index-v1.json> [地域の id をカンマ区切り（試しに絞るとき）]
  出力：{"africa": [{"id","name","url","countries"}...], ...}（countries は ISO 3166-1 の国の符号。米国の州は ["US"]）
"""
import json
import sys

EXCLUDE = {"CN", "KR", "AQ"}

# グループは大陸ごと（GitHub Actions の matrix は 1 つ 256 件まで。順に流して同時のダウンロードを抑える）
GROUPS = {
    "africa": "africa",
    "asia": "asia",
    "russia": "asia",
    "europe": "europe",
    "north-america": "americas",
    "us": "americas",
    "central-america": "americas",
    "south-america": "americas",
    "australia-oceania": "oceania",
    "france": "europe",
}


def select(index, only=None):
    features = [f["properties"] for f in index["features"]]
    groups = {}
    for p in features:
        parent = p.get("parent")
        codes = p.get("iso3166-1:alpha2") or []
        if p["id"] == "us":
            continue  # 州ごとに分ける
        if parent == "us":
            if not (p.get("iso3166-2") or codes):
                continue  # us-midwest などのまとまり
        elif not codes:
            continue
        if EXCLUDE.intersection(codes):
            continue
        if only and p["id"] not in only:
            continue
        group = GROUPS.get(parent or p["id"])
        if group is None:
            raise SystemExit(f"unknown parent {parent} for {p['id']}")
        groups.setdefault(group, []).append({
            "id": p["id"].replace("/", "-"),
            "name": p["name"],
            "url": p["urls"]["pbf"],
            # アプリが端末の国の地域を先に出し、国の名前を端末の言葉で出すのに使う
            "countries": codes or ["US"],
        })
    for regions in groups.values():
        regions.sort(key=lambda r: r["id"])
    return groups


if __name__ == "__main__":
    with open(sys.argv[1]) as f:
        index = json.load(f)
    only = set(sys.argv[2].split(",")) if len(sys.argv) > 2 and sys.argv[2] else None
    print(json.dumps(select(index, only), ensure_ascii=False, separators=(",", ":")))
