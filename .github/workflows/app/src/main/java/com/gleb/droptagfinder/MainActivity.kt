package com.gleb.droptagfinder

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.*
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private val targetMac = "4C:E1:00:75:04:13"
    private val targetName = "DROPTAG"

    private var bluetoothAdapter: BluetoothAdapter? = null
    private var isScanning = false
    private var isLoopBeeping = false
    private var foundDevice: BluetoothDevice? = null
    private var activeGatt: BluetoothGatt? = null

    private lateinit var statusText: TextView
    private lateinit var rssiText: TextView
    private lateinit var proximityText: TextView
    private lateinit var progressBar: ProgressBar
    private lateinit var btnScan: Button
    private lateinit var btnBeepOnce: Button
    private lateinit var btnBeepLoop: Button

    private val handler = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(48, 64, 48, 48)
            setBackgroundColor(Color.parseColor("#121212"))
        }

        val title = TextView(this).apply {
            text = "Hoco E91 / DROPTAG Радар"
            textSize = 22f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }

        statusText = TextView(this).apply {
            text = "Статус: ожидание запуска"
            textSize = 15f
            setTextColor(Color.LTGRAY)
            setPadding(0, 24, 0, 16)
            gravity = Gravity.CENTER
        }

        proximityText = TextView(this).apply {
            text = "СИГНАЛ НЕ НАЙДЕН"
            textSize = 26f
            setTextColor(Color.parseColor("#FF5252"))
            setPadding(0, 32, 0, 8)
            gravity = Gravity.CENTER
        }

        rssiText = TextView(this).apply {
            text = "RSSI: -- dBm (0%)"
            textSize = 18f
            setTextColor(Color.WHITE)
            setPadding(0, 0, 0, 24)
            gravity = Gravity.CENTER
        }

        progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 48
            ).apply { bottomMargin = 48 }
        }

        btnScan = Button(this).apply {
            text = "1. Начать поиск маячка"
            textSize = 16f
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 140
            ).apply { bottomMargin = 24 }
            setOnClickListener { toggleScan() }
        }

        btnBeepOnce = Button(this).apply {
            text = "2. Пискнуть 1 раз (Connect/Disconnect)"
            textSize = 16f
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 140
            ).apply { bottomMargin = 24 }
            setOnClickListener { triggerSingleBeep() }
        }

        btnBeepLoop = Button(this).apply {
            text = "3. Пищать серией (Старт / Стоп)"
            textSize = 16f
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 140
            )
            setOnClickListener { toggleLoopBeep() }
        }

        root.addView(title)
        root.addView(statusText)
        root.addView(proximityText)
        root.addView(rssiText)
        root.addView(progressBar)
        root.addView(btnScan)
        root.addView(btnBeepOnce)
        root.addView(btnBeepLoop)
        setContentView(root)

        val manager = getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        bluetoothAdapter = manager.adapter

        requestBlePermissions()
    }

    private fun requestBlePermissions() {
        val perms = mutableListOf(Manifest.permission.ACCESS_FINE_LOCATION)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            perms.add(Manifest.permission.BLUETOOTH_SCAN)
            perms.add(Manifest.permission.BLUETOOTH_CONNECT)
        }
        val missing = perms.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, missing.toTypedArray(), 101)
        }
    }

    @SuppressLint("MissingPermission")
    private fun toggleScan() {
        val scanner = bluetoothAdapter?.bluetoothLeScanner
        if (scanner == null) {
            statusText.text = "Ошибка: включи Bluetooth на телефоне!"
            return
        }
        if (!isScanning) {
            val settings = ScanSettings.Builder()
                .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                .build()
            scanner.startScan(null, settings, scanCallback)
            isScanning = true
            btnScan.text = "Остановить поиск"
            statusText.text = "Сканирую эфир вокруг..."
        } else {
            scanner.stopScan(scanCallback)
            isScanning = false
            btnScan.text = "1. Начать поиск маячка"
            statusText.text = "Поиск остановлен"
        }
    }

    private val scanCallback = object : ScanCallback() {
        @SuppressLint("MissingPermission")
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val device = result.device ?: return
            val name = result.scanRecord?.deviceName ?: device.name ?: ""
            val isAppleFindMy = result.scanRecord?.manufacturerSpecificData?.get(0x004C) != null

            if (device.address.equals(targetMac, ignoreCase = true) ||
                name.contains(targetName, ignoreCase = true) ||
                isAppleFindMy
            ) {
                foundDevice = device
                val rssi = result.rssi
                val percent = ((rssi + 100).coerceIn(0, 65) * 100) / 65

                runOnUiThread {
                    statusText.text = "Найден: ${name.ifEmpty { "FindMy Tag" }} (${device.address})"
                    rssiText.text = "RSSI: $rssi dBm ($percent%)"
                    progressBar.progress = percent

                    when {
                        rssi >= -55 -> {
                            proximityText.text = "🔥 ОЧЕНЬ ГОРЯЧО (в руках / 0.5 м)"
                            proximityText.setTextColor(Color.parseColor("#00E676"))
                        }
                        rssi >= -70 -> {
                            proximityText.text = "♨️ ТЕПЛО (рядом в комнате, 1–3 м)"
                            proximityText.setTextColor(Color.parseColor("#FFEA00"))
                        }
                        rssi >= -85 -> {
                            proximityText.text = "❄️ ПРОХЛАДНО (через стену / 4–8 м)"
                            proximityText.setTextColor(Color.parseColor("#40C4FF"))
                        }
                        else -> {
                            proximityText.text = "🧊 ХОЛОДНО (на грани сигнала)"
                            proximityText.setTextColor(Color.parseColor("#FF5252"))
                        }
                    }
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun triggerSingleBeep() {
        val device = foundDevice ?: bluetoothAdapter?.getRemoteDevice(targetMac)
        if (device == null) {
            statusText.text = "Сначала включи Bluetooth!"
            return
        }
        statusText.text = "Подключаюсь к ${device.address} для писка..."
        activeGatt?.disconnect()
        activeGatt?.close()

        activeGatt = device.connectGatt(this, false, object : BluetoothGattCallback() {
            override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    runOnUiThread { statusText.text = "Подключено! Брелок должен пискнуть..." }
                    handler.postDelayed({
                        gatt.disconnect()
                        gatt.close()
                        runOnUiThread { statusText.text = "Отключено (сигнал подан)" }
                    }, 900)
                }
            }
        }, BluetoothDevice.TRANSPORT_LE)
    }

    private val loopRunnable = object : Runnable {
        override fun run() {
            if (!isLoopBeeping) return
            triggerSingleBeep()
            handler.postDelayed(this, 2600)
        }
    }

    private fun toggleLoopBeep() {
        isLoopBeeping = !isLoopBeeping
        if (isLoopBeeping) {
            btnBeepLoop.text = "⏹ СТОП (остановить писк)"
            handler.post(loopRunnable)
        } else {
            btnBeepLoop.text = "3. Пищать серией (Старт / Стоп)"
            handler.removeCallbacks(loopRunnable)
            statusText.text = "Серийный писк остановлен"
        }
    }

    @SuppressLint("MissingPermission")
    override fun onDestroy() {
        super.onDestroy()
        isLoopBeeping = false
        handler.removeCallbacks(loopRunnable)
        activeGatt?.disconnect()
        activeGatt?.close()
    }
}
