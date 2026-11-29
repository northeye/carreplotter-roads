package biz.northeye.carreplotter.roads

/** OSM の点の番号（Long）から Int への表（開番地法。数千万件を少ないメモリで持つ）。 */
class LongIntMap(initialCapacity: Int = 1 shl 20) {
    private var keys = LongArray(capacityFor(initialCapacity))
    private var values = IntArray(keys.size)
    private var used = BooleanArray(keys.size)
    var size = 0
        private set

    private fun capacityFor(n: Int): Int {
        var c = 16
        while (c < n * 2) c = c shl 1
        return c
    }

    private fun slot(key: Long, mask: Int): Int {
        var h = key * -0x61c8864680b583ebL
        h = h xor (h ushr 29)
        return h.toInt() and mask
    }

    private fun find(key: Long): Int {
        val mask = keys.size - 1
        var i = slot(key, mask)
        while (used[i] && keys[i] != key) i = (i + 1) and mask
        return i
    }

    operator fun get(key: Long): Int? {
        val i = find(key)
        return if (used[i]) values[i] else null
    }

    fun getOrDefault(key: Long, default: Int): Int {
        val i = find(key)
        return if (used[i]) values[i] else default
    }

    operator fun set(key: Long, value: Int) {
        if ((size + 1) * 2 > keys.size) grow()
        val i = find(key)
        if (!used[i]) {
            used[i] = true
            keys[i] = key
            size++
        }
        values[i] = value
    }

    private fun grow() {
        val oldKeys = keys
        val oldValues = values
        val oldUsed = used
        keys = LongArray(oldKeys.size * 2)
        values = IntArray(keys.size)
        used = BooleanArray(keys.size)
        size = 0
        for (i in oldKeys.indices) if (oldUsed[i]) set(oldKeys[i], oldValues[i])
    }
}
