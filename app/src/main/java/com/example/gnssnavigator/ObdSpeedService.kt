package com.example.gnssnavigator

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import kotlinx.coroutines.*
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

class ObdSpeedService(
    private val onSpeed: (Double) -> Unit,
    private val onStatus: (String) -> Unit
) {
    companion object {
        val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    }

    private var job: Job? = null
    private var socket: BluetoothSocket? = null

    fun connect(device: BluetoothDevice) {
        job?.cancel()
        job = CoroutineScope(Dispatchers.IO).launch {
            try {
                socket = device.createRfcommSocketToServiceRecord(SPP_UUID)
                socket!!.connect()
                onStatus("OBD-II: подключён")
                val input = socket!!.inputStream
                val output = socket!!.outputStream

                command(output, input, "ATZ")
                command(output, input, "ATE0")
                command(output, input, "ATS0")
                command(output, input, "ATL0")

                while (isActive) {
                    val response = command(output, input, "010D")
                    val kmh = parseSpeed(response)
                    if (kmh != null) onSpeed(kmh / 3.6)
                    delay(250)
                }
            } catch (e: Exception) {
                onStatus("OBD-II: нет соединения")
            }
        }
    }

    private fun command(out: OutputStream, input: InputStream, cmd: String): String {
        out.write((cmd + "\r").toByteArray(Charsets.US_ASCII))
        out.flush()
        val end = System.currentTimeMillis() + 1200
        val buf = ByteArray(512)
        val all = StringBuilder()
        while (System.currentTimeMillis() < end) {
            if (input.available() > 0) {
                val n = input.read(buf)
                if (n > 0) {
                    all.append(String(buf, 0, n, Charsets.US_ASCII))
                    if (all.contains(">")) break
                }
            } else Thread.sleep(20)
        }
        return all.toString()
    }

    private fun parseSpeed(raw: String): Double? {
        val clean = raw.uppercase().replace("[^0-9A-F]".toRegex(), "")
        val idx = clean.indexOf("410D")
        if (idx < 0 || idx + 6 > clean.length) return null
        return clean.substring(idx + 4, idx + 6).toIntOrNull(16)?.toDouble()
    }

    fun close() {
        job?.cancel()
        try { socket?.close() } catch (_: Exception) {}
        socket = null
    }
}
