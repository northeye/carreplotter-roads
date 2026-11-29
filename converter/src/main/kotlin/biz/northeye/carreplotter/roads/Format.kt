package biz.northeye.carreplotter.roads

/**
 * 道路のデータのファイル（.crr）の形式。説明は FORMAT.md。アプリ（CarReplotter の shared）の読み込みと揃える。
 *
 * - 数値はリトルエンディアン。可変長整数は 7 ビットずつ（下位から、続きがあれば最上位ビットを立てる）。符号付きは zigzag。
 * - 座標は 100 万分の 1 度の整数（緯度・経度）。
 */
object Format {
    val MAGIC = byteArrayOf('C'.code.toByte(), 'R'.code.toByte(), 'R'.code.toByte(), 'D'.code.toByte())
    const val VERSION = 1

    /** マスの大きさ（100 万分の 1 度）。0.25 度。 */
    const val CELL = 250_000

    /** 道路の種類（フラグの下位 3 ビット）。 */
    val CLASSES = listOf("motorway", "trunk", "primary", "secondary", "tertiary")

    const val FLAG_LINK = 1 shl 3
    const val FLAG_FORWARD = 1 shl 4
    const val FLAG_BACKWARD = 1 shl 5
    const val FLAG_TUNNEL = 1 shl 6

    /** 抜き出す道路（osmium tags-filter の highway の値）。 */
    val HIGHWAYS = CLASSES.flatMap { listOf(it, "${it}_link") }
}
