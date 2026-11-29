package biz.northeye.carreplotter.roads

import java.util.PriorityQueue

/**
 * 2 点（GPS の欠けた区間の前後）の間の、道路に沿った最短の道順の長さ（試し用。アプリは shared に作る）。
 * 両端は [snapRadius] m 以内の辺の上に置き（辺の途中でもよい）、一方通行を守る。
 */
class GapRouter(private val edges: List<RoadEdge>, private val snapRadius: Double = 80.0) {
    private class Arc(val to: Int, val cost: Double)

    private val adjacency = HashMap<Int, MutableList<Arc>>()

    init {
        for (e in edges) {
            if (e.forward) adjacency.getOrPut(e.from) { mutableListOf() } += Arc(e.to, e.length)
            if (e.backward) adjacency.getOrPut(e.to) { mutableListOf() } += Arc(e.from, e.length)
        }
    }

    /** 辺の上で点にいちばん近い位置：辺の始まりからの距離と、点からの距離。 */
    private fun project(e: RoadEdge, lat: Int, lon: Int): Pair<Double, Double> {
        var best = Double.MAX_VALUE
        var along = 0.0
        var acc = 0.0
        val k = Math.cos(Math.toRadians(lat / 1e6))
        for (i in 1 until e.lats.size) {
            val ax = (e.lons[i - 1] - lon) * k
            val ay = (e.lats[i - 1] - lat).toDouble()
            val bx = (e.lons[i] - lon) * k
            val by = (e.lats[i] - lat).toDouble()
            val dx = bx - ax
            val dy = by - ay
            val len2 = dx * dx + dy * dy
            val t = if (len2 == 0.0) 0.0 else (-(ax * dx + ay * dy) / len2).coerceIn(0.0, 1.0)
            val ex = ax + t * dx
            val ey = ay + t * dy
            val d = Math.sqrt(ex * ex + ey * ey) * 0.11132
            val seg = distanceMeters(e.lats[i - 1], e.lons[i - 1], e.lats[i], e.lons[i])
            if (d < best) {
                best = d
                along = acc + t * seg
            }
            acc += seg
        }
        return along to best
    }

    /** 道順の長さ [m]。見つからなければ null。[limit] m より長い道順は探さない。 */
    fun route(fromLat: Int, fromLon: Int, toLat: Int, toLon: Int, limit: Double = Double.MAX_VALUE): Double? {
        val dist = HashMap<Int, Double>()
        val queue = PriorityQueue<Pair<Double, Int>>(compareBy { it.first })
        val targets = HashMap<Int, Double>()
        for (e in edges) {
            val (along, d) = project(e, fromLat, fromLon)
            if (d <= snapRadius) {
                if (e.forward) relax(dist, queue, e.to, d + e.length - along)
                if (e.backward) relax(dist, queue, e.from, d + along)
            }
            val (along2, d2) = project(e, toLat, toLon)
            if (d2 <= snapRadius) {
                if (e.forward) targets.merge(e.from, d2 + along2, ::minOf)
                if (e.backward) targets.merge(e.to, d2 + e.length - along2, ::minOf)
            }
        }
        var best: Double? = null
        while (queue.isNotEmpty()) {
            val (d, n) = queue.poll()
            if (d > (dist[n] ?: Double.MAX_VALUE) || d > limit) continue
            if (best != null && d >= best) break
            targets[n]?.let { t -> if (best == null || d + t < best!!) best = d + t }
            for (arc in adjacency[n].orEmpty()) relax(dist, queue, arc.to, d + arc.cost)
        }
        return best
    }

    private fun relax(dist: HashMap<Int, Double>, queue: PriorityQueue<Pair<Double, Int>>, node: Int, d: Double) {
        if (d < (dist[node] ?: Double.MAX_VALUE)) {
            dist[node] = d
            queue += d to node
        }
    }
}
