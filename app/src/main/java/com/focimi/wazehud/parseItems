package com.focimi.wazehud

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class WazeAccessibilityService : AccessibilityService() {

    private data class NodeItem(
        val id: String,
        val text: String,
        val desc: String,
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
        "bắt đầu", "kết thúc", "trở lại", "loading", "error", "retry",
        "button", "pack", "share", "drive", "audio", "sound", "music", "spotify"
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
                parseItems(notifTexts.map { NodeItem("notif", it, it, 0, 0) }, 1080, 2400, now)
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

    private fun isInternalKey(s: String): Boolean {
        // Chặn các chuỗi mã nút nội bộ kiểu BUTTON_PACK_SHARE_DRIVE
        if (s.contains("_")) return true
        val upperCount = s.count { it.isUpperCase() }
        val letterCount = s.count { it.isLetter() }
        if (letterCount >= 6 && upperCount == letterCount && !s.contains(" ")) return true
        return false
    }

    private fun detectDirection(combined: String): String? {
        return when {
            combined.contains("quay đầu") || combined.contains("u-turn") || combined.contains("u_turn") || combined.contains("uturn") -> "U"
            combined.contains("vòng xuyến") || combined.contains("bùng binh") || combined.contains("roundabout") || combined.contains("rotary") -> "O"
            combined.contains("rẽ trái") || combined.contains("sang trái") || combined.contains("chếch trái") ||
                combined.contains("turn left") || combined.contains("turn_left") || combined.contains("keep left") ||
                combined.contains("keep_left") || combined.contains("exit_left") || combined.contains("sharp_left") -> "L"
            combined.contains("rẽ phải") || combined.contains("sang phải") || combined.contains("chếch phải") ||
                combined.contains("turn right") || combined.contains("turn_right") || combined.contains("keep right") ||
                combined.contains("keep_right") || combined.contains("exit_right") || combined.contains("sharp_right") -> "R"
            combined.contains("đi thẳng") || combined.contains("continue straight") || combined.contains("continue_straight") -> "S"
            else -> null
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

        val topLimit = (screenH * 0.34f).toInt()
        val sb = StringBuilder()
        for (it in items) {
            if (it.top <= (screenH * 0.45f).toInt()) {
                sb.append("[y=${it.top},x=${it.left}] id=${it.id} | txt=${it.text} | desc=${it.desc}\n")
            }
        }
        if (sb.isNotEmpty()) HudData.debugDump = sb.toString()
        
        val bottomLimit = (screenH * 0.76f).toInt()
        val rightEdgeLimit = (screenW * 0.72f).toInt()

        for (item in items) {
            val txt = item.text.trim()
            val desc = item.desc.trim()
            val lowId = item.id.lowercase()
            val combined = "${txt.lowercase()} ${desc.lowercase()}$lowId"

            // 1. Quét hướng rẽ trên cả text, contentDescription và viewId (kể cả icon không có text)
            if (foundDir == null && item.top <= topLimit) {
                foundDir = detectDirection(combined)
            }

            if (txt.isEmpty()) continue
            val low = txt.lowercase()

            // Bỏ qua mã nội bộ (BUTTON_PACK_SHARE_DRIVE...) và cụm từ rác
            if (isInternalKey(txt) || junkPhrases.any { low.contains(it) }) continue

            // 2. Mốc thời gian ETA (18:35) & thời gian còn lại (44 phút) ở đáy màn hình
            if (foundEta == null && etaRegex.matches(txt) && item.top >= bottomLimit) {
                foundEta = txt
            }
            if (foundRem == null && item.top >= bottomLimit) {
                if (remRegex.matches(txt) || (low.contains("phút") && txt.length <= 12)) {
                    foundRem = txt.replace(Regex("\\s+"), " ")
                }
            }

            // 3. Khoảng cách tới điểm rẽ (banner trên cùng, bỏ qua cột nút bên phải)
            if (foundDist == null && item.top <= topLimit && item.left < rightEdgeLimit && turnDistRegex.matches(txt)) {
                foundDist = txt.replace(" ", "")
            }

            // 4. Biển giới hạn tốc độ
            if (foundLim == null) {
                val num = txt.toIntOrNull()
                if (num != null && num in validLimits) {
                    if (lowId.contains("limit") || lowId.contains("speed_limit") || lowId.contains("speedlimit") || lowId.contains("sign")) {
                        foundLim = num
                    }
                }
            }

            // 5. Cảnh báo (Camera đèn đỏ, phạt nguội, cảnh sát...)
            if (foundAlert == null) {
                foundAlert = when {
                    low.contains("camera") || low.contains("phạt nguội") -> txt.take(36)
                    low.contains("cảnh sát") || low.contains("police") -> "Cảnh sát phía trước"
                    low.contains("tai nạn") || low.contains("accident") -> "Tai nạn phía trước"
                    low.contains("kẹt xe") || low.contains("tắc đường") || low.contains("traffic jam") -> "Kẹt xe phía trước"
                    low.contains("nguy hiểm") || low.contains("hazard") -> "Chú ý nguy hiểm"
                    else -> null
                }
            }

            // 6. Tên đường ở banner dẫn đường trên cùng (loại hẳn các nút nổi bên mép phải)
            if (foundRoad == null && item.top <= topLimit && item.left < rightEdgeLimit &&
                txt.length in 3..55 && !anyDistRegex.matches(txt)
            ) {
                val isMeta = low.contains("km/h") || low.contains("phút") || low.contains("min") ||
                    low.contains(":") || txt.toIntOrNull() != null || low == "waze"
                if (!isMeta) {
                    foundRoad = txt
                }
            }
        }

        // Fallback khoảng cách (vd: 1.5km trên banner)
        if (foundDist == null) {
            for (item in items) {
                val txt = item.text.trim()
                if (item.top <= topLimit && item.left < rightEdgeLimit && anyDistRegex.matches(txt)) {
                    foundDist = txt.replace(" ", "")
                    break
                }
            }
        }

        // Fallback biển tốc độ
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
        val txt = node.text?.toString() ?: ""
        val desc = node.contentDescription?.toString() ?: ""
        if (txt.isNotBlank() || desc.isNotBlank() || id.isNotBlank()) {
            out.add(NodeItem(id, txt, desc, rect.top, rect.left))
        }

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
