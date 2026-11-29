package biz.northeye.carreplotter.roads

import java.io.File
import java.util.zip.GZIPOutputStream
import kotlin.system.exitProcess
import kotlin.system.measureTimeMillis

/**
 * 使い方：
 * - convert <入力 .osm.pbf> <地域の名前> <出力 .crr> [作業フォルダー]：.crr と .crr.gz を作る
 * - route <.crr> <緯度> <経度> <緯度> <経度>：2 点の間の道順の長さ（試し）
 */
fun main(args: Array<String>) {
    when (args.firstOrNull()) {
        "convert" -> {
            if (args.size < 4) usage()
            val output = File(args[3])
            val work = File(args.getOrElse(4) { "work" })
            val ms = measureTimeMillis { Converter().convert(File(args[1]), args[2], output, work) }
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
        else -> usage()
    }
}

private fun usage(): Nothing {
    System.err.println("usage: convert <input.osm.pbf> <region> <output.crr> [workdir] | route <file.crr> <lat> <lon> <lat> <lon>")
    exitProcess(2)
}
