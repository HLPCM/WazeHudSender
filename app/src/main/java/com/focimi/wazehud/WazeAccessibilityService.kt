package com.focimi.wazehud

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class WazeAccessibilityService : AccessibilityService() {

    private val distRegex = Regex("^\\d+([.,]\\d+)?\\s*(m|km|mét|ft|mi)$", RegexOption.IGNORE_CASE)
    private val validLimits = setOf(20, 30, 40, 50, 60, 70, 80, 90, 100, 110, 120)
    private var lastScanMs = 0L

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg != "com.waze" && pkg != "com.google.android.apps.maps") return

        // Giới hạn tần suất quét UI ~3 lần/giây để tiết kiệm pin
        val now = System.currentTimeMillis()
        if (now - lastScanMs < 300L) return
        lastScanMs = now

        val root = rootInActiveWindow ?: return
        try {
            var foundLim = -1
            var foundDist: String? = null
            var foundRoad: String? = null
            var foundDir: String? = null
            var foundAlert: String? = null

            val allTexts = mutableListOf<Pair<String, String>>() // (viewId, text)
            collectNodes(root, allTexts)

            for ((id, raw) in allTexts) {
                val txt = raw.trim()
                if (txt.isEmpty()) continue
                val low = txt.lowercase()
                val lowId = id.lowercase()

                // 1. Đọc biển giới hạn tốc độ (ưu tiên theo viewId của Waze)
                if (foundLim < 0) {
                    val num = txt.toIntOrNull()
                    if (num != null && num in validLimits) {
                        if (lowId.contains("limit") || lowId.contains("speed_limit") || lowId.contains("speedlimit")) {
                            foundLim = num
                        }
                    }
                }

                // 2. Đọc khoảng cách tới ngã rẽ (250m, 1.2 km...)
                if (foundDist == null && distRegex.matches(txt)) {
                    foundDist = txt.replace(" ", "")
                }

                // 3. Đọc hướng rẽ từ mô tả hoặc chữ trên banner
                if (foundDir == null) {
                    when {
                        low.contains("quay đầu") || low.contains("u-turn") -> foundDir = "U"
                        low.contains("vòng xuyến") || low.contains("bùng binh") || low.contains("roundabout") -> foundDir = "O"
                        low.contains("rẽ trái") || low.contains("sang trái") || low.contains("turn left") || low.contains("keep left") -> foundDir = "L"
                        low.contains("rẽ phải") || low.contains("sang phải") || low.contains("turn right") || low.contains("keep right") -> foundDir = "R"
                    }
                }

                // 4. Đọc cảnh báo Waze (Camera, Cảnh sát, Tai nạn, Kẹt xe...)
                if (foundAlert == null) {
                    when {
                        low.contains("camera") || low.contains("phạt nguội") -> foundAlert = "Camera phía trước"
                        low.contains("cảnh sát") || low.contains("police") -> foundAlert = "Cảnh sát phía trước"
                        low.contains("tai nạn") || low.contains("accident") -> foundAlert = "Tai nạn phía trước"
                        low.contains("kẹt xe") || low.contains("tắc đường") || low.contains("traffic jam") -> foundAlert = "Kẹt xe phía trước"
                        low.contains("nguy hiểm") || low.contains("hazard") -> foundAlert = "Chú ý nguy hiểm"
                    }
                }

                // 5. Đọc tên đường / chỉ dẫn trên banner
                if (foundRoad == null && txt.length in 4..55 && !distRegex.matches(txt)) {
                    val isMeta = low.contains("km/h") || low.contains("phút") || low.contains("min") ||
                        low.contains(":") || txt.toIntOrNull() != null ||
                        low == "waze" || low == "báo cáo" || low == "report"
                    if (!isMeta && (lowId.contains("instruction") || lowId.contains("street") ||
                                lowId.contains("nav") || lowId.contains("banner") || lowId.contains("title"))) {
                        foundRoad = txt
                    }
                }
            }

            // Fallback: nếu Waze đổi viewId biển tốc độ, tìm số chẵn chục hợp lệ khác tốc độ hiện tại
            if (foundLim < 0) {
                for ((id, raw) in allTexts) {
                    val num = raw.trim().toIntOrNull() ?: continue
                    val lowId = id.lowercase()
                    if (num in validLimits && num != HudData.spd && !lowId.contains("speedometer")) {
                        if (lowId.contains("speed") || lowId.contains("sign")) {
                            foundLim = num
                            break
                        }
                    }
                }
            }

            if (foundLim >= 0) HudData.lim = foundLim
            if (foundDist != null) HudData.dist = foundDist
            if (foundDir != null) HudData.dir = foundDir
            if (foundRoad != null) HudData.road = foundRoad
            if (foundAlert != null) {
                HudData.alert = foundAlert
                HudData.alertTimeMs = now
            }
        } finally {
            root.recycle()
        }
    }

    private fun collectNodes(node: AccessibilityNodeInfo?, out: MutableList<Pair<String, String>>) {
        if (node == null) return
        val id = node.viewIdResourceName ?: ""
        val txt = node.text?.toString()
        val desc = node.contentDescription?.toString()
        if (!txt.isNullOrBlank()) out.add(id to txt)
        if (!desc.isNullOrBlank() && desc != txt) out.add(id to desc)

        val count = node.childCount
        for (i in 0 until count) {
            val child = node.getChild(i)
            if (child != null) {
                collectNodes(child, out)
                child.recycle()
            }
        }
    }

    override fun onInterrupt() {}
}
