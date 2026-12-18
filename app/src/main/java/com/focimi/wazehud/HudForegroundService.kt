package com.focimi.wazehud

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.IBinder
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import kotlin.math.roundToInt

class HudForegroundService : Service(), LocationListener {

    private var locationManager: LocationManager? = null
    @Volatile private var workerRunning = false
    private var udpThread: Thread? = null

    companion object {
        const val CHANNEL_ID = "waze_hud_channel"
        const val NOTIF_ID = 1001
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(NOTIF_ID, buildNotification())
        HudData.isRunning = true
        startGps()
        startUdpLoop()
        return START_STICKY
    }

    private fun startGps() {
        locationManager = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
            == PackageManager.PERMISSION_GRANTED
        ) {
            try {
                locationManager?.requestLocationUpdates(
                    LocationManager.GPS_PROVIDER,
                    500L,
                    0f,
                    this
                )
            } catch (_: Exception) {}
        }
    }

    private fun startUdpLoop() {
        if (workerRunning) return
        workerRunning = true
        udpThread = Thread {
            var socket: DatagramSocket? = null
            try {
                socket = DatagramSocket().apply { broadcast = true }
                while (workerRunning) {
                    try {
                        val payload = HudData.toJson().toByteArray(Charsets.UTF_8)
                        val addr = InetAddress.getByName(HudData.targetIp)
                        val packet = DatagramPacket(payload, payload.size, addr, HudData.targetPort)
                        socket.send(packet)
                    } catch (_: Exception) {}
                    Thread.sleep(500)
                }
            } catch (_: Exception) {
            } finally {
                socket?.close()
            }
        }
        udpThread?.start()
    }

    override fun onLocationChanged(location: Location) {
        val kmh = (location.speed * 3.6f).roundToInt()
        // Chống trôi GPS khi xe dừng hẳn
        HudData.spd = if (kmh < 2) 0 else kmh
    }

    override fun onDestroy() {
        workerRunning = false
        HudData.isRunning = false
        try {
            locationManager?.removeUpdates(this)
        } catch (_: Exception) {}
        udpThread?.interrupt()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                "Waze HUD Service",
                NotificationManager.IMPORTANCE_LOW
            )
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(ch)
        }
    }

    private fun buildNotification(): Notification {
        val pi = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Waze HUD đang chạy nền")
            .setContentText("Đang gửi tốc độ, ETA & dẫn đường tới ${HudData.targetIp}:${HudData.targetPort}")
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setContentIntent(pi)
            .setOngoing(true)
            .build()
    }
}
