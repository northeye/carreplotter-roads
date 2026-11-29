# Road file format (.crr), version 1

A compact road graph for one region, read by the CarReplotter app to fill GPS gaps (tunnels, underground roads)
along roads. Built from OpenStreetMap; only roads tagged `highway=motorway|trunk|primary|secondary|tertiary`
and their `_link` roads are included.

All integers are little-endian. Varints are unsigned LEB128 (7 bits per byte, low bits first, high bit set when
more bytes follow). Signed varints use zigzag encoding. Coordinates are integers in microdegrees (degrees × 10⁶).

## Header

| Field | Type | Notes |
| --- | --- | --- |
| magic | 4 bytes | `CRRD` |
| version | u16 | `1` |
| reserved | u16 | `0` |
| osmTimestamp | i64 | OSM data time (ms since epoch), 0 if unknown |
| regionLength | u16 | |
| region | UTF-8 | e.g. `japan` |
| cell | i32 | grid cell size in microdegrees (`250000` = 0.25°) |
| originRow | i32 | `floor(lat / cell)` of the first row |
| originCol | i32 | `floor(lon / cell)` of the first column |
| rows | u16 | |
| cols | u16 | |
| edgeCount | i32 | edges in the file (edge ids are `0 until edgeCount`) |
| offsets | (rows × cols + 1) × u32 | start of each cell's data, relative to the end of the header; the last entry is the end |

Cells are stored row by row (row 0 = southernmost). A cell with no data has equal start and end offsets.

## Cell data

`varint count`, then `count` edges. An edge is stored in every cell that any of its segments' bounding boxes touches,
so readers must de-duplicate by edge id.

| Field | Type | Notes |
| --- | --- | --- |
| id | varint | edge id |
| flags | u8 | see below |
| from | varint | junction id at the first point |
| to | varint | junction id at the last point |
| n | varint | number of points (≥ 2) |
| points | n × (signed lat, signed lon) | first point relative to the cell's south-west corner, then deltas from the previous point |

Flags:

| Bits | Meaning |
| --- | --- |
| 0–2 | road class: 0 motorway, 1 trunk, 2 primary, 3 secondary, 4 tertiary |
| 3 | link road (`*_link`) |
| 4 | may be driven from `from` to `to` |
| 5 | may be driven from `to` to `from` |
| 6 | tunnel |

Edges are split at junctions (nodes shared by two or more roads, and road ends), so a junction id connects edges.
Junction ids are only meaningful within one file. Shapes are simplified (Douglas–Peucker, 2 m).

Oneway rules: `oneway=yes|true|1` → forward only, `oneway=-1|reverse` → backward only, `oneway=no` → both;
otherwise `motorway`, `motorway_link` and roundabouts are forward only and other roads are both ways.
