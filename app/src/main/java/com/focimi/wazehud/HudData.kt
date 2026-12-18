package com.focimi.wazehud

object HudData {
    @Volatile var spd: Int = 0
    @Volatile var lim: Int = 0
    @Volatile var dir: String = "S"
    @Volatile var dist: String = "--"
    @Volatile var road: String = ""
    @Volatile var alert: String = ""
    @Volatile var alertTimeMs: Long = 0L

    @Volatile var eta: String = ""
    @Volatile var rem: String = ""
    @Volatile var etaTimeMs: Long = 0L

    @Volatile var targetIp: String = "192.168.43.255"
    @Volatile var targetPort: Int = 4210
    @Volatile var isRunning: Boolean = false
    @Volatile var debugDump: String = ""

    private fun clean(s: String, maxLen: Int): String {
        val c = s.replace("\u00A0", " ")
            .replace("\"", "'")
            .replace("\n", " ")
            .replace("\r", " ")
            .replace("\\", "")
            .trim()
        return if (c.length > maxLen) c.substring(0, maxLen) else c
    }

    fun toJson(): String {
        val now = System.currentTimeMillis()
        // Tự xóa cảnh báo sau 12 giây nếu không còn trên màn hình Waze
        val activeAlert = if (alert.isNotEmpty() && (now - alertTimeMs) < 12000L) {
            clean(alert, 42)
        } else {
            ""
        }
        // Tự xóa ETA/thời gian còn lại sau 30 giây nếu hết dẫn đường
        val activeEta = if (eta.isNotEmpty() && (now - etaTimeMs) < 30000L) {
            clean(eta, 10)
        } else {
            ""
        }
        val activeRem = if (rem.isNotEmpty() && (now - etaTimeMs) < 30000L) {
            clean(rem, 18)
        } else {
            ""
        }
        val r = clean(road, 48)
        val d = clean(dist, 14)
        val dr = clean(dir, 2).ifEmpty { "S" }
        return "{\"spd\":$spd,\"lim\":$lim,\"dir\":\"$dr\",\"dist\":\"$d\",\"road\":\"$r\",\"alert\":\"$activeAlert\",\"eta\":\"$activeEta\",\"rem\":\"$activeRem\"}"
    }
}
