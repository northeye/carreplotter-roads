package biz.northeye.carreplotter.roads

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** 2 点間の距離 [m]（100 万分の 1 度の整数）。 */
fun distanceMeters(lat1: Int, lon1: Int, lat2: Int, lon2: Int): Double {
    val r = 6_371_000.0
    val p1 = Math.toRadians(lat1 / 1e6)
    val p2 = Math.toRadians(lat2 / 1e6)
    val dp = p2 - p1
    val dl = Math.toRadians((lon2 - lon1) / 1e6)
    val a = sin(dp / 2) * sin(dp / 2) + cos(p1) * cos(p2) * sin(dl / 2) * sin(dl / 2)
    return 2 * r * asin(sqrt(a))
}

/**
 * 線を間引く（Douglas–Peucker、許す外れ [tolerance] m）。端は残す。残す点の添字を返す。
 * 平面に近似する（短い区間なので緯度で経度を縮めるだけ）。
 */
fun simplify(lats: IntArray, lons: IntArray, from: Int, to: Int, tolerance: Double): IntArray {
    if (to - from < 2) return IntArray(to - from + 1) { from + it }
    val keep = BooleanArray(to - from + 1)
    keep[0] = true
    keep[to - from] = true
    val k = cos(Math.toRadians(lats[from] / 1e6)) // 経度 1 度の長さの比
    val m = 111_320.0 / 1e6 // 100 万分の 1 度あたりの m
    val stack = ArrayDeque<Pair<Int, Int>>()
    stack.addLast(from to to)
    while (stack.isNotEmpty()) {
        val (a, b) = stack.removeLast()
        if (b - a < 2) continue
        val ax = lons[a] * k * m
        val ay = lats[a] * m
        val bx = lons[b] * k * m
        val by = lats[b] * m
        val dx = bx - ax
        val dy = by - ay
        val len2 = dx * dx + dy * dy
        var worst = -1
        var worstD = tolerance
        for (i in a + 1 until b) {
            val px = lons[i] * k * m - ax
            val py = lats[i] * m - ay
            val d = if (len2 == 0.0) sqrt(px * px + py * py) else {
                val t = ((px * dx + py * dy) / len2).coerceIn(0.0, 1.0)
                val ex = px - t * dx
                val ey = py - t * dy
                sqrt(ex * ex + ey * ey)
            }
            if (d > worstD) {
                worstD = d
                worst = i
            }
        }
        if (worst >= 0) {
            keep[worst - from] = true
            stack.addLast(a to worst)
            stack.addLast(worst to b)
        }
    }
    return keep.indices.filter { keep[it] }.map { it + from }.toIntArray()
}
