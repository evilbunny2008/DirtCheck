package com.odiousapps.dirtcheck

/**
 * Minimal Modbus RTU helpers for "Read Holding Registers" (0x03) and
 * "Read Input Registers" (0x04), which is all these soil probes speak.
 */
object Modbus {

    class ModbusException(message: String) : Exception(message)

    fun crc16(data: ByteArray, length: Int = data.size): Int {
        var crc = 0xFFFF
        for (i in 0 until length) {
            crc = crc xor (data[i].toInt() and 0xFF)
            repeat(8) {
                crc = if (crc and 1 != 0) (crc ushr 1) xor 0xA001 else crc ushr 1
            }
        }
        return crc
    }

    fun buildReadRequest(slave: Int, function: Int, start: Int, count: Int): ByteArray {
        val frame = byteArrayOf(
            slave.toByte(),
            function.toByte(),
            (start shr 8).toByte(), start.toByte(),
            (count shr 8).toByte(), count.toByte(),
            0, 0
        )
        val crc = crc16(frame, 6)
        frame[6] = (crc and 0xFF).toByte()        // CRC is sent low byte first
        frame[7] = (crc shr 8 and 0xFF).toByte()
        return frame
    }

    /** Number of bytes a complete normal reply should have. */
    fun expectedReplyLength(count: Int) = 5 + count * 2

    /**
     * Parses a reply and returns the raw unsigned 16-bit register values.
     * Throws [ModbusException] on a bad CRC, an exception reply or a short frame.
     */
    fun parseReadReply(reply: ByteArray, slave: Int, function: Int, count: Int): IntArray {
        if (reply.size >= 5 && (reply[1].toInt() and 0xFF) == (function or 0x80)) {
            val code = reply[2].toInt() and 0xFF
            throw ModbusException("Probe returned Modbus error code $code (${exceptionName(code)})")
        }
        val need = expectedReplyLength(count)
        if (reply.size < need) throw ModbusException("Short reply: ${reply.size} of $need bytes")
        val crc = crc16(reply, need - 2)
        val got = (reply[need - 2].toInt() and 0xFF) or ((reply[need - 1].toInt() and 0xFF) shl 8)
        if (crc != got) throw ModbusException("CRC mismatch (noise, wrong baud rate or wiring?)")
        if ((reply[0].toInt() and 0xFF) != slave) throw ModbusException("Reply from wrong address ${reply[0].toInt() and 0xFF}")
        if ((reply[1].toInt() and 0xFF) != function) throw ModbusException("Unexpected function code")
        if ((reply[2].toInt() and 0xFF) != count * 2) throw ModbusException("Unexpected byte count")
        return IntArray(count) { i ->
            ((reply[3 + i * 2].toInt() and 0xFF) shl 8) or (reply[4 + i * 2].toInt() and 0xFF)
        }
    }

    private fun exceptionName(code: Int) = when (code) {
        1 -> "illegal function"
        2 -> "illegal register address"
        3 -> "illegal value"
        4 -> "device failure"
        else -> "unknown"
    }
}
