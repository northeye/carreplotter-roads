package biz.northeye.carreplotter.roads

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream

/**
 * 道路のデータを組み立てて .crr に書く。道は交差点（2 本以上の道が使う点・道の端）で区切った「辺」にして、
 * 線を間引いてから、通るマスすべてに入れる（読む側は辺の番号で重なりを除く）。
 */
class RoadFileBuilder(private val region: String, private val osmTimestamp: Long, private val tolerance: Double = 2.0) {
    private val tiles = HashMap<Long, ByteArrayOutputStream>()
    private val tileCounts = HashMap<Long, Int>()
    var edgeCount = 0
        private set
    var pointCount = 0L
        private set

    private fun key(row: Int, col: Int) = (row.toLong() shl 32) or (col.toLong() and 0xffffffffL)

    /** 道の [from]〜[to] の点の区間を 1 本の辺として足す。[fromJunction]・[toJunction] は両端の交差点の番号。 */
    fun addEdge(flags: Int, fromJunction: Int, toJunction: Int, lats: IntArray, lons: IntArray, from: Int, to: Int) {
        val keep = simplify(lats, lons, from, to, tolerance)
        val id = edgeCount++
        pointCount += keep.size
        val cells = HashSet<Long>()
        for (i in 0 until keep.size - 1) {
            val a = keep[i]
            val b = keep[i + 1]
            val r0 = Math.floorDiv(minOf(lats[a], lats[b]), Format.CELL)
            val r1 = Math.floorDiv(maxOf(lats[a], lats[b]), Format.CELL)
            val c0 = Math.floorDiv(minOf(lons[a], lons[b]), Format.CELL)
            val c1 = Math.floorDiv(maxOf(lons[a], lons[b]), Format.CELL)
            for (r in r0..r1) for (c in c0..c1) cells += key(r, c)
        }
        if (keep.size == 1) cells += key(Math.floorDiv(lats[keep[0]], Format.CELL), Math.floorDiv(lons[keep[0]], Format.CELL))
        for (cell in cells) {
            val row = (cell shr 32).toInt()
            val col = cell.toInt()
            val out = tiles.getOrPut(cell) { ByteArrayOutputStream() }
            tileCounts[cell] = (tileCounts[cell] ?: 0) + 1
            out.writeVarint(id)
            out.write(flags)
            out.writeVarint(fromJunction)
            out.writeVarint(toJunction)
            out.writeVarint(keep.size)
            var pLat = row * Format.CELL
            var pLon = col * Format.CELL
            for (i in keep) {
                out.writeSigned(lats[i] - pLat)
                out.writeSigned(lons[i] - pLon)
                pLat = lats[i]
                pLon = lons[i]
            }
        }
    }

    /** .crr を書く。書いたバイト数を返す。 */
    fun write(file: File): Long {
        file.outputStream().buffered().use { write(it) }
        return file.length()
    }

    fun write(out: OutputStream) {
        val rows = tiles.keys.map { (it shr 32).toInt() }
        val cols = tiles.keys.map { it.toInt() }
        val originRow = rows.minOrNull() ?: 0
        val originCol = cols.minOrNull() ?: 0
        val nRows = if (rows.isEmpty()) 0 else rows.max() - originRow + 1
        val nCols = if (cols.isEmpty()) 0 else cols.max() - originCol + 1
        require(nRows <= 0xffff && nCols <= 0xffff)
        val header = ByteArrayOutputStream()
        header.write(Format.MAGIC)
        header.writeU16(Format.VERSION)
        header.writeU16(0)
        header.writeI64(osmTimestamp)
        val name = region.toByteArray(Charsets.UTF_8)
        header.writeU16(name.size)
        header.write(name)
        header.writeI32(Format.CELL)
        header.writeI32(originRow)
        header.writeI32(originCol)
        header.writeU16(nRows)
        header.writeU16(nCols)
        header.writeI32(edgeCount)
        // マスごとの位置（データの部分の先頭から）。最後に終わりの位置を足す
        val blobs = ArrayList<ByteArray>(nRows * nCols)
        var offset = 0L
        val offsets = LongArray(nRows * nCols + 1)
        for (r in 0 until nRows) for (c in 0 until nCols) {
            val cell = key(originRow + r, originCol + c)
            val body = tiles[cell]
            val blob = if (body == null) ByteArray(0) else ByteArrayOutputStream().also {
                it.writeVarint(tileCounts[cell]!!)
                body.writeTo(it)
            }.toByteArray()
            offsets[r * nCols + c] = offset
            blobs += blob
            offset += blob.size
        }
        offsets[nRows * nCols] = offset
        require(offset <= 0xffffffffL)
        for (o in offsets) header.writeI32(o.toInt())
        header.writeTo(out)
        for (b in blobs) out.write(b)
    }
}

/** 読んだ辺。座標は 100 万分の 1 度。 */
class RoadEdge(val id: Int, val flags: Int, val from: Int, val to: Int, val lats: IntArray, val lons: IntArray) {
    val forward get() = flags and Format.FLAG_FORWARD != 0
    val backward get() = flags and Format.FLAG_BACKWARD != 0
    val tunnel get() = flags and Format.FLAG_TUNNEL != 0
    val roadClass get() = Format.CLASSES[flags and 7]

    val length: Double by lazy { (1 until lats.size).sumOf { distanceMeters(lats[it - 1], lons[it - 1], lats[it], lons[it]) } }
}

/** .crr を読む（試し・テスト用。アプリは shared に同じものを持つ）。 */
class RoadFileReader(private val bytes: ByteArray) {
    val version: Int
    val osmTimestamp: Long
    val region: String
    val cell: Int
    val originRow: Int
    val originCol: Int
    val rows: Int
    val cols: Int
    val edgeCount: Int
    private val offsets: IntArray
    private val dataStart: Int

    init {
        val r = ByteReader(bytes)
        require(r.bytes(4).contentEquals(Format.MAGIC)) { "not a road file" }
        version = r.u16()
        require(version == Format.VERSION) { "unsupported version $version" }
        r.u16()
        osmTimestamp = r.i64()
        region = String(r.bytes(r.u16()), Charsets.UTF_8)
        cell = r.i32()
        originRow = r.i32()
        originCol = r.i32()
        rows = r.u16()
        cols = r.u16()
        edgeCount = r.i32()
        offsets = IntArray(rows * cols + 1) { r.i32() }
        dataStart = r.pos
    }

    /** 範囲（100 万分の 1 度）にかかるマスの辺（重なりを除く）。 */
    fun edgesIn(minLat: Int, minLon: Int, maxLat: Int, maxLon: Int): List<RoadEdge> {
        val seen = HashSet<Int>()
        val result = ArrayList<RoadEdge>()
        val r0 = maxOf(Math.floorDiv(minLat, cell) - originRow, 0)
        val r1 = minOf(Math.floorDiv(maxLat, cell) - originRow, rows - 1)
        val c0 = maxOf(Math.floorDiv(minLon, cell) - originCol, 0)
        val c1 = minOf(Math.floorDiv(maxLon, cell) - originCol, cols - 1)
        for (r in r0..r1) for (c in c0..c1) {
            val i = r * cols + c
            if (offsets[i] == offsets[i + 1]) continue
            val reader = ByteReader(bytes, dataStart + offsets[i])
            repeat(reader.varint().toInt()) {
                val id = reader.varint().toInt()
                val flags = reader.u8()
                val from = reader.varint().toInt()
                val to = reader.varint().toInt()
                val n = reader.varint().toInt()
                val lats = IntArray(n)
                val lons = IntArray(n)
                var pLat = (originRow + r) * cell
                var pLon = (originCol + c) * cell
                for (k in 0 until n) {
                    pLat += reader.signed()
                    pLon += reader.signed()
                    lats[k] = pLat
                    lons[k] = pLon
                }
                if (seen.add(id)) result += RoadEdge(id, flags, from, to, lats, lons)
            }
        }
        return result
    }
}
