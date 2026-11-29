#!/usr/bin/env python3
"""全世界のデータ（planet）から地域ごとの .crr.gz を作り、Cloudflare R2 に置く（Docker の中で動かす）。

1. planet を最新にする。手元にあれば、前回からの差分（1 日ごとの差分。1 か月で 10 GB ほど）だけを落として当てる。
   なければ（または差分を当てられなければ）まるごと落とす（いくつかのミラーから同時に。md5 を照合する）
2. 道路だけ抜き出す（motorway〜tertiary とその連絡路。数 GB になる）
3. Geofabrik の地域の境界で切り出す（境界は index-v1.json に入っている）
4. 地域ごとに変換し、R2 の <version>/<id>.crr.gz に置く
5. 変換できた地域だけ manifest.json を新しいファイルに向ける（できなかった地域は前回のまま）

使い方：pipeline.py [--dry-run] [--only japan,switzerland]
環境変数：R2_ACCOUNT_ID・R2_ACCESS_KEY_ID・R2_SECRET_ACCESS_KEY・R2_BUCKET（なければ --dry-run と同じ）、
WORK（作業の場所、既定 /work）、PARALLEL（同時に変換する数、既定 4）、
PLANET_URLS（planet の URL を空白区切りで。試すときは国のデータでもよい。md5 は URL＋".md5"）
"""
import argparse
import concurrent.futures
import datetime
import json
import os
import shutil
import subprocess
import sys
import time
import urllib.request

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import manifest  # noqa: E402
import regions as regions_mod  # noqa: E402

HIGHWAYS = "w/highway=" + ",".join(
    f"{c}{s}" for c in ("motorway", "trunk", "primary", "secondary", "tertiary") for s in ("", "_link")
)
PLANET_URLS = [
    "https://ftpmirror.your.org/pub/openstreetmap/pbf/planet-latest.osm.pbf",
    "https://ftp5.gwdg.de/pub/misc/openstreetmap/planet.openstreetmap.org/pbf/planet-latest.osm.pbf",
    "https://ftp.fau.de/osm-planet/pbf/planet-latest.osm.pbf",
]
# 1 日ごとの差分（ミラー。番号はどこも同じ）
REPLICATION_URLS = [
    "https://ftpmirror.your.org/pub/openstreetmap/replication/day/",
    "https://ftp5.gwdg.de/pub/misc/openstreetmap/planet.openstreetmap.org/replication/day/",
]
INDEX_URL = "https://download.geofabrik.de/index-v1.json"
EXTRACT_BATCH = 20


def log(message):
    print(time.strftime("%H:%M:%S"), message, flush=True)


def run(*command, **kwargs):
    return subprocess.run(command, check=True, **kwargs)


def fetch_text(url):
    with urllib.request.urlopen(url, timeout=60) as response:
        return response.read().decode()


def download_planet(planet_dir, urls):
    """planet を落とす。同じ md5 のミラーを全部使い、区間ごとに分けて同時に取る（1 か所あたり 2 本まで）。
    手元のものが最新（md5 が同じ）なら落とさない。"""
    os.makedirs(planet_dir, exist_ok=True)
    path = os.path.join(planet_dir, "planet.osm.pbf")
    done = path + ".md5"
    sums = {}
    for url in urls:
        try:
            sums[url] = fetch_text(url + ".md5").split()[0]
        except Exception as e:
            log(f"no md5 from {url}: {e}")
    if not sums:
        raise RuntimeError("no mirror answered")
    # 先頭のミラーの週に揃える（週の替わり目にミラーごとに中身が違うことがある）
    md5 = next(iter(sums.values()))
    mirrors = [u for u, m in sums.items() if m == md5]
    if os.path.exists(path) and os.path.exists(done) and open(done).read().strip() == md5:
        log(f"planet is up to date ({md5})")
        return path, False
    log(f"downloading from {len(mirrors)} mirrors: {' '.join(mirrors)}")
    part = path + ".part"
    try:
        run("aria2c", "--quiet", "--continue=true", "--file-allocation=none", "--max-tries=10", "--retry-wait=30",
            "--max-connection-per-server=2", f"--split={2 * len(mirrors)}", "--min-split-size=64M",
            "--uri-selector=adaptive", "--auto-file-renaming=false", "--allow-overwrite=true",
            "-d", planet_dir, "-o", os.path.basename(part), *mirrors)
        got = run("md5sum", part, capture_output=True, text=True).stdout.split()[0]
        if got != md5:
            raise RuntimeError(f"md5 mismatch {got} != {md5}")
    except Exception:
        for f in (part, part + ".aria2"):
            if os.path.exists(f):
                os.remove(f)
        raise
    os.replace(part, path)
    with open(done, "w") as f:
        f.write(md5)
    return path, True


def update_planet(path, servers):
    """手元の planet に差分を当てて最新にする。できたら True（失敗しても planet は元のまま）。"""
    for server in servers:
        for _ in range(5):
            # 差分はメモリに読む。1 か月分（10 GB ほど）を一度に当てられるように上限を上げる
            result = subprocess.run(["pyosmium-up-to-date", "-v", "--server", server, "-s", "16000", path])
            if result.returncode == 0:
                return True
            if result.returncode != 1:  # 1 は「途中まで当てた。まだある」
                break
        log(f"update failed with {server}")
    return False


def osm_timestamp(path):
    for key in ("header.option.osmosis_replication_timestamp", "header.option.timestamp"):
        text = run("osmium", "fileinfo", "-g", key, path, capture_output=True, text=True).stdout.strip()
        if text:
            return text
    raise RuntimeError("no timestamp in planet header")


def extract(roads, selected, geometries, run_dir):
    """地域の境界ごとに切り出す（osmium extract に何地域かずつまとめて渡す）。"""
    polygons = os.path.join(run_dir, "polygons")
    extracts = os.path.join(run_dir, "extracts")
    os.makedirs(polygons, exist_ok=True)
    os.makedirs(extracts, exist_ok=True)
    for start in range(0, len(selected), EXTRACT_BATCH):
        batch = selected[start:start + EXTRACT_BATCH]
        items = []
        for region in batch:
            polygon = os.path.join(polygons, region["id"] + ".geojson")
            with open(polygon, "w") as f:
                json.dump({"type": "Feature", "properties": {}, "geometry": geometries[region["id"]]}, f)
            items.append({"output": region["id"] + ".osm.pbf",
                          "polygon": {"file_name": polygon, "file_type": "geojson"}})
        config = os.path.join(run_dir, "extract.json")
        with open(config, "w") as f:
            json.dump({"directory": extracts, "extracts": items}, f)
        log(f"extract {start + 1}-{start + len(batch)} of {len(selected)}")
        run("osmium", "extract", "--overwrite", "-c", config, roads)
    return extracts


def convert(region, extracts, run_dir, version, timestamp):
    """1 つの地域を変換し、manifest に載せる情報を返す。"""
    rid = region["id"]
    source = os.path.join(extracts, rid + ".osm.pbf")
    out_dir = os.path.join(run_dir, "out")
    work = os.path.join(run_dir, "work", rid)
    crr = os.path.join(out_dir, rid + ".crr")
    log_path = os.path.join(run_dir, "logs", rid + ".log")
    with open(log_path, "w") as out:
        run("converter", "convert", source, rid, crr, work, f"--timestamp={timestamp}", stdout=out, stderr=out)
    meta = json.loads(run("converter", "meta", crr, capture_output=True, text=True).stdout)
    gz = crr + ".gz"
    meta.update({
        "id": rid,
        "name": region["name"],
        "file": f"{version}/{rid}.crr.gz",
        "bytes": os.path.getsize(gz),
        "sha256": sha256(gz),
    })
    os.remove(crr)
    os.remove(source)
    shutil.rmtree(work, ignore_errors=True)
    return meta


def sha256(path):
    import hashlib
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def rclone_env():
    account = os.environ["R2_ACCOUNT_ID"]
    env = dict(os.environ)
    env.update({
        "RCLONE_CONFIG_R2_TYPE": "s3",
        "RCLONE_CONFIG_R2_PROVIDER": "Cloudflare",
        "RCLONE_CONFIG_R2_ACCESS_KEY_ID": os.environ["R2_ACCESS_KEY_ID"],
        "RCLONE_CONFIG_R2_SECRET_ACCESS_KEY": os.environ["R2_SECRET_ACCESS_KEY"],
        "RCLONE_CONFIG_R2_ENDPOINT": f"https://{account}.r2.cloudflarestorage.com",
        "RCLONE_CONFIG_R2_NO_CHECK_BUCKET": "true",
    })
    return env


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--dry-run", action="store_true")
    parser.add_argument("--only", default="")
    args = parser.parse_args()
    bucket = os.environ.get("R2_BUCKET", "")
    dry_run = args.dry_run or not bucket
    work = os.environ.get("WORK", "/work")
    parallel = int(os.environ.get("PARALLEL", "4"))
    urls = os.environ.get("PLANET_URLS", "").split() or PLANET_URLS
    version = "v" + datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%d")
    log(f"version={version} dry_run={dry_run}")

    index = json.loads(fetch_text(INDEX_URL))
    only = set(args.only.split(",")) if args.only else None
    selected = [r for group in regions_mod.select(index, only).values() for r in group]
    geometries = {f["properties"]["id"].replace("/", "-"): f["geometry"] for f in index["features"]}
    log(f"regions={len(selected)}")

    planet_dir = os.path.join(work, "planet")
    planet = os.path.join(planet_dir, "planet.osm.pbf")
    # 国のデータで試すとき（PLANET_URLS を指定）は、planet の差分を当てない
    can_update = not os.environ.get("PLANET_URLS")
    if can_update and os.path.exists(planet) and not os.path.exists(planet + ".part"):
        before = osm_timestamp(planet)
        log(f"updating planet from {before}")
        if update_planet(planet, REPLICATION_URLS):
            if os.path.exists(planet + ".md5"):
                os.remove(planet + ".md5")  # 差分を当てたのでミラーの md5 とはもう合わない
            fresh = osm_timestamp(planet) != before
        else:
            log("could not update; downloading the whole planet")
            os.remove(planet)
            planet, fresh = download_planet(planet_dir, urls)
    else:
        planet, fresh = download_planet(planet_dir, urls)
    timestamp = osm_timestamp(planet)
    roads = os.path.join(work, "planet", "roads.osm.pbf")
    if fresh or not os.path.exists(roads):
        log("filtering roads")
        run("osmium", "tags-filter", "--overwrite", planet, HIGHWAYS, "-o", roads)
    log(f"planet timestamp={timestamp} roads={os.path.getsize(roads) // 1_000_000}MB")

    run_dir = os.path.join(work, "runs", version)
    shutil.rmtree(run_dir, ignore_errors=True)
    for d in ("out", "work", "logs"):
        os.makedirs(os.path.join(run_dir, d))
    extracts = extract(roads, selected, geometries, run_dir)

    metas, failed = [], []
    with concurrent.futures.ThreadPoolExecutor(parallel) as pool:
        futures = {pool.submit(convert, r, extracts, run_dir, version, timestamp): r for r in selected}
        for future in concurrent.futures.as_completed(futures):
            rid = futures[future]["id"]
            try:
                meta = future.result()
                metas.append(meta)
                log(f"ok {rid} {meta['bytes'] // 1000}KB edges={meta['edges']}")
            except Exception as e:
                failed.append(rid)
                log(f"FAILED {rid}: {e} (see logs/{rid}.log)")

    meta_dir = os.path.join(run_dir, "meta")
    os.makedirs(meta_dir)
    for meta in metas:
        with open(os.path.join(meta_dir, meta["id"] + ".json"), "w") as f:
            json.dump(meta, f, ensure_ascii=False)
    previous = os.path.join(run_dir, "previous.json")
    out = os.path.join(run_dir, "out")
    if not dry_run:
        env = rclone_env()
        log("uploading")
        run("rclone", "copy", "--transfers", "8", "--include", "*.crr.gz",
            "--header-upload", "Cache-Control: public, max-age=31536000, immutable",
            out, f"r2:{bucket}/{version}", env=env)
        current = subprocess.run(["rclone", "cat", f"r2:{bucket}/manifest.json"], env=env, capture_output=True)
        if current.returncode == 0:
            with open(previous, "wb") as f:
                f.write(current.stdout)
    now = datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
    prev = json.load(open(previous)) if os.path.exists(previous) else None
    merged = manifest.merge(prev, metas, now)
    manifest_path = os.path.join(run_dir, "manifest.json")
    with open(manifest_path, "w") as f:
        json.dump(merged, f, ensure_ascii=False, indent=1)
    if not dry_run:
        run("rclone", "copyto", "--header-upload", "Cache-Control: public, max-age=3600",
            manifest_path, f"r2:{bucket}/manifest.json", env=env)
    shutil.rmtree(os.path.join(run_dir, "work"), ignore_errors=True)
    total = sum(m["bytes"] for m in metas)
    log(f"done: {len(metas)} ok, {len(failed)} failed, {total // 1_000_000}MB" + (f" failed={failed}" if failed else ""))
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
