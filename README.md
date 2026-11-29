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

[`monthly.yml`](.github/workflows/monthly.yml) runs on the 3rd of every month (and by hand). It converts each
country from Geofabrik (US: each state; mainland China, South Korea and Antarctica are skipped), one job per
region, continent by continent, at most 4 downloads at a time. The files go to Cloudflare R2:

```
manifest.json                 # list of regions: id, name, file, bytes, sha256, osmTimestamp, bbox
v2026-12-03/japan.crr.gz      # one folder per run; files never change once uploaded
```

If a region fails, `manifest.json` keeps pointing at its previous file. Until the R2 settings exist (or with
`dry_run`), the workflow builds everything but uploads nothing; the manifest is kept as a run artifact.

Settings: repository variable `R2_BUCKET`, secrets `R2_ACCOUNT_ID`, `R2_ACCESS_KEY_ID`, `R2_SECRET_ACCESS_KEY`.

## License

- Code: MIT (see [LICENSE](LICENSE)).
- Data: the published road files are derived from OpenStreetMap and are available under the
  [Open Database License (ODbL) 1.0](https://opendatacommons.org/licenses/odbl/1-0/).
  © [OpenStreetMap contributors](https://www.openstreetmap.org/copyright).
