# carreplotter-roads

Road data for [CarReplotter](https://carreplotter.northeye.biz/), built monthly from OpenStreetMap.

When GPS drops out in a tunnel or an underground road, CarReplotter draws the gap along the roads instead of a
straight line, if the road route matches the distance driven (from the car's speed). This repository holds the
converter that turns [Geofabrik](https://download.geofabrik.de/) extracts into a compact road graph per region
(see [FORMAT.md](FORMAT.md)), and the workflow that publishes it.

Only major roads are included (`motorway` to `tertiary` and their links). The app works on the device: it never
sends your location anywhere; it only downloads the regions you choose.

## Build locally

Requires JDK 17 and [osmium-tool](https://osmcode.org/osmium-tool/).

```bash
./gradlew :converter:installDist
converter/build/install/converter/bin/converter convert japan-latest.osm.pbf japan japan.crr work
converter/build/install/converter/bin/converter route japan.crr 35.76138 139.90261 35.69637 139.93815
```

## Publishing

Once a month, a Linux machine runs the [Docker image](Dockerfile) from a systemd timer
([`deploy/`](deploy)). The image ([`scripts/pipeline.py`](scripts/pipeline.py)):

1. updates the OSM planet with the daily diffs (or downloads it from mirrors the first time; checked against its md5),
2. keeps only the major roads,
3. cuts it into regions using the region boundaries from [Geofabrik's index](https://download.geofabrik.de/index-v1.json):
   one region per country, one per state in the US; mainland China, South Korea and Antarctica are skipped,
4. converts each region and uploads it to Cloudflare R2, then updates `manifest.json`,
5. deletes old versions from R2: a version is kept while `manifest.json` points to it, and the two newest versions
   are always kept (the app keeps the files it downloaded, so older versions are not needed). Only the three newest
   `runs/` are kept in the work folder.

```
manifest.json                 # list of regions: id, name, countries (ISO 3166-1), file, bytes, sha256, osmTimestamp, bbox
v2026-12-03/japan.crr.gz      # one folder per run; files never change once uploaded
```

If a region fails, `manifest.json` keeps pointing at its previous file. Without the R2 settings (or with `--dry-run`)
nothing is uploaded; the files and the manifest stay in the work folder (`runs/<version>/`).

```bash
docker build -t carreplotter-roads .
docker run --rm -v /path/to/work:/work --env-file r2.env carreplotter-roads [--dry-run] [--only japan,switzerland]
```

`r2.env` holds `R2_ACCOUNT_ID`, `R2_ACCESS_KEY_ID`, `R2_SECRET_ACCESS_KEY` and `R2_BUCKET`. The work folder needs
about 150 GB.

## License

- Code: MIT (see [LICENSE](LICENSE)).
- Data: the published road files are derived from OpenStreetMap and are available under the
  [Open Database License (ODbL) 1.0](https://opendatacommons.org/licenses/odbl/1-0/).
  © [OpenStreetMap contributors](https://www.openstreetmap.org/copyright).
