package biz.northeye.carreplotter.roads

import java.io.BufferedReader
import java.io.File

/**
 * OSM のデータ（.osm.pbf）から .crr を作る。osmium で道路を抜き出し、点の座標を道に付けた OPL を 2 回読む
 * （1 回目で交差点を決め、2 回目で辺を作る）。点の座標をメモリに持たないので、大きな地域でも収まる。
 */
class Converter(private val osmium: String = "osmium", private val log: (String) -> Unit = ::println) {
    /** [timestamp] を渡さなければ入力のヘッダーから読む（osmium extract で切り出したものには残らない）。 */
    fun convert(input: File, region: String, output: File, workDir: File, timestamp: Long? = null): Stats {
        workDir.mkdirs()
        val filtered = File(workDir, "$region-roads.osm.pbf")
        run(osmium, "tags-filter", "-O", input.path, "w/highway=" + Format.HIGHWAYS.joinToString(","), "-o", filtered.path)
        val time = timestamp ?: osmTimestamp(input)

        // 1 回目：点を使う道の数（道の端は交差点にするため 2 を足す）
        val uses = LongIntMap()
        var ways = 0
        readWays(filtered) { way ->
            if (wayFlags(way.tags) == null || way.nodes.size < 2) return@readWays
            ways++
            for (i in way.nodes.indices) {
                val add = if (i == 0 || i == way.nodes.size - 1) 2 else 1
                uses[way.nodes[i]] = uses.getOrDefault(way.nodes[i], 0) + add
            }
        }
        log("ways=$ways nodes=${uses.size}")

        // 2 回目：交差点で区切って辺にする
        val junctions = LongIntMap()
        fun junction(node: Long): Int = junctions[node] ?: junctions.size.also { junctions[node] = it }
        val builder = RoadFileBuilder(region, time)
        readWays(filtered) { way ->
            val flags = wayFlags(way.tags) ?: return@readWays
            if (way.nodes.size < 2) return@readWays
            var start = 0
            for (i in 1 until way.nodes.size) {
                if (i == way.nodes.size - 1 || uses.getOrDefault(way.nodes[i], 0) >= 2) {
                    builder.addEdge(flags, junction(way.nodes[start]), junction(way.nodes[i]), way.lats, way.lons, start, i)
                    start = i
                }
            }
        }
        val size = builder.write(output)
        val stats = Stats(ways, uses.size, junctions.size, builder.edgeCount, builder.pointCount, size)
        log(stats.toString())
        return stats
    }

    data class Stats(val ways: Int, val nodes: Int, val junctions: Int, val edges: Int, val points: Long, val bytes: Long)

    private fun readWays(file: File, block: (OplWay) -> Unit) {
        val process = ProcessBuilder(osmium, "add-locations-to-ways", file.path, "-f", "opl", "-o", "-")
            .redirectError(ProcessBuilder.Redirect.INHERIT).start()
        java.io.BufferedReader(java.io.InputStreamReader(process.inputStream, Charsets.UTF_8), 1 shl 20).use { reader: BufferedReader ->
            while (true) {
                val line = reader.readLine() ?: break
                parseOplWay(line)?.let(block)
            }
        }
        check(process.waitFor() == 0) { "osmium add-locations-to-ways failed" }
    }

    /** データの日時（ヘッダーの osmosis_replication_timestamp か timestamp）。なければ 0。 */
    private fun osmTimestamp(input: File): Long {
        for (key in listOf("header.option.osmosis_replication_timestamp", "header.option.timestamp")) {
            val text = runCatching { output(osmium, "fileinfo", "-g", key, input.path).trim() }.getOrNull()
            if (!text.isNullOrEmpty()) return runCatching { java.time.Instant.parse(text).toEpochMilli() }.getOrDefault(0)
        }
        return 0
    }

    private fun run(vararg command: String) {
        val p = ProcessBuilder(*command).inheritIO().start()
        check(p.waitFor() == 0) { "${command.joinToString(" ")} failed" }
    }

    private fun output(vararg command: String): String {
        val p = ProcessBuilder(*command).redirectError(ProcessBuilder.Redirect.DISCARD).start()
        val text = p.inputStream.bufferedReader().readText()
        check(p.waitFor() == 0)
        return text
    }
}
