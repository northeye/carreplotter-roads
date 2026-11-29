package biz.northeye.carreplotter.roads

/** osmium の OPL 形式（add-locations-to-ways で点の座標付き）の道 1 本。 */
class OplWay(
    val tags: Map<String, String>,
    val nodes: LongArray,
    /** 100 万分の 1 度。座標のない点は除いてある。 */
    val lats: IntArray,
    val lons: IntArray,
)

/** 使うタグだけを読む（名前などは読まない）。 */
private val WANTED_TAGS = setOf("highway", "oneway", "junction", "tunnel")

/** OPL の 1 行を読む。道でなければ null。 */
fun parseOplWay(line: String): OplWay? {
    if (!line.startsWith("w")) return null
    val tagStart = line.indexOf(" T")
    val nodeStart = line.indexOf(" N")
    if (tagStart < 0 || nodeStart < 0) return null
    val tags = HashMap<String, String>(4)
    for (kv in line.substring(tagStart + 2, nodeStart).split(',')) {
        val eq = kv.indexOf('=')
        if (eq <= 0) continue
        val key = kv.substring(0, eq)
        if (key in WANTED_TAGS) tags[key] = unescape(kv.substring(eq + 1))
    }
    val refs = line.substring(nodeStart + 2).trim().split(',').filter { it.isNotEmpty() }
    val nodes = LongArray(refs.size)
    val lats = IntArray(refs.size)
    val lons = IntArray(refs.size)
    var n = 0
    for (ref in refs) {
        // n123x139.7578349y35.6438235（座標がなければ n123 だけ）
        val x = ref.indexOf('x')
        val y = ref.indexOf('y')
        if (x < 0 || y < 0) continue
        nodes[n] = ref.substring(1, x).toLong()
        lons[n] = Math.round(ref.substring(x + 1, y).toDouble() * 1e6).toInt()
        lats[n] = Math.round(ref.substring(y + 1).toDouble() * 1e6).toInt()
        n++
    }
    return OplWay(tags, nodes.copyOf(n), lats.copyOf(n), lons.copyOf(n))
}

/** OPL の %xxxx% の書き換えを戻す。 */
private fun unescape(s: String): String {
    if ('%' !in s) return s
    val out = StringBuilder()
    var i = 0
    while (i < s.length) {
        val c = s[i]
        if (c == '%') {
            val end = s.indexOf('%', i + 1)
            if (end > i) {
                out.appendCodePoint(s.substring(i + 1, end).toInt(16))
                i = end + 1
                continue
            }
        }
        out.append(c)
        i++
    }
    return out.toString()
}

/** 道路の種類・向き・トンネルのフラグ。対象外の道路なら null。 */
fun wayFlags(tags: Map<String, String>): Int? {
    val highway = tags["highway"] ?: return null
    val link = highway.endsWith("_link")
    val cls = Format.CLASSES.indexOf(highway.removeSuffix("_link"))
    if (cls < 0) return null
    val oneway = tags["oneway"]
    val roundabout = tags["junction"] in setOf("roundabout", "circular")
    // motorway と motorway_link は、書いていなければ一方通行
    val impliedOneway = highway == "motorway" || highway == "motorway_link" || roundabout
    val (forward, backward) = when (oneway) {
        "yes", "true", "1" -> true to false
        "-1", "reverse" -> false to true
        "no", "false", "0" -> true to true
        "reversible", "alternating" -> true to true
        else -> if (impliedOneway) true to false else true to true
    }
    var flags = cls
    if (link) flags = flags or Format.FLAG_LINK
    if (forward) flags = flags or Format.FLAG_FORWARD
    if (backward) flags = flags or Format.FLAG_BACKWARD
    if (tags["tunnel"].let { it != null && it != "no" }) flags = flags or Format.FLAG_TUNNEL
    return flags
}
