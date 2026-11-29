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

## License

- Code: MIT (see [LICENSE](LICENSE)).
- Data: the published road files are derived from OpenStreetMap and are available under the
  [Open Database License (ODbL) 1.0](https://opendatacommons.org/licenses/odbl/1-0/).
  © [OpenStreetMap contributors](https://www.openstreetmap.org/copyright).
