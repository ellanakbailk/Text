package com.autoselectcopy

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.util.ArrayDeque

/**
 * Background Accessibility Service that watches the screen for the system's
 * floating text-selection toolbar.
 *
 * When the automatic mode is enabled and the toolbar appears, the service:
 *   1. Finds and clicks the node labelled "Pilih semua" / "Select all".
 *   2. Waits a short moment (~150 ms).
 *   3. Finds and clicks the node labelled "Salin" / "Copy".
 *
 * When the automatic mode is disabled, the service does nothing, so the user can
 * adjust the selection handles manually and use the built-in menu (Copy, Share, …)
 * exactly as they normally would.
 */
class AutoSelectService : AccessibilityService() {

    private lateinit var handler: Handler
    private lateinit var prefs: SharedPreferences

    /** Simple throttle so we don't react to every content-changed event. */
    private var lastActionTimeMs = 0L

    override fun onCreate() {
        super.onCreate()
        handler = Handler(Looper.getMainLooper())
        prefs = getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        // Build on top of the configuration declared in the XML meta-data so we
        // keep the description, package filter, etc.
        val info = this.serviceInfo ?: AccessibilityServiceInfo()
        info.eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED or
            AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED or
            AccessibilityEvent.TYPE_VIEW_CONTEXT_CLICKED
        info.feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC
        info.flags = info.flags or AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
        info.notificationTimeout = 100
        // Window-content retrieval is enabled in accessibility_service_config.xml.
        this.serviceInfo = info
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || !isAutoModeEnabled()) return

        val root = rootInActiveWindow ?: return
        try {
            val now = System.currentTimeMillis()
            if (now - lastActionTimeMs < ACTION_THROTTLE_MS) return

            // A selection toolbar exposes both actions. Requiring both labels
            // avoids clicking an unrelated "Select all" item elsewhere on screen.
            val selectAll = findActionableNode(root, LABELS_SELECT_ALL) ?: return
            val copy = findActionableNode(root, LABELS_COPY) ?: return
            if (!selectAll.isVisibleToUser || !copy.isVisibleToUser) return

            // 1) Locate and press "Pilih semua" / "Select all" only after the
            // system confirms that the click was performed.
            if (!selectAll.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return
            lastActionTimeMs = now

            // 2) Short pause, then find "Salin" / "Copy" again because the
            // toolbar may have rebuilt its accessibility nodes after the click.
            handler.postDelayed({
                // The user may have switched to manual mode during the delay.
                // Never perform an automatic click in that case.
                if (!isAutoModeEnabled()) return@postDelayed

                val currentRoot = rootInActiveWindow ?: return@postDelayed
                try {
                    val currentCopy = findActionableNode(currentRoot, LABELS_COPY)
                        ?: return@postDelayed
                    if (currentCopy.isVisibleToUser &&
                        currentCopy.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                    ) {
                        lastActionTimeMs = System.currentTimeMillis()
                    }
                } finally {
                    currentRoot.recycle()
                }
            }, CLICK_DELAY_MS)
        } finally {
            root.recycle()
        }
    }

    override fun onInterrupt() {
        // Nothing required.
    }

    override fun onDestroy() {
        // Do not let a delayed automatic click outlive the service.
        if (::handler.isInitialized) handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun isAutoModeEnabled(): Boolean =
        prefs.getBoolean(KEY_AUTO_MODE, false)

    /**
     * Walks the view tree looking for a node whose text or content description
     * matches one of [labels] (case-insensitive). Prefers a node that is itself
     * clickable, otherwise walks up to the nearest clickable ancestor (the actual
     * toolbar button often wraps a non-clickable label node).
     */
    private fun findActionableNode(
        root: AccessibilityNodeInfo,
        labels: List<String>
    ): AccessibilityNodeInfo? {
        val matches = ArrayDeque<AccessibilityNodeInfo>()
        val stack = ArrayDeque<AccessibilityNodeInfo>().apply { add(root) }

        while (stack.isNotEmpty()) {
            val node = stack.removeFirst()
            val text = (node.text?.toString() ?: node.contentDescription?.toString())
                ?.lowercase()
                ?.trim()
            if (text != null && labels.any { it == text }) {
                matches.addLast(node)
            }
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { stack.addLast(it) }
            }
        }

        // Priority 1: a node that is itself clickable.
        for (n in matches) {
            if (n.isClickable) return n
        }
        // Priority 2: the nearest clickable ancestor.
        for (n in matches) {
            var parent = n.parent
            while (parent != null) {
                if (parent.isClickable) return parent
                parent = parent.parent
            }
        }
        // Fallback: return the matched node even if not clickable.
        return matches.firstOrNull()
    }

    companion object {
        const val PREF_NAME = "autoselect_prefs"
        const val KEY_AUTO_MODE = "auto_mode"

        /** Case-insensitive button labels we look for. */
        private val LABELS_SELECT_ALL = listOf("pilih semua", "select all")
        private val LABELS_COPY = listOf("salin", "copy")

        /** Delay between pressing "Select all" and "Copy". */
        private const val CLICK_DELAY_MS = 150L

        /** Minimum gap between two automatic actions, to avoid spamming. */
        private const val ACTION_THROTTLE_MS = 700L
    }
}
