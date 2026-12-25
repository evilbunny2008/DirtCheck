package com.odiousapps.dirtcheck

import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import com.hoho.android.usbserial.driver.UsbSerialDriver
import com.hoho.android.usbserial.driver.UsbSerialPort
import com.hoho.android.usbserial.driver.UsbSerialProber
import java.io.ByteArrayOutputStream
import java.io.IOException

/** A run of consecutive registers to fetch in one request. */
data class Block(val start: Int, val count: Int)

/**
 * Groups registers into as few requests as reasonable. Registers close
 * together are read in one go (a small gap is fetched and ignored).
 */
fun planBlocks(registers: Collection<Int>, maxGap: Int = 4, maxCount: Int = 32): List<Block> {
    val sorted = registers.distinct().sorted()
    if (sorted.isEmpty()) return emptyList()
    val blocks = mutableListOf<Block>()
    var start = sorted[0]
    var end = sorted[0]
    for (r in sorted.drop(1)) {
        if (r - end <= maxGap + 1 && r - start + 1 <= maxCount) {
            end = r
        } else {
            blocks += Block(start, end - start + 1)
            start = r; end = r
        }
    }
    blocks += Block(start, end - start + 1)
    return blocks
}

class Probe(private val usbManager: UsbManager) {

    private var port: UsbSerialPort? = null
    val isOpen get() = port != null

    fun findDrivers(): List<UsbSerialDriver> =
        UsbSerialProber.getDefaultProber().findAllDrivers(usbManager)

    fun driverFor(device: UsbDevice): UsbSerialDriver? =
        UsbSerialProber.getDefaultProber().probeDevice(device)

    fun open(driver: UsbSerialDriver, config: ProbeConfig) {
        close()
        val connection = usbManager.openDevice(driver.device)
            ?: throw IOException("Could not open USB device (permission not granted?)")
        val p = driver.ports[0]
        p.open(connection)
        try {
            p.setParameters(config.baudRate, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE)
            runCatching { p.dtr = true; p.rts = true }
        } catch (e: Exception) {
            runCatching { p.close() }
            throw e
        }
        port = p
    }

    /** Applies a changed baud rate to an already open port. */
    fun reconfigure(config: ProbeConfig) {
        port?.setParameters(config.baudRate, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE)
    }

    fun close() {
        runCatching { port?.close() }
        port = null
    }

    /** Reads every enabled channel. Blocking: call from a background thread. */
    fun read(config: ProbeConfig): Map<String, Double> {
        val p = port ?: throw IOException("Probe not connected")
        val wanted = config.channels.filter { it.enabled }
        val raw = mutableMapOf<Int, Int>()
        for (block in planBlocks(wanted.map { it.register })) {
            val values = transact(p, config, block)
            values.forEachIndexed { i, v -> raw[block.start + i] = v }
        }
        return wanted.associate { it.key to it.decode(raw.getValue(it.register)) }
    }

    /**
     * Tries the common baud rates and addresses until the probe answers.
     * Returns the (baud, address) that worked, or null. Blocking.
     */
    fun detect(config: ProbeConfig, onTry: (Int, Int) -> Unit = { _, _ -> }): Pair<Int, Int>? {
        val p = port ?: throw IOException("Probe not connected")
        val firstRegister = config.channels.filter { it.enabled }.minOfOrNull { it.register } ?: 0
        for (baud in listOf(4800, 9600, 2400, 19200)) {
            p.setParameters(baud, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE)
            for (address in listOf(1, 2, 3, 0xFF)) {
                onTry(baud, address)
                val trial = config.copy(baudRate = baud, slaveAddress = address, timeoutMs = 400)
                val ok = runCatching { transact(p, trial, Block(firstRegister, 1)) }.isSuccess
                if (ok) return baud to address
            }
        }
        p.setParameters(config.baudRate, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE)
        return null
    }

    private fun transact(p: UsbSerialPort, config: ProbeConfig, block: Block): IntArray {
        runCatching { p.purgeHwBuffers(true, true) }
        val request = Modbus.buildReadRequest(config.slaveAddress, config.function, block.start, block.count)
        p.write(request, config.timeoutMs)

        val need = Modbus.expectedReplyLength(block.count)
        val out = ByteArrayOutputStream()
        val buf = ByteArray(maxOf(64, p.readEndpoint?.maxPacketSize ?: 64))
        val deadline = System.currentTimeMillis() + config.timeoutMs
        while (out.size() < need) {
            val left = deadline - System.currentTimeMillis()
            if (left <= 0) break
            val n = p.read(buf, left.toInt().coerceAtLeast(50))
            if (n > 0) out.write(buf, 0, n)
            // An exception reply is only 5 bytes long.
            val bytes = out.toByteArray()
            if (bytes.size >= 5 && (bytes[1].toInt() and 0x80) != 0) break
        }
        val reply = out.toByteArray()
        if (reply.isEmpty()) {
            throw IOException(
                "No reply from probe. Check its power and A/B wiring, and that the " +
                    "address (${config.slaveAddress}) and baud rate (${config.baudRate}) match the probe."
            )
        }
        return Modbus.parseReadReply(reply, config.slaveAddress, config.function, block.count)
    }
}
