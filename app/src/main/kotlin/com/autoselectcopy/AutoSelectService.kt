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
import java.util.Collections
import java.util.IdentityHashMap

/**
 * Background Accessibility Service that watches for the system's floating
 * text-selection toolbar.
 *
 * When automatic mode is enabled, the service clicks "Pilih semua"/"Select all",
 * waits 150 ms, and then clicks "Salin"/"Copy". In manual mode it never clicks.
 */
class AutoSelectService : AccessibilityService() {

    private lateinit var handler: Handler
    private lateinit var prefs: SharedPreferences

    /** Prevents repeated events from starting duplicate automatic actions. */
    private var lastActionTimeMs = 0L

    private data class ToolbarAction(
        val windowId: Int?,
        val selectAll: AccessibilityNodeInfo
    )

    /** Cancel a pending click whenever the user changes the mode. */
    private val preferenceListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == KEY_AUTO_MODE) {
            if (::handler.isInitialized) handler.removeCallbacksAndMessages(null)
            lastActionTimeMs = 0L
        }
    }

    override fun onCreate() {
        super.onCreate()
        handler = Handler(Looper.getMainLooper())
        prefs = getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        prefs.registerOnSharedPreferenceChangeListener(preferenceListener)
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        val info = this.serviceInfo ?: AccessibilityServiceInfo()
        info.eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED or
            AccessibilityEvent.TYPE_WINDOWS_CHANGED or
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

        val now = System.currentTimeMillis()
        if (now - lastActionTimeMs < ACTION_THROTTLE_MS) return

        val toolbar = findToolbar() ?: return
        try {
            // Do not schedule Copy unless Select all was actually clicked.
            if (!toolbar.selectAll.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return
            lastActionTimeMs = now

            val windowId = toolbar.windowId
            handler.postDelayed({
                // This check is required in addition to cancelling on preference
                // changes: manual mode must never result in an automatic click.
                if (!isAutoModeEnabled()) return@postDelayed

                // Search the same window, not whichever app happens to be active
                // 150 ms later.
                val copy = findCopy(windowId) ?: return@postDelayed
                try {
                    if (copy.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                        lastActionTimeMs = System.currentTimeMillis()
                    }
                } finally {
                    copy.recycle()
                }
            }, CLICK_DELAY_MS)
        } finally {
            toolbar.selectAll.recycle()
        }
    }

    override fun onInterrupt() {
        if (::handler.isInitialized) handler.removeCallbacksAndMessages(null)
    }

    override fun onDestroy() {
        if (::handler.isInitialized) handler.removeCallbacksAndMessages(null)
        if (::prefs.isInitialized) prefs.unregisterOnSharedPreferenceChangeListener(preferenceListener)
        super.onDestroy()
    }

    private fun isAutoModeEnabled(): Boolean =
        prefs.getBoolean(KEY_AUTO_MODE, false)

    /**
     * Finds a selection toolbar in any accessible window. Floating toolbars can
     * be separate windows, so looking only at rootInActiveWindow is insufficient.
     */
    private fun findToolbar(): ToolbarAction? {
        for (window in windows) {
            val root = window.root ?: continue
            try {
                val action = findToolbarInRoot(root, window.id)
                if (action != null) return action
            } finally {
                root.recycle()
            }
        }

        // Fallback for systems that do not expose the active window in getWindows().
        val activeRoot = rootInActiveWindow ?: return null
        try {
            return findToolbarInRoot(activeRoot, activeRoot.windowId)
        } finally {
            activeRoot.recycle()
        }
    }

    /** Requires both toolbar labels in the same window before clicking anything. */
    private fun findToolbarInRoot(
        root: AccessibilityNodeInfo,
        fallbackWindowId: Int?
    ): ToolbarAction? {
        val selectAll = findActionableNode(root, LABELS_SELECT_ALL) ?: return null
        val copy = findActionableNode(root, LABELS_COPY) ?: run {
            selectAll.recycle()
            return null
        }

        if (!selectAll.isVisibleToUser || !copy.isVisibleToUser) {
            selectAll.recycle()
            copy.recycle()
            return null
        }
        copy.recycle()

        val windowId = selectAll.windowId.takeIf {
            it != UNDEFINED_WINDOW_ID
        } ?: fallbackWindowId
        return ToolbarAction(windowId, selectAll)
    }

    /** Finds Copy only in the window where Select all was clicked. */
    private fun findCopy(windowId: Int?): AccessibilityNodeInfo? {
        if (windowId != null) {
            for (window in windows) {
                if (window.id != windowId) continue
                val root = window.root ?: continue
                try {
                    val copy = findCopyInRoot(root)
                    if (copy != null) return copy
                } finally {
                    root.recycle()
                }
            }
        }

        val activeRoot = rootInActiveWindow ?: return null
        try {
            if (windowId != null && activeRoot.windowId != windowId) return null
            return findCopyInRoot(activeRoot)
        } finally {
            activeRoot.recycle()
        }
    }

    private fun findCopyInRoot(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val copy = findActionableNode(root, LABELS_COPY) ?: return null
        if (!copy.isVisibleToUser) {
            copy.recycle()
            return null
        }
        return copy
    }

    /**
     * Walks the view tree looking for a node whose text or content description
     * matches [labels] case-insensitively. Prefers a clickable node, then a
     * clickable ancestor. The returned node is a copy, so callers can safely
     * recycle the root after the search.
     */
    private fun findActionableNode(
        root: AccessibilityNodeInfo,
        labels: List<String>
    ): AccessibilityNodeInfo? {
        val stack = ArrayDeque<AccessibilityNodeInfo>().apply { add(root) }
        val matches = ArrayDeque<AccessibilityNodeInfo>()
        val temporaryNodes = Collections.newSetFromMap(
            IdentityHashMap<AccessibilityNodeInfo, Boolean>()
        )

        try {
            while (stack.isNotEmpty()) {
                val node = stack.removeFirst()
                val text = (node.text?.toString() ?: node.contentDescription?.toString())
                    ?.lowercase()
                    ?.trim()
                if (text != null && labels.any { it == text }) {
                    matches.addLast(node)
                }

                for (i in 0 until node.childCount) {
                    val child = node.getChild(i)
                    if (child != null && child !== root) {
                        temporaryNodes.add(child)
                        stack.addLast(child)
                    }
                }
            }

            var result: AccessibilityNodeInfo? = null

            // Priority 1: a node that is itself clickable.
            for (node in matches) {
                if (node.isClickable) {
                    result = AccessibilityNodeInfo(node)
                    break
                }
            }

            // Priority 2: the nearest clickable ancestor.
            if (result == null) {
                for (node in matches) {
                    var parent = node.parent
                    while (parent != null) {
                        if (parent !== root) temporaryNodes.add(parent)
                        if (parent.isClickable) {
                            result = AccessibilityNodeInfo(parent)
                            break
                        }
                        parent = parent.parent
                    }
                    if (result != null) break
                }
            }

            // Fallback: return the matched node even if it is not clickable.
            if (result == null) {
                matches.firstOrNull()?.let { result = AccessibilityNodeInfo(it) }
            }
            return result
        } finally {
            for (node in temporaryNodes) node.recycle()
        }
    }

    companion object {
        const val PREF_NAME = "autoselect_prefs"
        const val KEY_AUTO_MODE = "auto_mode"

        private val LABELS_SELECT_ALL = listOf("pilih semua", "select all")
        private val LABELS_COPY = listOf("salin", "copy")

        private const val CLICK_DELAY_MS = 150L
        private const val ACTION_THROTTLE_MS = 700L
        /** AccessibilityWindowInfo.UNDEFINED_WINDOW_ID is hidden from the SDK. */
        private const val UNDEFINED_WINDOW_ID = -1
    }
}
