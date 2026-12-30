package com.example.obdtrip

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import kotlin.math.max

data class TripData(
    val rpm: Int = 0,
    val speedKmh: Int = 0,
    val instantLph: Double = 0.0,
    val instantL100km: Double = 0.0,
    val tripDistanceKm: Double = 0.0,
    val tripFuelLiters: Double = 0.0,
    val avgL100km: Double = 0.0,
    val status: String = "Відключено"
)

class ObdManager(
    private val context: Context,
    private val displacementL: Double = 2.0,
    private val fuelMult: Double = 1.0
) {
    private val sppUuid: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    private var socket: BluetoothSocket? = null
    private var input: InputStream? = null
    private var output: OutputStream? = null
    private var job: Job? = null

    private val _data = MutableStateFlow(TripData())
    val data: StateFlow<TripData> = _data

    private var distKm = 0.0
    private var fuelL = 0.0
    private var lastMs = 0L
    private var useMaf = true

    fun resetTrip() {
        distKm = 0.0
        fuelL = 0.0
        lastMs = System.currentTimeMillis()
        _data.value = _data.value.copy(tripDistanceKm = 0.0, tripFuelLiters = 0.0, avgL100km = 0.0)
    }

    @SuppressLint("MissingPermission")
    suspend fun connect() = withContext(Dispatchers.IO) {
        val manager = context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        val adapter = manager.adapter ?: run { status("Немає Bluetooth"); return@withContext }
        val device = adapter.bondedDevices.firstOrNull {
            val n = it.name ?: ""
            n.contains("OBD", true) || n.contains("ELM", true) || n.contains("V-LINK", true)
        } ?: run { status("Спари OBD у налаштуваннях телефону"); return@withContext }

        try {
            status("Підключення до ${device.name}...")
            socket = device.createRfcommSocketToServiceRecord(sppUuid)
            socket?.connect()
            input = socket?.inputStream
            output = socket?.outputStream

            for (cmd in listOf("ATZ", "ATE0", "ATL0", "ATS0", "ATH0", "ATSP0")) {
                send(cmd)
            }
            status("Онлайн: ${device.name}")
            startLoop()
        } catch (e: Exception) {
            status("Помилка: ${e.message}")
            disconnect()
        }
    }

    fun disconnect() {
        job?.cancel()
        job = null
        try { socket?.close() } catch (_: Exception) {}
        socket = null
        status("Відключено")
    }

    private fun startLoop() {
        lastMs = System.currentTimeMillis()
        job = CoroutineScope(Dispatchers.IO).launch {
            while (isActive) {
                val now = System.currentTimeMillis()
                val dtHours = max(0.0, (now - lastMs) / 3_600_000.0)
                lastMs = now

                val speed = bytes(send("010D"), "0D", 1)?.get(0) ?: 0
                val rpm = bytes(send("010C"), "0C", 2)?.let { ((it[0] * 256) + it[1]) / 4 } ?: 0

                val maf = if (useMaf) {
                    val m = bytes(send("0110"), "10", 2)?.let { ((it[0] * 256) + it[1]) / 100.0 }
                    if (m == null) { useMaf = false; null } else m
                } else null

                val finalMaf = maf ?: run {
                    val map = bytes(send("010B"), "0B", 1)?.get(0) ?: 0
                    val iat = bytes(send("010F"), "0F", 1)?.get(0)?.minus(40) ?: 25
                    if (rpm <= 0 || map <= 0) 0.0
                    else ((rpm * map) / (iat + 273.15) / 2.0) / 60.0 * 0.85 * displacementL * (28.97 / 8.314)
                }

                val lph = (finalMaf * 0.3287) * fuelMult
                distKm += speed * dtHours
                fuelL += lph * dtHours

                val instL100 = if (speed > 3) (lph / speed) * 100.0 else 0.0
                val avgL100 = if (distKm > 0.05) (fuelL / distKm) * 100.0 else 0.0

                _data.value = TripData(
                    rpm = rpm,
                    speedKmh = speed,
                    instantLph = lph,
                    instantL100km = instL100,
                    tripDistanceKm = distKm,
                    tripFuelLiters = fuelL,
                    avgL100km = avgL100,
                    status = "Онлайн (${if (useMaf) "MAF" else "MAP"})"
                )
                delay(150)
            }
        }
    }

    private fun send(cmd: String): String {
        return try {
            output?.write((cmd + "\r").toByteArray())
            output?.flush()
            val sb = StringBuilder()
            val deadline = System.currentTimeMillis() + 1200
            while (System.currentTimeMillis() < deadline) {
                if ((input?.available() ?: 0) > 0) {
                    val b = input?.read() ?: -1
                    if (b == -1) break
                    val c = b.toChar()
                    if (c == '>') break
                    sb.append(c)
                } else Thread.sleep(10)
            }
            sb.toString().replace(Regex("[\\r\\n\\s]"), "").uppercase()
        } catch (_: Exception) { "" }
    }

    private fun bytes(resp: String, pid: String, n: Int): List<Int>? {
        val marker = "41$pid"
        val i = resp.indexOf(marker)
        if (i == -1) return null
        val hex = resp.substring(i + marker.length)
        if (hex.length < n * 2) return null
        return (0 until n).mapNotNull { k -> hex.substring(k * 2, k * 2 + 2).toIntOrNull(16) }
            .takeIf { it.size == n }
    }

    private fun status(s: String) {
        _data.value = _data.value.copy(status = s)
    }
}
