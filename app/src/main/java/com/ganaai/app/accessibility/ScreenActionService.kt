package com.ganaai.app.accessibility

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * On-demand accessibility service that lets Pipo perform real screen actions: scrolling a
 * list, and tapping something by the text the user can see.
 *
 * It does nothing on its own. Accessibility events are ignored and the window is only read
 * inside a call the user asked for, so it cannot observe the screen in the background.
 * Enabling it is a manual step in Android Settings, like every accessibility service.
 */
class ScreenActionService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        if (instance === this) instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    /** Scrolls the focused scrollable container, falling back to the active window. */
    internal fun scroll(forward: Boolean): Boolean {
        val action = if (forward) {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
        } else {
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        }
        return try {
            val root = rootInActiveWindow ?: return false
            val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            when {
                focused != null && focused.performAction(action) -> true
                root.performAction(action) -> true
                else -> scrollFirstScrollable(root, action)
            }
        } catch (_: Exception) {
            false
        }
    }

    /** Taps the first node whose visible text or description contains [target]. */
    internal fun clickByText(target: String): Boolean {
        val needle = target.trim().lowercase()
        if (needle.isEmpty()) return false
        return try {
            val root = rootInActiveWindow ?: return false
            val queue = ArrayDeque<AccessibilityNodeInfo>()
            queue.add(root)
            var visited = 0
            while (queue.isNotEmpty() && visited < MAX_NODES) {
                val node = queue.removeFirst()
                visited++
                val label = (node.text ?: node.contentDescription)?.toString()?.lowercase()
                if (label != null && label.contains(needle) && clickNodeOrAncestor(node)) {
                    return true
                }
                for (index in 0 until node.childCount) {
                    node.getChild(index)?.let { queue.add(it) }
                }
            }
            false
        } catch (_: Exception) {
            false
        }
    }

    private fun scrollFirstScrollable(node: AccessibilityNodeInfo, action: Int): Boolean {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(node)
        var visited = 0
        while (queue.isNotEmpty() && visited < MAX_NODES) {
            val current = queue.removeFirst()
            visited++
            if (current.isScrollable && current.performAction(action)) return true
            for (index in 0 until current.childCount) {
                current.getChild(index)?.let { queue.add(it) }
            }
        }
        return false
    }

    private fun clickNodeOrAncestor(node: AccessibilityNodeInfo): Boolean {
        var current: AccessibilityNodeInfo? = node
        var depth = 0
        while (current != null && depth < MAX_PARENT_DEPTH) {
            if (current.isClickable &&
                current.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            ) {
                return true
            }
            current = current.parent
            depth++
        }
        return false
    }

    companion object {
        private const val MAX_NODES = 400
        private const val MAX_PARENT_DEPTH = 8

        @Volatile
        var instance: ScreenActionService? = null
            private set

        fun isAvailable(): Boolean = instance != null
    }
}
