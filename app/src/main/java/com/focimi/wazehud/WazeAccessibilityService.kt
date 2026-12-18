package com.focimi.wazehud

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class WazeAccessibilityService : AccessibilityService() {

    private data class NodeItem(
        val id: String,
        val text: String,
        val top: Int,
        val left: Int
    )

    private val turnDistRegex = Regex("^\\d+([.,]\\d+)?\\s*(m|mét)$", RegexOption.IGNORE_CASE)
    private val anyDistRegex  = Regex("^\\d+([.,]\\d+)?\\s*(m|km|mét|ft|mi)$", RegexOption.IGNORE_CASE)
    private val etaRegex      = Regex("^([01]?\\d|2[0-3]):[0-5]\\d$")
    private val remRegex      = Regex("^\\d+\\s*(phút|min|mins|hr|h)$", RegexOption.IGNORE_CASE)
    private val validLimits   = setOf(20, 30, 40, 50, 60, 70, 80, 90, 100, 110, 120)
    private val junkPhrases   = listOf(
        "có lỗi xảy ra", "đang tải", "thử lại", "không có kết nối",
        "tìm kiếm", "báo cáo", "tùy chọn", "cài đặt", "đóng", "hủy",
        "bắt đầu", "kết thúc", "trở lại", "loading", "error", "retry"
    )

    private var lastScanMs = 0L

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg != "com.waze" && pkg != "com.google.android.apps.maps") return

        val now = System.currentTimeMillis()
        if (event.eventType == AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED) {
            val notifTexts = event.text.mapNotNull { it?.toString()?.trim() }.filter { it.isNotEmpty() }
            if (notifTexts.isNotEmpty()) {
                parseItems(notifTexts.map { NodeItem("notif", it, 0, 0) }, 1080, 2400, now)
            }
            return
        }

        if (now - lastScanMs < 300L) return
        lastScanMs = now

        val root = rootInActiveWindow ?: return
        try {
            val dm = resources.displayMetrics
            val items = mutableListOf<NodeItem>()
            collectNodes(root, items)
            parseItems(items, dm.widthPixels, dm.heightPixels, now)
        } finally {
            root.recycle()
        }
    }

    private fun parseItems(items: List<NodeItem>, screenW: Int, screenH: Int, now: Long) {
        var foundLim: Int? = null
        var foundDist: String? = null
        var foundDir: String? = null
        var foundRoad: String? = null
        var foundAlert: String? = null
        var foundEta: String? = null
        var foundRem: String? = null

        val topLimit = (screenH * 0.42f).toInt()
        val bottomLimit = (screenH * 0.78f).toInt()

        for (item in items) {
            val txt = item.text.trim()
            if (txt.isEmpty()) continue
            val low = txt.lowercase()
            val lowId = item.id.lowercase()

            // Bỏ qua các câu thông báo rác
            if (junkPhrases.any { low.contains(it) }) continue

            // 1. Mốc thời gian ETA (vd: 17:53) & thời gian còn lại (vd: 43 phút)
            if (foundEta == null && etaRegex.matches(txt) && item.top >= bottomLimit) {
                foundEta = txt
            }
            if (foundRem == null && item.top >= bottomLimit) {
                if (remRegex.matches(txt) || (low.contains("phút") && txt.length <= 12)) {
                    foundRem = txt.replace(Regex("\\s+"), " ")
                }
            }

            // 2. Khoảng cách tới điểm rẽ (ưu tiên vùng banner trên cùng)
            if (foundDist == null && item.top <= topLimit && turnDistRegex.matches(txt)) {
                foundDist = txt.replace(" ", "")
            }

            // 3. Biển giới hạn tốc độ
            if (foundLim == null) {
                val num = txt.toIntOrNull()
                if (num != null && num in validLimits) {
                    if (lowId.contains("limit") || lowId.contains("speed_limit") || lowId.contains("speedlimit") || lowId.contains("sign")) {
                        foundLim = num
                    }
                }
            }

            // 4. Hướng rẽ (từ text hoặc contentDescription)
            if (foundDir == null) {
                foundDir = when {
                    low.contains("quay đầu") || low.contains("u-turn") || low.contains("uturn") -> "U"
                    low.contains("vòng xuyến") || low.contains("bùng binh") || low.contains("roundabout") -> "O"
                    low.contains("rẽ trái") || low.contains("sang trái") || low.contains("chếch trái") || low.contains("turn left") || low.contains("keep left") -> "L"
                    low.contains("rẽ phải") || low.contains("sang phải") || low.contains("chếch phải") || low.contains("turn right") || low.contains("keep right") -> "R"
                    low.contains("đi thẳng") || low.contains("continue straight") -> "S"
                    else -> null
                }
            }

            // 5. Cảnh báo
            if (foundAlert == null) {
                foundAlert = when {
                    low.contains("camera") || low.contains("phạt nguội") -> "Camera phạt nguội"
                    low.contains("cảnh sát") || low.contains("police") -> "Cảnh sát phía trước"
                    low.contains("tai nạn") || low.contains("accident") -> "Tai nạn phía trước"
                    low.contains("kẹt xe") || low.contains("tắc đường") || low.contains("traffic jam") -> "Kẹt xe phía trước"
                    low.contains("nguy hiểm") || low.contains("hazard") -> "Chú ý nguy hiểm"
                    else -> null
                }
            }

            // 6. Tên đường ở banner dẫn đường
            if (foundRoad == null && item.top <= topLimit && txt.length in 3..55 && !anyDistRegex.matches(txt)) {
                val isMeta = low.contains("km/h") || low.contains("phút") || low.contains("min") ||
                    low.contains(":") || txt.toIntOrNull() != null || low == "waze"
                val idMatch = lowId.contains("instruction") || lowId.contains("street") ||
                    lowId.contains("nav") || lowId.contains("banner") || lowId.contains("title") || lowId == "notif"
                if (!isMeta && (idMatch || item.top <= (screenH * 0.28f).toInt())) {
                    foundRoad = txt
                }
            }
        }

        // Fallback khoảng cách nếu không có mốc mét (vd: còn 1.5 km ở banner trên)
        if (foundDist == null) {
            for (item in items) {
                val txt = item.text.trim()
                if (item.top <= topLimit && anyDistRegex.matches(txt)) {
                    foundDist = txt.replace(" ", "")
                    break
                }
            }
        }

        // Fallback biển tốc độ nếu Waze đổi viewId
        if (foundLim == null) {
            for (item in items) {
                val num = item.text.trim().toIntOrNull() ?: continue
                val lowId = item.id.lowercase()
                if (num in validLimits && num != HudData.spd && !lowId.contains("speedometer")) {
                    if (lowId.contains("speed") || lowId.contains("lim")) {
                        foundLim = num
                        break
                    }
                }
            }
        }

        if (foundLim != null) HudData.lim = foundLim
        if (foundDist != null) HudData.dist = foundDist
        if (foundDir != null) HudData.dir = foundDir
        if (foundRoad != null) HudData.road = foundRoad
        if (foundEta != null) {
            HudData.eta = foundEta
            HudData.etaTimeMs = now
        }
        if (foundRem != null) {
            HudData.rem = foundRem
            HudData.etaTimeMs = now
        }
        if (foundAlert != null) {
            HudData.alert = foundAlert
            HudData.alertTimeMs = now
        }
    }

    private fun collectNodes(node: AccessibilityNodeInfo?, out: MutableList<NodeItem>) {
        if (node == null) return
        val rect = Rect()
        node.getBoundsInScreen(rect)
        val id = node.viewIdResourceName ?: ""
        val txt = node.text?.toString()
        val desc = node.contentDescription?.toString()
        if (!txt.isNullOrBlank()) out.add(NodeItem(id, txt, rect.top, rect.left))
        if (!desc.isNullOrBlank() && desc != txt) out.add(NodeItem(id, desc, rect.top, rect.left))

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
