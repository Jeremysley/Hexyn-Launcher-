package com.hexyn.launcher

import android.accessibilityservice.AccessibilityService
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Makes the Control Center buttons work in one tap.
 *
 * Android does not let normal apps switch Wi-Fi, Bluetooth, mobile data or airplane mode.
 * So when you tap one of those buttons, this service opens the phone's own Quick Settings panel,
 * taps the matching switch for you, and closes the panel again. It only does that when you tap
 * a Control Center button, and it reads nothing else.
 */
class HexynAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: HexynAccessibilityService? = null

        val WIFI = listOf("wi-fi", "wifi", "wlan")
        val BLUETOOTH = listOf("bluetooth")
        val DATA = listOf("mobile data", "cellular data", "data")
        val AIRPLANE = listOf("airplane", "aeroplane", "flight mode")
    }

    private val handler = Handler(Looper.getMainLooper())

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onUnbind(intent: Intent?): Boolean {
        instance = null
        return super.onUnbind(intent)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Not used: this service only acts when a Control Center button asks it to.
    }

    override fun onInterrupt() {
        // Nothing to interrupt.
    }

    /** Opens Quick Settings, taps the tile whose label contains one of [labels], then closes it. */
    fun tapQuickTile(labels: List<String>, onDone: (Boolean) -> Unit) {
        performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)
        var attempts = 0

        fun attempt() {
            attempts++
            val root = rootInActiveWindow
            val tile = if (root != null && root.packageName?.toString() != applicationContext.packageName) {
                findTile(root, labels)
            } else {
                null
            }
            if (tile != null) {
                val ok = clickNode(tile)
                handler.postDelayed({
                    performGlobalAction(GLOBAL_ACTION_BACK)
                    onDone(ok)
                }, 400)
            } else if (attempts < 8) {
                handler.postDelayed({ attempt() }, 250)
            } else {
                performGlobalAction(GLOBAL_ACTION_BACK)
                onDone(false)
            }
        }

        handler.postDelayed({ attempt() }, 500)
    }

    private fun findTile(node: AccessibilityNodeInfo, labels: List<String>): AccessibilityNodeInfo? {
        val text = ((node.contentDescription ?: "").toString() + " " + (node.text ?: "").toString())
            .lowercase()
        if (text.isNotBlank() && labels.any { text.contains(it) } && hasClickableSelfOrParent(node)) {
            return node
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val found = findTile(child, labels)
            if (found != null) return found
        }
        return null
    }

    private fun hasClickableSelfOrParent(node: AccessibilityNodeInfo): Boolean {
        var n: AccessibilityNodeInfo? = node
        var depth = 0
        while (n != null && depth < 4) {
            if (n.isClickable) return true
            n = n.parent
            depth++
        }
        return false
    }

    private fun clickNode(node: AccessibilityNodeInfo): Boolean {
        var n: AccessibilityNodeInfo? = node
        var depth = 0
        while (n != null && depth < 4) {
            if (n.isClickable) return n.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            n = n.parent
            depth++
        }
        return false
    }
}

/** What the Control Center buttons can switch. */
enum class QuickToggle { WIFI, BLUETOOTH, DATA, AIRPLANE }

object QuickToggles {
    fun isEnabled(): Boolean = HexynAccessibilityService.instance != null

    /** Current state of a switch, as best Android lets us read it. */
    fun isOn(context: Context, toggle: QuickToggle): Boolean =
        try {
            when (toggle) {
                QuickToggle.WIFI ->
                    context.applicationContext.getSystemService(WifiManager::class.java)?.isWifiEnabled == true
                QuickToggle.BLUETOOTH ->
                    context.getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled == true
                QuickToggle.DATA ->
                    Settings.Global.getInt(context.contentResolver, "mobile_data", 1) == 1
                QuickToggle.AIRPLANE ->
                    Settings.Global.getInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) == 1
            }
        } catch (e: Exception) {
            false
        }

    /**
     * Flips the switch. Returns false if the service is off (the caller then asks you to turn it on).
     * [onDone] runs when the tap has been tried.
     */
    fun toggle(toggle: QuickToggle, onDone: (Boolean) -> Unit): Boolean {
        val service = HexynAccessibilityService.instance ?: return false
        val labels = when (toggle) {
            QuickToggle.WIFI -> HexynAccessibilityService.WIFI
            QuickToggle.BLUETOOTH -> HexynAccessibilityService.BLUETOOTH
            QuickToggle.DATA -> HexynAccessibilityService.DATA
            QuickToggle.AIRPLANE -> HexynAccessibilityService.AIRPLANE
        }
        service.tapQuickTile(labels, onDone)
        return true
    }
}
