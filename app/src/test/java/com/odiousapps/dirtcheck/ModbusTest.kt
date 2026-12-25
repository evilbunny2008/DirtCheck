package com.odiousapps.dirtcheck

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class ModbusTest {

    private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

    @Test
    fun requestMatchesKnownFrame() {
        // Classic soil probe request: address 1, read 7 registers from 0 -> 01 03 00 00 00 07 04 08
        assertArrayEquals(bytes(0x01, 0x03, 0x00, 0x00, 0x00, 0x07, 0x04, 0x08), Modbus.buildReadRequest(1, 3, 0, 7))
    }

    @Test
    fun parsesReplyWithCrc() {
        val body = bytes(0x01, 0x03, 0x04, 0x01, 0x2C, 0x00, 0x41)  // 300, 65
        val crc = Modbus.crc16(body)
        val reply = body + bytes(crc and 0xFF, crc shr 8)
        assertArrayEquals(intArrayOf(300, 65), Modbus.parseReadReply(reply, 1, 3, 2))
    }

    @Test(expected = Modbus.ModbusException::class)
    fun rejectsBadCrc() {
        Modbus.parseReadReply(bytes(0x01, 0x03, 0x02, 0x00, 0x10, 0x00, 0x00), 1, 3, 1)
    }

    @Test
    fun decodesSignedAndCalibrated() {
        val temp = Channel("t", "T", "°C", 1, 0.1, signed = true)
        assertEquals(-2.5, temp.decode(0xFFE7), 1e-9)
        val ph = Channel("ph", "pH", "", 3, 0.1, calMultiplier = 1.0, offset = -0.2)
        assertEquals(6.3, ph.decode(65), 1e-9)
    }

    @Test
    fun plansBlocks() {
        assertEquals(listOf(Block(0, 8)), planBlocks(listOf(0, 1, 2, 3, 4, 5, 6, 7)))
        assertEquals(listOf(Block(0x06, 1), Block(0x12, 4), Block(0x1E, 3)), planBlocks(listOf(0x12, 0x13, 0x15, 0x06, 0x1E, 0x1F, 0x20)))
    }

    @Test
    fun checksTargets() {
        assertEquals(Status.LOW, Target(30.0, 60.0).check(20.0))
        assertEquals(Status.OK, Target(30.0, 60.0).check(45.0))
        assertEquals(Status.HIGH, Target(null, 7.0).check(7.5))
        assertEquals(Status.NO_TARGET, (null as Target?).check(1.0))
    }
}

class NaturalSortTest {
    @Test
    fun sortsNaturally() {
        val input = listOf("tomato (2)", "Bed 10", "Acid lovers", "bed 2", "Tomato", "Beetroot", "Bed 1", "capsicum")
        assertEquals(
            listOf("Acid lovers", "Bed 1", "bed 2", "Bed 10", "Beetroot", "capsicum", "Tomato", "tomato (2)"),
            input.sortedWith(::naturalCompare)
        )
    }
}
