package biz.northeye.carreplotter.roads

import java.io.ByteArrayOutputStream

fun ByteArrayOutputStream.writeVarint(value: Long) {
    var v = value
    while (v and 0x7fL.inv() != 0L) {
        write(((v and 0x7f) or 0x80).toInt())
        v = v ushr 7
    }
    write(v.toInt())
}

fun ByteArrayOutputStream.writeVarint(value: Int) = writeVarint(value.toLong() and 0xffffffffL)

fun ByteArrayOutputStream.writeSigned(value: Int) = writeVarint(((value shl 1) xor (value shr 31)).toLong() and 0xffffffffL)

fun ByteArrayOutputStream.writeU16(value: Int) {
    write(value and 0xff)
    write((value ushr 8) and 0xff)
}

fun ByteArrayOutputStream.writeI32(value: Int) {
    for (i in 0 until 4) write((value ushr (8 * i)) and 0xff)
}

fun ByteArrayOutputStream.writeI64(value: Long) {
    for (i in 0 until 8) write(((value ushr (8 * i)) and 0xff).toInt())
}

/** バイト列を前から読む。 */
class ByteReader(private val bytes: ByteArray, var pos: Int = 0) {
    fun u8(): Int = bytes[pos++].toInt() and 0xff

    fun u16(): Int = u8() or (u8() shl 8)

    fun i32(): Int = u8() or (u8() shl 8) or (u8() shl 16) or (u8() shl 24)

    fun i64(): Long {
        var v = 0L
        for (i in 0 until 8) v = v or (u8().toLong() shl (8 * i))
        return v
    }

    fun varint(): Long {
        var shift = 0
        var result = 0L
        while (true) {
            val b = u8()
            result = result or ((b and 0x7f).toLong() shl shift)
            if (b and 0x80 == 0) return result
            shift += 7
        }
    }

    fun signed(): Int {
        val v = varint().toInt()
        return (v ushr 1) xor -(v and 1)
    }

    fun bytes(n: Int): ByteArray = bytes.copyOfRange(pos, pos + n).also { pos += n }
}
