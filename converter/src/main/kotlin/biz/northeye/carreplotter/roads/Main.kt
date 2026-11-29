package biz.northeye.carreplotter.roads

import java.io.File
import java.util.zip.GZIPOutputStream
import kotlin.system.exitProcess
import kotlin.system.measureTimeMillis

/**
 * 使い方：
 * - convert <入力 .osm.pbf> <地域の名前> <出力 .crr> [作業フォルダー] [--timestamp=<ISO 8601>]：.crr と .crr.gz を作る
 * - route <.crr> <緯度> <経度> <緯度> <経度>：2 点の間の道順の長さ（試し）
 * - meta <.crr>：配布の一覧（manifest.json）に載せる中身を JSON で出す
 */
fun main(args: Array<String>) {
    when (args.firstOrNull()) {
        "convert" -> {
            val timestamp = args.firstOrNull { it.startsWith("--timestamp=") }
                ?.let { java.time.Instant.parse(it.substringAfter("=")).toEpochMilli() }
            val rest = args.filterNot { it.startsWith("--") }
            if (rest.size < 4) usage()
            val output = File(rest[3])
            val work = File(rest.getOrElse(4) { "work" })
            val ms = measureTimeMillis { Converter().convert(File(rest[1]), rest[2], output, work, timestamp) }
            val gz = File(output.path + ".gz")
            GZIPOutputStream(gz.outputStream().buffered()).use { out -> output.inputStream().use { it.copyTo(out) } }
            println("time=${ms / 1000}s crr=${output.length() / 1_000_000.0}MB gz=${gz.length() / 1_000_000.0}MB")
        }
        "route" -> {
            if (args.size < 6) usage()
            val reader = RoadFileReader(File(args[1]).readBytes())
            val (a, b, c, d) = args.drop(2).map { Math.round(it.toDouble() * 1e6).toInt() }
            val m = 300_000 / 10 // 0.03 度
            val edges = reader.edgesIn(minOf(a, c) - m, minOf(b, d) - m, maxOf(a, c) + m, maxOf(b, d) + m)
            val length = GapRouter(edges).route(a, b, c, d)
            println("edges=${edges.size} straight=${"%.0f".format(distanceMeters(a, b, c, d))}m route=${length?.let { "%.0f".format(it) } ?: "-"}m")
        }
        "meta" -> {
            if (args.size < 2) usage()
            println(metaJson(RoadFileReader(File(args[1]).readBytes())))
        }
        else -> usage()
    }
}

/** 地域の名前・データの日時・辺の数と、データのあるマスの範囲（度、南・西・北・東）。 */
internal fun metaJson(reader: RoadFileReader): String {
    fun deg(micro: Long) = "%.2f".format(java.util.Locale.ROOT, micro / 1e6)
    val cell = reader.cell.toLong()
    val south = reader.originRow * cell
    val west = reader.originCol * cell
    val bbox = listOf(south, west, south + reader.rows * cell, west + reader.cols * cell).joinToString(",") { deg(it) }
    return """{"region":"${reader.region}","formatVersion":${reader.version},"osmTimestamp":${reader.osmTimestamp},""" +
        """"edges":${reader.edgeCount},"bbox":[$bbox]}"""
}

private fun usage(): Nothing {
    System.err.println("usage: convert <input.osm.pbf> <region> <output.crr> [workdir] [--timestamp=ISO] | route <file.crr> <lat> <lon> <lat> <lon> | meta <file.crr>")
    exitProcess(2)
}
