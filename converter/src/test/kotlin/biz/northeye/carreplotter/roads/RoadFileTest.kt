package biz.northeye.carreplotter.roads

import java.io.ByteArrayOutputStream
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RoadFileTest {
    private fun build(block: RoadFileBuilder.() -> Unit): RoadFileReader {
        val out = ByteArrayOutputStream()
        RoadFileBuilder("test", 1_700_000_000_000).apply(block).write(out)
        return RoadFileReader(out.toByteArray())
    }

    @Test
    fun 書いた辺を読み戻せる_マスをまたぐ辺は重ねて返さない() {
        val forward = Format.FLAG_FORWARD
        val reader = build {
            // 0.25 度のマスの境目（緯度 35.25）をまたぐ辺
            addEdge(1 or forward, 0, 1, intArrayOf(35_240_000, 35_260_000), intArrayOf(139_700_000, 139_700_000), 0, 1)
            addEdge(4 or forward or Format.FLAG_BACKWARD or Format.FLAG_TUNNEL, 1, 2, intArrayOf(35_260_000, 35_270_000), intArrayOf(139_700_000, 139_710_000), 0, 1)
        }
        assertEquals("test", reader.region)
        assertEquals(1_700_000_000_000, reader.osmTimestamp)
        assertEquals(2, reader.edgeCount)
        val edges = reader.edgesIn(35_000_000, 139_000_000, 36_000_000, 140_000_000).sortedBy { it.id }
        assertEquals(listOf(0, 1), edges.map { it.id })
        assertEquals("trunk", edges[0].roadClass)
        assertContentEquals(intArrayOf(35_240_000, 35_260_000), edges[0].lats)
        assertTrue(edges[1].tunnel && edges[1].backward)
        // 範囲の外のマスは読まない
        assertEquals(emptyList(), reader.edgesIn(36_500_000, 139_000_000, 37_000_000, 140_000_000))
    }

    @Test
    fun 線は2mより外れた点だけを残す() {
        val lats = intArrayOf(35_000_000, 35_000_500, 35_001_000, 35_001_500)
        // 3 点目は端どうしの直線から約 11 m 外れる。2 点目は 1 点目と 3 点目の直線から約 1 m
        val lons = intArrayOf(139_000_000, 139_000_070, 139_000_120, 139_000_000)
        assertContentEquals(intArrayOf(0, 2, 3), simplify(lats, lons, 0, 3, 2.0))
    }

    @Test
    fun 一方通行と道路の種類を読む() {
        assertEquals(Format.FLAG_FORWARD, wayFlags(mapOf("highway" to "motorway")))
        assertEquals(Format.FLAG_FORWARD or Format.FLAG_BACKWARD, wayFlags(mapOf("highway" to "motorway", "oneway" to "no")))
        assertEquals(2 or Format.FLAG_BACKWARD, wayFlags(mapOf("highway" to "primary", "oneway" to "-1")))
        assertEquals(4 or Format.FLAG_LINK or Format.FLAG_FORWARD, wayFlags(mapOf("highway" to "tertiary_link", "junction" to "roundabout")))
        assertEquals(1 or Format.FLAG_FORWARD or Format.FLAG_BACKWARD or Format.FLAG_TUNNEL, wayFlags(mapOf("highway" to "trunk", "tunnel" to "yes")))
        assertNull(wayFlags(mapOf("highway" to "residential")))
    }

    @Test
    fun OPLの道を読む() {
        val way = parseOplWay("w1 v1 dV c0 t2024-01-01T00:00:00Z i0 u Thighway=motorway,name=%9996%,oneway=yes Nn10x139.7y35.6,n11,n12x139.71y35.61")
        assertNotNull(way)
        assertEquals(mapOf("highway" to "motorway", "oneway" to "yes"), way.tags)
        assertContentEquals(longArrayOf(10, 12), way.nodes)
        assertContentEquals(intArrayOf(35_600_000, 35_610_000), way.lats)
    }

    @Test
    fun 道順は一方通行を守り_辺の途中から探す() {
        // 東西の直線（一方通行で東向き：0→1→2）と、迂回する両方向の道（0→3→2）
        val f = Format.FLAG_FORWARD
        val both = f or Format.FLAG_BACKWARD
        val reader = build {
            addEdge(0 or f, 0, 1, intArrayOf(35_000_000, 35_000_000), intArrayOf(139_000_000, 139_010_000), 0, 1)
            addEdge(0 or f, 1, 2, intArrayOf(35_000_000, 35_000_000), intArrayOf(139_010_000, 139_020_000), 0, 1)
            addEdge(2 or both, 0, 3, intArrayOf(35_000_000, 35_010_000), intArrayOf(139_000_000, 139_010_000), 0, 1)
            addEdge(2 or both, 3, 2, intArrayOf(35_010_000, 35_000_000), intArrayOf(139_010_000, 139_020_000), 0, 1)
        }
        val router = GapRouter(reader.edgesIn(34_900_000, 138_900_000, 35_100_000, 139_100_000))
        // 東向きは直線（約 1.8 km：西端から 0.1 度…のうち 0.002 度入ったところから東端の手前まで）
        val east = router.route(35_000_000, 139_002_000, 35_000_000, 139_018_000)!!
        assertEquals(distanceMeters(35_000_000, 139_002_000, 35_000_000, 139_018_000), east, 1.0)
        // 西向きは一方通行を通れないので迂回する
        val west = router.route(35_000_000, 139_018_000, 35_000_000, 139_002_000)!!
        assertTrue(west > east * 1.3)
        // 道から遠い点は探さない
        assertNull(router.route(35_050_000, 139_002_000, 35_000_000, 139_018_000))
    }

    @Test
    fun 一覧に載せる中身はデータのあるマスの範囲を持つ() {
        val reader = build {
            addEdge(0 or Format.FLAG_FORWARD, 0, 1, intArrayOf(35_240_000, 35_260_000), intArrayOf(139_700_000, 139_800_000), 0, 1)
        }
        assertEquals(
            """{"region":"test","formatVersion":1,"osmTimestamp":1700000000000,"edges":1,"bbox":[35.00,139.50,35.50,140.00]}""",
            metaJson(reader),
        )
    }
}
