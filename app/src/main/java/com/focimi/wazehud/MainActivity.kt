package com.focimi.wazehud

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

class MainActivity : AppCompatActivity() {

    private lateinit var etIp: EditText
    private lateinit var etPort: EditText
    private lateinit var tvSpeed: TextView
    private lateinit var tvLimit: TextView
    private lateinit var tvNav: TextView
    private lateinit var tvRoad: TextView
    private lateinit var tvAlert: TextView
    private lateinit var tvJson: TextView
    private lateinit var tvAccStatus: TextView
    private lateinit var btnToggle: Button

    private val handler = Handler(Looper.getMainLooper())
    private val uiRefresher = object : Runnable {
        override fun run() {
            refreshUi()
            handler.postDelayed(this, 500)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        etIp = findViewById(R.id.etIp)
        etPort = findViewById(R.id.etPort)
        tvSpeed = findViewById(R.id.tvSpeed)
        tvLimit = findViewById(R.id.tvLimit)
        tvNav = findViewById(R.id.tvNav)
        tvRoad = findViewById(R.id.tvRoad)
        tvAlert = findViewById(R.id.tvAlert)
        tvJson = findViewById(R.id.tvJson)
        tvAccStatus = findViewById(R.id.tvAccStatus)
        btnToggle = findViewById(R.id.btnToggle)

        val prefs = getSharedPreferences("hud_cfg", Context.MODE_PRIVATE)
        etIp.setText(prefs.getString("ip", "192.168.43.255"))
        etPort.setText(prefs.getInt("port", 4210).toString())

        btnToggle.setOnClickListener {
            saveTarget()
            if (HudData.isRunning) {
                stopService(Intent(this, HudForegroundService::class.java))
                HudData.isRunning = false
            } else {
                if (!hasLocationPerm()) {
                    requestPermissionsAll()
                    return@setOnClickListener
                }
                val svc = Intent(this, HudForegroundService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    startForegroundService(svc)
                } else {
                    startService(svc)
                }
            }
            refreshUi()
        }

        findViewById<Button>(R.id.btnTest).setOnClickListener {
            saveTarget()
            Thread {
                try {
                    val sample = "{\"spd\":68,\"lim\":60,\"dir\":\"R\",\"dist\":\"250m\",\"road\":\"Đường Vành Đai 3\",\"alert\":\"Camera phạt nguội\",\"eta\":\"18:35\",\"rem\":\"44 phút\"}"
                    val data = sample.toByteArray(Charsets.UTF_8)
                    val sock = DatagramSocket().apply { broadcast = true }
                    sock.send(DatagramPacket(data, data.size, InetAddress.getByName(HudData.targetIp), HudData.targetPort))
                    sock.close()
                    runOnUiThread {
                        Toast.makeText(this, "Đã gửi gói Test tới ${HudData.targetIp}:${HudData.targetPort}", Toast.LENGTH_SHORT).show()
                    }
                } catch (e: Exception) {
                    runOnUiThread {
                        Toast.makeText(this, "Lỗi gửi UDP: ${e.message}", Toast.LENGTH_SHORT).show()
                    }
                }
            }.start()
        }

        findViewById<Button>(R.id.btnPermLoc).setOnClickListener {
            requestPermissionsAll()
        }

        findViewById<Button>(R.id.btnPermAcc).setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

        // Tự động thêm nút "CHÉP LOG WAZE" vào cuối giao diện (không cần sửa XML)
        val btnCopyLog = Button(this).apply {
            text = "CHÉP LOG WAZE (LẤY MÃ PHÂN LÀN / QUAY ĐẦU)"
            setBackgroundColor(Color.parseColor("#0284C7"))
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = 20
            }
            setOnClickListener { copyWazeLog() }
        }
        (tvJson.parent as? ViewGroup)?.addView(btnCopyLog)
        tvJson.setOnClickListener { copyWazeLog() }
    }

    private fun copyWazeLog() {
        val log = HudData.debugDump.ifEmpty { "Chưa có log, hãy mở Waze dẫn đường trước!" }
        val cb = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cb.setPrimaryClip(ClipData.newPlainText("WazeLog", log))
        Toast.makeText(this, "Đã chép Log Waze (${log.length} ký tự)", Toast.LENGTH_SHORT).show()
    }

    override fun onResume() {
        super.onResume()
        handler.post(uiRefresher)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(uiRefresher)
    }

    private fun saveTarget() {
        val ip = etIp.text.toString().trim().ifEmpty { "192.168.43.255" }
        val port = etPort.text.toString().trim().toIntOrNull() ?: 4210
        HudData.targetIp = ip
        HudData.targetPort = port
        getSharedPreferences("hud_cfg", Context.MODE_PRIVATE)
            .edit().putString("ip", ip).putInt("port", port).apply()
    }

    private fun hasLocationPerm(): Boolean {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
    }

    private fun requestPermissionsAll() {
        val perms = mutableListOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        ActivityCompat.requestPermissions(this, perms.toTypedArray(), 101)
    }

    private fun isAccessibilityEnabled(): Boolean {
        val expected = "$packageName/${WazeAccessibilityService::class.java.canonicalName}"
        val enabled = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        val splitter = TextUtils.SimpleStringSplitter(':')
        splitter.setString(enabled)
        while (splitter.hasNext()) {
            if (splitter.next().equals(expected, ignoreCase = true)) return true
        }
        return false
    }

    private fun refreshUi() {
        tvSpeed.text = "${HudData.spd} km/h"
        tvLimit.text = if (HudData.lim > 0) "LIM: ${HudData.lim}" else "LIM: --"
        tvNav.text = "Hướng: ${HudData.dir}  |  Khoảng cách: ${HudData.dist}"
        tvRoad.text = "Đường: ${HudData.road.ifEmpty { "Chưa có dữ liệu Waze" }}"
        tvAlert.text = "Cảnh báo: ${HudData.alert.ifEmpty { "Không có" }}"
        tvJson.text = HudData.toJson()

        if (HudData.isRunning) {
            btnToggle.text = "DỪNG PHÁT HUD"
            btnToggle.setBackgroundColor(Color.parseColor("#DC2626"))
        } else {
            btnToggle.text = "BẮT ĐẦU PHÁT HUD"
            btnToggle.setBackgroundColor(Color.parseColor("#16A34A"))
        }

        if (isAccessibilityEnabled()) {
            tvAccStatus.text = "Trạng thái Trợ năng: ĐÃ BẬT (Sẵn sàng đọc Waze)"
            tvAccStatus.setTextColor(Color.parseColor("#4ADE80"))
        } else {
            tvAccStatus.text = "Trạng thái Trợ năng: Chưa bật (Bấm nút 2 để bật)"
            tvAccStatus.setTextColor(Color.parseColor("#F87171"))
        }
    }
}
