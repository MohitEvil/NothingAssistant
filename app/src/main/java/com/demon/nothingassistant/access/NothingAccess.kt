package com.demon.nothingassistant.access

import kotlinx.coroutines.launch
import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ComponentName
import android.content.Context
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

/**
 * Optional screen control. Everything goes through accessibility node actions (click, scroll, set text),
 * which are applied straight to the app's views, so a stray touch from the user cannot cancel them.
 * Gestures are only a last resort. The service acts on voice commands only and keeps nothing it reads.
 */
class NothingAccess : AccessibilityService() {

    companion object {
        @Volatile
        var instance: NothingAccess? = null
            private set

        /** True once the user has switched the service on in Android's Accessibility settings. */
        fun isEnabled(ctx: Context): Boolean {
            if (instance != null) return true
            val flat = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
            val me = ComponentName(ctx, NothingAccess::class.java).flattenToString()
            return flat.split(':').any { it.equals(me, ignoreCase = true) }
        }

        fun norm(s: CharSequence?): String = s?.toString()?.lowercase()?.filter { it.isLetterOrDigit() }.orEmpty()
    }

    override fun onServiceConnected() {
        instance = this
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default).launch {
            com.demon.nothingassistant.priv.AutoGrant.keepAssistant(applicationContext, 4)
        }
    }

    // ---- Screen events: the loop wakes when the screen changes instead of sleeping a fixed time ----
    @Volatile var eventCount = 0L
        private set
    @Volatile private var lastEventAt = 0L

    /** Event count taken the moment the last action (tap, key, text, launch) was sent: [settle] measures from here. */
    @Volatile var actMark = 0L
        private set

    /** Counts pages and windows that opened: a press that led somewhere, not just a list that moved. */
    @Volatile var windowCount = 0L
        private set

    private var lastVolumeDown = 0L

    /** Volume down pressed twice quickly stops whatever job is running. At any other time the keys are left alone. */
    override fun onKeyEvent(event: android.view.KeyEvent): Boolean {
        if (event.keyCode != android.view.KeyEvent.KEYCODE_VOLUME_DOWN || !com.demon.nothingassistant.service.TaskBlob.showing) return false
        if (event.action != android.view.KeyEvent.ACTION_DOWN || event.repeatCount > 0) return false
        if (event.eventTime - lastVolumeDown < 700) {
            lastVolumeDown = 0
            com.demon.nothingassistant.service.TaskBlob.onStop()
            return true
        }
        lastVolumeDown = event.eventTime
        return false
    }

    private val ticks = kotlinx.coroutines.flow.MutableSharedFlow<Long>(
        replay = 0, extraBufferCapacity = 1, onBufferOverflow = kotlinx.coroutines.channels.BufferOverflow.DROP_OLDEST
    )

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || event.packageName == packageName) return // our own windows (panel, bubble) are not the app being driven
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) windowCount++
        eventCount++
        lastEventAt = android.os.SystemClock.uptimeMillis()
        rootsAt = 0L // anything read before this event is stale
        ticks.tryEmit(eventCount)
    }

    /** Suspends until the screen reports another event after [seen], or [ms] pass. Returns at once if one already happened. */
    suspend fun awaitChange(seen: Long, ms: Long) {
        if (ms <= 0 || eventCount != seen) return
        kotlinx.coroutines.withTimeoutOrNull(ms) { ticks.first { it != seen } }
    }

    /**
     * Returns as soon as the screen has changed and then been quiet for [quietMs] (the page finished loading or animating),
     * or when nothing has happened at all within [firstEventMs], or after [maxMs]. [since] is the event count from just before the action.
     * It wakes on the event itself, so a quick tap on a fast screen returns in about [quietMs]; a busy screen is waited for, up to [maxMs].
     */
    suspend fun awaitSettled(since: Long = eventCount, maxMs: Long = 1500, quietMs: Long = 120, firstEventMs: Long = 320) {
        val t0 = android.os.SystemClock.uptimeMillis()
        while (eventCount == since) {
            val left = firstEventMs - (android.os.SystemClock.uptimeMillis() - t0)
            if (left <= 0) return
            awaitChange(since, left)
        }
        while (true) {
            val now = android.os.SystemClock.uptimeMillis()
            val total = maxMs - (now - t0)
            val quietLeft = quietMs - (now - lastEventAt)
            if (total <= 0 || quietLeft <= 0) return
            awaitChange(eventCount, minOf(quietLeft, total))
        }
    }

    /** Called by every action: remembers where the event count stood, so a later [settle] knows what is new. */
    internal fun markAct() { actMark = eventCount }

    override fun onInterrupt() {}

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        if (instance === this) instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    // ---- Reading the screen ----

    /**
     * App windows on screen, front-most first, never our own. Keyboard and system-bar windows are left out
     * (unless they are the active window, e.g. the notification shade), so the first entry is the real app in front.
     */
    private var rootsAt = 0L
    private var rootsCache: List<AccessibilityNodeInfo> = emptyList()

    /** Forget the quick copy of the screen: called after every action, so the next look is always fresh. */
    fun fresh() { rootsAt = 0L; markAct() }

    private fun roots(includeOwn: Boolean = false): List<AccessibilityNodeInfo> {
        // Polling loops ask many times a second; one refreshed copy is good for under a fifth of a second, and any screen event throws it away.
        val nowMs = android.os.SystemClock.uptimeMillis()
        if (!includeOwn && nowMs - rootsAt < 180 && rootsCache.isNotEmpty()) return rootsCache
        val out = ArrayList<AccessibilityNodeInfo>()
        runCatching {
            val ws = (windows ?: emptyList()).sortedWith(compareByDescending<android.view.accessibility.AccessibilityWindowInfo> { it.isActive }.thenByDescending { it.layer })
            for (w in ws) {
                if (w.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_INPUT_METHOD) continue
                val r = w.root ?: continue
                val pkg = r.packageName?.toString().orEmpty()
                if (!includeOwn && pkg == packageName) continue
                if (pkg == "com.android.systemui" && !w.isActive) continue
                out.add(r)
            }
        }
        if (out.isEmpty()) {
            rootInActiveWindow?.let { if (includeOwn || it.packageName != packageName) out.add(it) }
        }
        // Pull a fresh copy: a cached tree is how things that just loaded stay "invisible".
        for (r in out) runCatching { r.refresh() }
        if (!includeOwn) { rootsCache = out; rootsAt = android.os.SystemClock.uptimeMillis() }
        return out
    }

    private inline fun walk(root: AccessibilityNodeInfo, limit: Int = 2500, visit: (AccessibilityNodeInfo) -> Boolean) {
        val stack = ArrayDeque<AccessibilityNodeInfo>()
        stack.addLast(root)
        var seen = 0
        while (stack.isNotEmpty() && seen < limit) {
            val n = stack.removeFirst()
            seen++
            if (visit(n)) return
            for (i in 0 until n.childCount) n.getChild(i)?.let { stack.addLast(it) }
        }
    }

    private fun labelOf(n: AccessibilityNodeInfo): String =
        norm(n.text).ifEmpty { norm(n.contentDescription) }.ifEmpty { norm(n.hintText) }

    /** Best visible node whose text or description is (or contains) one of [labels]. Exact matches win. */
    fun find(labels: List<String>): AccessibilityNodeInfo? {
        val wanted = com.demon.nothingassistant.action.Synonyms.expand(labels).map { norm(it) }.filter { it.isNotEmpty() }.distinct()
        var best: AccessibilityNodeInfo? = null
        var bestScore = 0
        for (r in roots()) {
            walk(r) { n ->
                if (n.isVisibleToUser) {
                    val l = labelOf(n)
                    if (l.isNotEmpty()) {
                        for (w in wanted) {
                            val base = when {
                                l == w -> 3
                                l.startsWith(w) -> 2
                                l.contains(w) && l.length < w.length + 24 -> 1
                                else -> 0
                            }
                            if (base > 0) {
                                // Among equally good text matches, the thing that can really be pressed wins over a plain label or a field,
                                // so "Display" taps the Display row, not the page title that happens to say Display.
                                val bonus = (if (n.isClickable || pressableAbove(n)) 3 else 0) + (if (n.isEnabled) 1 else 0) - (if (n.isEditable) 2 else 0)
                                val score = base * 10 + bonus
                                if (score > bestScore) { best = n; bestScore = score }
                            }
                        }
                    }
                }
                bestScore >= 34
            }
            if (bestScore >= 34) break
        }
        return best
    }

    /** Waits until one of [labels] shows up: looks at once, then again on every screen event (and at least every 150 ms). */
    suspend fun waitFind(labels: List<String>, timeoutMs: Long = 2500): AccessibilityNodeInfo? {
        val end = android.os.SystemClock.uptimeMillis() + timeoutMs
        while (true) {
            val seen = eventCount
            find(labels)?.let { return it }
            val left = end - android.os.SystemClock.uptimeMillis()
            if (left <= 0) return null
            awaitChange(seen, minOf(left, 150))
        }
    }

    /** Scrolls the first scrollable list until [labels] appears: forward first, then back, so a long page is searched directly. */
    suspend fun scrollToFind(labels: List<String>, maxScrolls: Int = 16): AccessibilityNodeInfo? {
        find(labels)?.let { return it }
        for (forward in listOf(true, false)) {
            var stuck = 0
            repeat(maxScrolls) {
                val moved = scrollStep(forward)
                find(labels)?.let { return it }
                if (!moved && ++stuck >= 1) return@repeat
            }
        }
        return find(labels)
    }

    private fun findScrollable(): AccessibilityNodeInfo? {
        var best: AccessibilityNodeInfo? = null
        var bestArea = 0
        val r = Rect()
        for (root in roots()) {
            walk(root) { n ->
                if (n.isScrollable && n.isVisibleToUser) {
                    n.getBoundsInScreen(r)
                    val a = r.width() * r.height()
                    if (a > bestArea) { best = n; bestArea = a }
                }
                false
            }
        }
        return best
    }

    /** One scroll step, checked: uses the page's own scroll action, then a drag inside the scroll area. False only when the page really did not move. */
    suspend fun scrollStep(forward: Boolean): Boolean {
        val dir = if (forward) "down" else "up"
        val before = signature()
        val c0 = eventCount
        if (scrollDirNode(dir)) {
            awaitSettled(c0, maxMs = 420, quietMs = 90, firstEventMs = 200)
            if (signature() != before) return true
        }
        val c1 = eventCount
        swipe(if (forward) "up" else "down")
        awaitSettled(c1, maxMs = 600, quietMs = 100, firstEventMs = 300)
        return signature() != before
    }

    /** Text currently visible on screen, top to bottom, without duplicates. */
    fun visibleText(limit: Int = 40): List<String> {
        val seen = LinkedHashSet<String>()
        for (r in roots()) {
            walk(r) { n ->
                if (n.isVisibleToUser) {
                    val t = n.text?.toString()?.trim()
                    if (!t.isNullOrEmpty() && t.length < 160) seen.add(t)
                }
                seen.size >= limit
            }
        }
        return seen.toList()
    }

    /**
     * What [pkg] is showing, top to bottom. Descriptions count too: weather apps often draw their numbers and only describe them.
     */
    fun wordsIn(pkg: String, limit: Int = 120): List<String> {
        val found = ArrayList<Pair<android.graphics.Rect, String>>()
        for (r in roots()) {
            if (r.packageName?.toString() != pkg) continue
            walk(r) { n ->
                if (n.isVisibleToUser) {
                    val t = (n.text ?: n.contentDescription)?.toString()?.trim()
                    if (!t.isNullOrEmpty() && t.length < 160) found.add(android.graphics.Rect().also { n.getBoundsInScreen(it) } to t)
                }
                found.size >= limit
            }
        }
        return found.sortedWith(compareBy({ it.first.top }, { it.first.left })).map { it.second }.distinct()
    }

    // ---- Acting ----

    /** Clicks the node, or the nearest clickable parent. Falls back to a tap gesture if nothing is clickable. */
    fun click(n: AccessibilityNodeInfo): Boolean {
        fresh()
        var c: AccessibilityNodeInfo? = n
        var i = 0
        while (c != null && i < 7) {
            // A parent that holds many separate buttons is a container, not the thing asked for: pressing it would hit something else.
            if (c.isClickable && c.isEnabled && (c === n || countClickable(c, 0) < 4) && c.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
            c = c.parent
            i++
        }
        return tapCentre(n)
    }

    /** True when one of the few parents above [n] is a button/row of its own (not a container of many buttons). */
    private fun pressableAbove(n: AccessibilityNodeInfo): Boolean {
        var p = n.parent
        var i = 0
        while (p != null && i < 4) {
            if (p.isClickable && p.isEnabled && countClickable(p, 0) < 4) return true
            p = p.parent
            i++
        }
        return false
    }

    private fun countClickable(n: AccessibilityNodeInfo, depth: Int): Int {
        if (depth > 4) return 0
        var k = 0
        for (i in 0 until n.childCount) {
            val ch = n.getChild(i) ?: continue
            if (ch.isClickable && ch.isVisibleToUser) k++
            if (k >= 4) return k
            k += countClickable(ch, depth + 1)
            if (k >= 4) return k
        }
        return k
    }

    /**
     * Clicks, then checks that the screen really changed. If the node action did nothing (common with custom rows),
     * taps the real position with a gesture. [expectChange] false skips the check (toggles that leave the page as is).
     */
    suspend fun clickSure(n: AccessibilityNodeInfo, expectChange: Boolean = true): Boolean {
        val before = signature()
        val stateBefore = runCatching { n.isChecked to n.isSelected }.getOrNull()
        val first = click(n)
        delay(450)
        if (!expectChange) return first
        val changed = signature() != before ||
            runCatching { n.refresh(); (n.isChecked to n.isSelected) != stateBefore }.getOrDefault(false)
        if (changed) return true
        val c = centre(n) ?: return first
        tapAt(c.first, c.second)
        delay(450)
        return true
    }

    /**
     * Clicks and then LOOKS: polls for up to ~0.9 s for the screen (or the control's checked/selected state) to change.
     * If nothing changes, taps the control's real position once, but only if it is still where it was (so a slow page is never tapped twice by mistake).
     * Returns 1 = something changed, 0 = nothing visibly changed, -1 = the click could not be made at all.
     */
    suspend fun clickChecked(n: AccessibilityNodeInfo): Int {
        val before = signature()
        val state0 = runCatching { n.isChecked to n.isSelected }.getOrNull()
        val where = Rect().also { n.getBoundsInScreen(it) }
        val sw0 = switchState(n)
        val c0 = eventCount
        if (!click(n)) return -1
        suspend fun changed(ms: Long, since: Long): Boolean {
            awaitSettled(since = since, maxMs = ms + 350, quietMs = 120, firstEventMs = ms.coerceAtMost(450))
            if (signature() != before) return true
            if (runCatching { n.refresh(); (n.isChecked to n.isSelected) != state0 }.getOrDefault(false)) return true
            return sw0 != null && switchState(n) != sw0
        }
        if (changed(650, c0)) return 1
        // A switch row that shows no change is left alone: tapping it again could flip it back.
        if (sw0 != null) return 0
        val still = runCatching { n.refresh() && n.isVisibleToUser && Rect().also { n.getBoundsInScreen(it) } == where }.getOrDefault(false)
        if (!still) return 0
        val c = centre(n) ?: return 0
        val c1 = eventCount
        tapAt(c.first, c.second)
        return if (changed(650, c1)) 1 else 0
    }

    private fun tapCentre(n: AccessibilityNodeInfo): Boolean {
        val r = Rect()
        n.getBoundsInScreen(r)
        if (r.isEmpty) return false
        com.demon.nothingassistant.service.TaskBlob.clear(r.exactCenterX(), r.exactCenterY())
        val path = Path().apply { moveTo(r.exactCenterX(), r.exactCenterY()) }
        val g = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, 60)).build()
        return dispatchGesture(g, null, null)
    }

    /** On/off state of the switch that belongs to this label (itself, a child, or a sibling in the same row). */
    fun switchState(n: AccessibilityNodeInfo): Boolean? {
        var c: AccessibilityNodeInfo? = n
        repeat(4) {
            val s = c ?: return null
            checkable(s, 0)?.let { return it.isChecked }
            c = s.parent
        }
        return null
    }

    private fun checkable(n: AccessibilityNodeInfo, depth: Int): AccessibilityNodeInfo? {
        if (n.isCheckable) return n
        val cn = n.className?.toString().orEmpty()
        if (cn.contains("Switch") || cn.contains("CheckBox") || cn.contains("ToggleButton")) return n
        if (depth >= 4) return null
        for (i in 0 until n.childCount) {
            n.getChild(i)?.let { ch -> checkable(ch, depth + 1)?.let { return it } }
        }
        return null
    }

    fun setText(value: String): Boolean {
        fresh()
        var field: AccessibilityNodeInfo? = null
        for (r in roots()) {
            r.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.let { if (it.isEditable) field = it }
            if (field != null) break
            walk(r) { n ->
                if (n.isEditable && n.isVisibleToUser) { field = n; true } else false
            }
            if (field != null) break
        }
        val f = field ?: return false
        f.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value) }
        if (f.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) return true
        // Some boxes refuse SET_TEXT: paste instead.
        return runCatching {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
            cm.setPrimaryClip(android.content.ClipData.newPlainText("text", value))
            f.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            f.performAction(AccessibilityNodeInfo.ACTION_PASTE)
        }.getOrDefault(false)
    }

    fun global(action: Int): Boolean { fresh(); return performGlobalAction(action) }

    // ---- Understanding the screen ----

    class Screen(val app: String, val texts: List<String>, val buttons: List<String>, val fields: List<String>)

    /** Label of the app in front, e.g. "Settings" or "Chrome". */
    fun frontApp(): String {
        val pkg = roots().firstOrNull()?.packageName?.toString() ?: return ""
        return runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)
    }

    /** A summary of what is on screen: text, tappable things and text boxes. */
    fun describeScreen(): Screen {
        val texts = LinkedHashSet<String>()
        val buttons = LinkedHashSet<String>()
        val fields = LinkedHashSet<String>()
        for (r in roots()) {
            walk(r) { n ->
                if (n.isVisibleToUser) {
                    val t = n.text?.toString()?.trim().orEmpty()
                    val d = n.contentDescription?.toString()?.trim().orEmpty()
                    val label = t.ifEmpty { d }
                    if (n.isEditable) {
                        fields.add(label.ifEmpty { n.hintText?.toString().orEmpty() }.ifEmpty { "text box" })
                    } else if (label.isNotEmpty() && label.length < 60 && (n.isClickable || n.isCheckable)) {
                        buttons.add(label)
                    } else if (t.isNotEmpty() && t.length < 160) {
                        texts.add(t)
                    }
                }
                false
            }
        }
        return Screen(frontApp(), texts.toList(), buttons.toList(), fields.toList())
    }

    /** First visible text box, preferring one that looks like a search field. */
    fun findEditable(): AccessibilityNodeInfo? {
        var first: AccessibilityNodeInfo? = null
        var search: AccessibilityNodeInfo? = null
        for (r in roots()) {
            walk(r) { n ->
                if (n.isEditable && n.isVisibleToUser) {
                    if (first == null) first = n
                    val l = (n.text?.toString().orEmpty() + n.hintText + n.contentDescription).lowercase()
                    if (search == null && l.contains("search")) search = n
                }
                false
            }
        }
        return search ?: first
    }

    /** "at the top", "in the middle on the right", ... */
    fun where(n: AccessibilityNodeInfo): String {
        val r = Rect()
        n.getBoundsInScreen(r)
        val dm = resources.displayMetrics
        val y = r.centerY().toFloat() / dm.heightPixels
        val x = r.centerX().toFloat() / dm.widthPixels
        val v = when { y < 0.25f -> "at the top"; y > 0.75f -> "at the bottom"; else -> "in the middle" }
        val h = when { x < 0.33f -> " on the left"; x > 0.66f -> " on the right"; else -> "" }
        return v + h
    }

    /** A drag from one point to another (scrolling, pulling a shade, moving a slider). */
    fun swipeXY(x1: Float, y1: Float, x2: Float, y2: Float, ms: Long = 320): Boolean {
        fresh()
        com.demon.nothingassistant.service.TaskBlob.clear(x1, y1); com.demon.nothingassistant.service.TaskBlob.clear(x2, y2)
        val path = Path().apply { moveTo(x1, y1); lineTo(x2, y2) }
        val g = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, ms)).build()
        return dispatchGesture(g, null, null)
    }

    /** System buttons by name: back, home, recents, notifications, quick_settings, power_menu, lock, screenshot. */
    fun globalByName(name: String): Boolean = when (name.lowercase().replace(' ', '_')) {
        "back" -> performGlobalAction(GLOBAL_ACTION_BACK)
        "home" -> performGlobalAction(GLOBAL_ACTION_HOME)
        "recents" -> performGlobalAction(GLOBAL_ACTION_RECENTS)
        "notifications" -> performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
        "quick_settings" -> performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)
        "power_menu" -> performGlobalAction(GLOBAL_ACTION_POWER_DIALOG)
        "lock" -> if (android.os.Build.VERSION.SDK_INT >= 28) performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN) else false
        "screenshot" -> if (android.os.Build.VERSION.SDK_INT >= 28) performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT) else false
        else -> false
    }

    fun tapAt(x: Float, y: Float): Boolean {
        fresh()
        com.demon.nothingassistant.service.TaskBlob.clear(x, y)
        val path = Path().apply { moveTo(x, y) }
        val g = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, 60)).build()
        return dispatchGesture(g, null, null)
    }

    // ---- More ways to act ----

    fun frontPackage(): String = roots().firstOrNull()?.packageName?.toString().orEmpty()

    /** True if the screen has any app window (ours excluded) from [pkg]. */
    fun hasPackage(pkg: String): Boolean = roots().any { it.packageName?.toString() == pkg }

    /** Long press: the node's own long-click action (cannot be cancelled by a touch), else a held gesture. */
    fun longClick(n: AccessibilityNodeInfo, holdMs: Long = 800): Boolean {
        var c: AccessibilityNodeInfo? = n
        var i = 0
        while (c != null && i < 7) {
            if (c.isLongClickable && c.isEnabled && c.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK)) return true
            c = c.parent
            i++
        }
        val r = Rect()
        n.getBoundsInScreen(r)
        return holdAt(r.exactCenterX(), r.exactCenterY(), holdMs)
    }

    fun holdAt(x: Float, y: Float, ms: Long): Boolean {
        fresh()
        com.demon.nothingassistant.service.TaskBlob.clear(x, y)
        val path = Path().apply { moveTo(x, y) }
        return dispatchGesture(GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, ms)).build(), null, null)
    }

    /** Two quick taps in the same place. */
    fun doubleTapAt(x: Float, y: Float): Boolean {
        fresh()
        com.demon.nothingassistant.service.TaskBlob.clear(x, y)
        val b = GestureDescription.Builder()
        b.addStroke(GestureDescription.StrokeDescription(Path().apply { moveTo(x, y) }, 0, 40))
        b.addStroke(GestureDescription.StrokeDescription(Path().apply { moveTo(x, y) }, 140, 40))
        return dispatchGesture(b.build(), null, null)
    }

    fun centre(n: AccessibilityNodeInfo): Pair<Float, Float>? {
        val r = Rect()
        n.getBoundsInScreen(r)
        return if (r.isEmpty) null else r.exactCenterX() to r.exactCenterY()
    }

    fun swipe(dir: String): Boolean {
        val dm = resources.displayMetrics
        // Swipe inside the biggest scrollable area when there is one, else inside the app window (never the status bar or gesture bar).
        val area = Rect()
        val sc = scrollables().firstOrNull()
        if (sc != null) sc.getBoundsInScreen(area) else area.set(0, (dm.heightPixels * 0.08f).toInt(), dm.widthPixels, (dm.heightPixels * 0.90f).toInt())
        if (area.width() < 100 || area.height() < 100) area.set(0, (dm.heightPixels * 0.08f).toInt(), dm.widthPixels, (dm.heightPixels * 0.90f).toInt())
        val l = area.left + area.width() * 0.18f
        val r = area.left + area.width() * 0.82f
        val t = area.top + area.height() * 0.25f
        val b = area.top + area.height() * 0.75f
        val cx = area.exactCenterX()
        val cy = area.exactCenterY()
        val (x1, y1, x2, y2) = when (dir) {
            "left" -> listOf(r, cy, l, cy)
            "right" -> listOf(l, cy, r, cy)
            "up" -> listOf(cx, b, cx, t)
            else -> listOf(cx, t, cx, b)
        }
        val path = Path().apply { moveTo(x1, y1); lineTo(x2, y2) }
        return dispatchGesture(GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, 260)).build(), null, null)
    }

    /** Pinch: two fingers moving apart (zoom in) or together (zoom out). */
    fun pinch(zoomIn: Boolean): Boolean {
        val dm = resources.displayMetrics
        val cx = dm.widthPixels / 2f
        val cy = dm.heightPixels / 2f
        val near = dm.widthPixels * 0.06f
        val far = dm.widthPixels * 0.30f
        val (a, b) = if (zoomIn) near to far else far to near
        val p1 = Path().apply { moveTo(cx - a, cy); lineTo(cx - b, cy) }
        val p2 = Path().apply { moveTo(cx + a, cy); lineTo(cx + b, cy) }
        val g = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(p1, 0, 350))
            .addStroke(GestureDescription.StrokeDescription(p2, 0, 350))
            .build()
        return dispatchGesture(g, null, null)
    }

    /** Select all / copy / paste / cut in the focused text box. */
    fun clip(op: String): Boolean {
        var f: AccessibilityNodeInfo? = null
        for (r in roots()) {
            f = r.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: r.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY)
            if (f != null) break
        }
        val node = f ?: findEditable() ?: return false
        return when (op) {
            "select_all" -> {
                val len = node.text?.length ?: 0
                val args = Bundle().apply {
                    putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, 0)
                    putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, len)
                }
                node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, args)
            }
            "copy" -> node.performAction(AccessibilityNodeInfo.ACTION_COPY)
            "paste" -> node.performAction(AccessibilityNodeInfo.ACTION_PASTE)
            else -> node.performAction(AccessibilityNodeInfo.ACTION_CUT)
        }
    }

    /** The keyboard's Enter / Search / Send key for the focused text box. */
    fun imeEnter(): Boolean {
        val f = roots().firstNotNullOfOrNull { it.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) } ?: findEditable() ?: return false
        return f.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
    }

    suspend fun scrollEdge(top: Boolean): Boolean {
        var any = false
        var stuck = 0
        repeat(30) {
            if (scrollStep(!top)) { any = true; stuck = 0 } else { stuck++; if (stuck >= 2) return any }
        }
        return any
    }

    /** The search field, or the icon/button that opens one. Second value is true when it is already a text box. */
    fun findSearchTrigger(): Pair<AccessibilityNodeInfo, Boolean>? {
        findEditable()?.let { e ->
            val l = (e.text?.toString().orEmpty() + e.hintText + e.contentDescription).lowercase()
            if (l.contains("search") || l.contains("find")) return e to true
        }
        var best: AccessibilityNodeInfo? = null
        var bestScore = 0
        for (r in roots()) {
            walk(r) { n ->
                if (n.isVisibleToUser && !n.isEditable) {
                    val l = labelOf(n)
                    if (l.isNotEmpty() && l.length < 40 && (l.contains("search") || l == "find")) {
                        var clickable = false
                        var c: AccessibilityNodeInfo? = n
                        repeat(4) { if (c != null && c!!.isClickable) clickable = true; c = c?.parent }
                        if (clickable) {
                            val score = if (l == "search") 3 else if (l.startsWith("search")) 2 else 1
                            if (score > bestScore) { best = n; bestScore = score }
                        }
                    }
                }
                false
            }
        }
        best?.let { return it to false }
        findEditable()?.let { return it to true }
        return null
    }

    /** The text box of an open chat: prefers "Message"/"Type"/"Reply" hints, avoids search fields, then the lowest box on screen. */
    fun findMessageBox(): AccessibilityNodeInfo? {
        val list = ArrayList<Pair<Int, AccessibilityNodeInfo>>()
        val r = Rect()
        for (root in roots()) {
            walk(root) { n ->
                if (n.isEditable && n.isVisibleToUser) {
                    val l = (n.text?.toString().orEmpty() + " " + n.hintText + " " + n.contentDescription).lowercase()
                    n.getBoundsInScreen(r)
                    var score = r.centerY() / 10
                    if (Regex("message|type|write|reply|say something|chat").containsMatchIn(l)) score += 1000
                    if (l.contains("search")) score -= 2000
                    list.add(score to n)
                }
                false
            }
        }
        return list.maxByOrNull { it.first }?.second
    }

    suspend fun waitMessageBox(ms: Long = 2500): AccessibilityNodeInfo? {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            findMessageBox()?.let { return it }
            delay(80)
        }
        return null
    }

    /** A visible editable field (the one to type into), after a short wait. */
    suspend fun waitEditable(ms: Long = 1500): AccessibilityNodeInfo? {
        val end = android.os.SystemClock.uptimeMillis() + ms
        while (true) {
            val seen = eventCount
            findEditable()?.let { return it }
            val left = end - android.os.SystemClock.uptimeMillis()
            if (left <= 0) return null
            awaitChange(seen, minOf(left, 150))
        }
    }

    /** Best on-screen text matching [query]: exact beats starts-with beats contains; the text box itself is ignored. */
    fun bestMatch(query: String): AccessibilityNodeInfo? {
        val q = norm(query)
        if (q.isEmpty()) return null
        var best: AccessibilityNodeInfo? = null
        var bestScore = 0.0
        val skip = setOf("search", "cancel", "clear", "back", "close", "voicesearch", "searchforq", "all", "chats", "people")
        for (r in roots()) {
            walk(r) { n ->
                if (n.isVisibleToUser && !n.isEditable) {
                    val l = norm(n.text).ifEmpty { norm(n.contentDescription) }
                    if (l.isNotEmpty() && l !in skip) {
                        var sc = when {
                            l == q -> 1.0
                            l.startsWith(q) -> 0.9
                            l.contains(q) && !l.startsWith("searchfor") -> 0.7
                            else -> 0.0
                        }
                        if (sc == 0.0 && l.length <= 40) {
                            val d = com.demon.nothingassistant.action.Fuzzy.similarity(q, l)
                            if (d >= 0.6) sc = d * 0.8
                        }
                        if (sc > bestScore) { best = n; bestScore = sc }
                    }
                }
                false
            }
        }
        return if (bestScore >= 0.5) best else null
    }

    /** The send / submit button next to a message box. */
    fun findSend(): AccessibilityNodeInfo? {
        find(listOf("Send", "Send message", "Send button", "Post", "Submit"))?.let { return it }
        return null
    }

    /** The camera shutter: by label first, otherwise the round clickable thing nearest the bottom centre. */
    fun findShutter(): AccessibilityNodeInfo? {
        find(listOf("Shutter", "Shutter button", "Take photo", "Take picture", "Capture", "Take a photo", "Camera shutter", "Photo"))?.let { return it }
        val dm = resources.displayMetrics
        var best: AccessibilityNodeInfo? = null
        var bestD = Float.MAX_VALUE
        val r = Rect()
        for (root in roots()) {
            walk(root) { n ->
                if (n.isVisibleToUser && n.isClickable && n.isEnabled) {
                    n.getBoundsInScreen(r)
                    val w = r.width()
                    val wantMin = dm.density * 48
                    val wantMax = dm.density * 160
                    if (r.centerY() > dm.heightPixels * 0.72f && w in wantMin.toInt()..wantMax.toInt() && r.height() in wantMin.toInt()..wantMax.toInt()) {
                        val d = Math.abs(r.centerX() - dm.widthPixels / 2f)
                        if (d < dm.widthPixels * 0.18f && d < bestD) { best = n; bestD = d }
                    }
                }
                false
            }
        }
        return best
    }

    suspend fun waitSearch(ms: Long): Pair<AccessibilityNodeInfo, Boolean>? {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            findSearchTrigger()?.let { return it }
            delay(70)
        }
        return null
    }

    suspend fun waitShutter(ms: Long): AccessibilityNodeInfo? {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            findShutter()?.let { return it }
            delay(100)
        }
        return null
    }

    /** The first tappable result under the search box. */
    fun firstResult(): AccessibilityNodeInfo? {
        val field = findEditable()
        val fr = Rect()
        field?.getBoundsInScreen(fr)
        val top = if (field != null) fr.bottom else 0
        var best: AccessibilityNodeInfo? = null
        var bestY = Int.MAX_VALUE
        val r = Rect()
        for (root in roots()) {
            walk(root) { n ->
                if (n.isVisibleToUser && !n.isEditable && n.isClickable && n.isEnabled) {
                    n.getBoundsInScreen(r)
                    if (r.top >= top - 4 && r.top < bestY && (n.text?.isNotEmpty() == true || n.contentDescription?.isNotEmpty() == true || n.childCount > 0)) {
                        best = n; bestY = r.top
                    }
                }
                false
            }
        }
        return best
    }

    /** The first real content row under the top bar (a video, a song, a result), not a chip or toolbar button. */
    fun firstBigResult(): AccessibilityNodeInfo? {
        val dm = resources.displayMetrics
        val h = dm.heightPixels
        val w = dm.widthPixels
        val list = candidates().filter { it.clickable && !it.editable && it.hit.top > h * 0.11f && it.hit.height() >= h * 0.05f && it.hit.width() >= w * 0.45f }
        val top = list.minByOrNull { it.hit.top } ?: return null
        return list.filter { it.hit.top - top.hit.top < 40 }.minByOrNull { it.hit.width() * it.hit.height() }?.node
    }

    // ---- Candidates: everything visible, with what it says and where it is ----

    class Cand(
        val node: AccessibilityNodeInfo,
        val label: String,
        val rect: Rect,
        /** Area that responds to a tap: the nearest clickable parent, or the node itself. */
        val hit: Rect,
        val clickable: Boolean,
        val checkable: Boolean,
        val editable: Boolean,
        /** Other names for it: tooltip, state, pane title, the view id ("send_button" -> "send button"). */
        val alts: List<String> = emptyList()
    )

    /** Every visible labelled or tappable thing on screen (assistant's own windows excluded), without duplicates. */
    fun candidates(): List<Cand> {
        val out = ArrayList<Cand>()
        val seen = HashSet<String>()
        for (r in roots()) {
            walk(r) { n ->
                if (n.isVisibleToUser) {
                    val label0 = (n.text?.toString()?.takeIf { it.isNotBlank() } ?: n.contentDescription?.toString()?.takeIf { it.isNotBlank() } ?: n.hintText?.toString()).orEmpty().trim().replace('\n', ' ').take(200)
                    val alts = ArrayList<String>()
                    runCatching { n.tooltipText?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { alts.add(it) } }
                    runCatching { n.paneTitle?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { alts.add(it) } }
                    runCatching { n.stateDescription?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { alts.add(it) } }
                    // Text lives in a description AND the text field sometimes: keep both searchable.
                    if (n.text != null && n.contentDescription != null && n.text.toString() != n.contentDescription.toString()) alts.add(n.contentDescription.toString().trim().take(120))
                    n.viewIdResourceName?.substringAfterLast('/')?.replace('_', ' ')?.trim()?.takeIf { it.length in 2..30 }?.let { alts.add(it) }
                    val label = label0.ifBlank { alts.firstOrNull().orEmpty() }
                    val cls = n.className?.toString().orEmpty()
                    val check = n.isCheckable || cls.contains("Switch") || cls.contains("CheckBox") || cls.contains("ToggleButton") || cls.contains("RadioButton")
                    var hit: AccessibilityNodeInfo = n
                    var clickable = n.isClickable
                    if (!clickable) {
                        var p = n.parent
                        var i = 0
                        while (p != null && i < 6) {
                            if (p.isClickable && countClickable(p, 0) < 4) { hit = p; clickable = true; break }
                            p = p.parent
                            i++
                        }
                    }
                    if ((label.isNotEmpty() || clickable || check || n.isEditable) && true) {
                        val rc = Rect()
                        n.getBoundsInScreen(rc)
                        val hr = Rect()
                        hit.getBoundsInScreen(hr)
                        if (!rc.isEmpty && !hr.isEmpty && seen.add(label.lowercase() + "|" + hr.flattenToString())) {
                            out.add(Cand(n, label, rc, hr, clickable, check, n.isEditable, alts))
                        }
                    }
                }
                false
            }
        }
        return out
    }

    // ---- What state the screen is in ----

    fun keyboardOpen(): Boolean = runCatching { windows?.any { it.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_INPUT_METHOD } == true }.getOrDefault(false)

    /** True when the window in use covers only part of the screen: a dialog, sheet or popup. */
    fun dialogOpen(): Boolean = runCatching {
        val w = windows?.firstOrNull { it.isActive && it.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION } ?: return false
        if (w.root?.packageName?.toString() == packageName) return false
        val r = Rect().also { w.getBoundsInScreen(it) }
        val dm = resources.displayMetrics
        r.width().toLong() * r.height() < dm.widthPixels.toLong() * dm.heightPixels * 3 / 4
    }.getOrDefault(false)

    /** Which way the lists on screen can still move, so what is off screen isn't forgotten. */
    fun scrollHints(): String {
        var down = false
        var up = false
        var side = false
        for (n in scrollables().take(3)) {
            val ids = runCatching { n.actionList.map { it.id } }.getOrDefault(emptyList())
            val vertical = AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_DOWN.id in ids || AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_UP.id in ids
            if (AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_DOWN.id in ids) down = true
            if (AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_UP.id in ids) up = true
            if (AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_RIGHT.id in ids || AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_LEFT.id in ids) side = true
            if (!vertical && AccessibilityNodeInfo.ACTION_SCROLL_FORWARD in ids) down = true
        }
        return listOfNotNull("more below".takeIf { down }, "more above".takeIf { up }, "can swipe sideways".takeIf { side }).joinToString(", ")
    }

    private val loadingWords = Regex("^(?:loading|please wait|just a moment|fetching|searching|processing|connecting)\\b.{0,14}$", RegexOption.IGNORE_CASE)

    /** A spinner or a "Loading…" line is showing: the page isn't ready to be read or pressed yet. */
    fun isLoading(): Boolean {
        var busy = false
        for (r in roots()) {
            walk(r, 900) { n ->
                if (n.isVisibleToUser) {
                    val cls = n.className?.toString().orEmpty()
                    val line = n.text?.toString()?.trim().orEmpty()
                    // A bar with a range is playback or download progress, which can sit there for minutes.
                    if ((cls.endsWith("ProgressBar") || cls.endsWith("ProgressIndicator")) && n.rangeInfo == null) busy = true
                    if (line.length <= 26 && loadingWords.matches(line)) busy = true
                }
                busy
            }
            if (busy) break
        }
        return busy
    }

    fun focusedPassword(): Boolean = runCatching { roots().any { it.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.isPassword == true } }.getOrDefault(false)

    /** Changes whenever the visible content moves, so scrolling can tell when it has reached an end. */
    fun signature(): Int {
        var h = 17
        for (c in candidates().take(80)) h = h * 31 + c.label.hashCode() * 7 + c.hit.top / 8 + c.hit.left / 8
        return h
    }

    fun canScroll(): Boolean = scrollables().isNotEmpty()

    private fun scrollables(): List<AccessibilityNodeInfo> {
        val list = ArrayList<Pair<Int, AccessibilityNodeInfo>>()
        val r = Rect()
        for (root in roots()) {
            walk(root) { n ->
                if (n.isScrollable && n.isVisibleToUser) {
                    n.getBoundsInScreen(r)
                    list.add(r.width() * r.height() to n)
                }
                false
            }
        }
        return list.sortedByDescending { it.first }.map { it.second }
    }

    /** Scrolls with the accessibility action only. False when nothing can scroll that way (the end, or no scrollable view). */
    fun scrollDirNode(dir: String): Boolean {
        fresh()
        val act = when (dir) {
            "down" -> AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_DOWN
            "up" -> AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_UP
            "left" -> AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_LEFT
            else -> AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_RIGHT
        }
        val list = scrollables()
        for (n in list) if (n.actionList.any { it.id == act.id } && n.performAction(act.id)) return true
        if (dir == "down" || dir == "up") {
            for (n in list) if (n.performAction(if (dir == "down") AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)) return true
        }
        return false
    }

    /** Drags the screen so the content [dir] of it comes into view. */
    fun scrollDirGesture(dir: String): Boolean = swipe(when (dir) { "down" -> "up"; "up" -> "down"; "left" -> "right"; else -> "left" })

    /** Scroll the page so the content [dir] (up/down/left/right) of the screen comes into view. */
    fun scrollDir(dir: String): Boolean {
        val act = when (dir) {
            "down" -> AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_DOWN
            "up" -> AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_UP
            "left" -> AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_LEFT
            else -> AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_RIGHT
        }
        val list = scrollables()
        for (n in list) if (n.actionList.any { it.id == act.id } && n.performAction(act.id)) return true
        if (dir == "down" || dir == "up") {
            for (n in list) if (n.performAction(if (dir == "down") AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)) return true
        }
        // Nothing scrollable reported itself: drag the screen the other way.
        return swipe(when (dir) { "down" -> "up"; "up" -> "down"; "left" -> "right"; else -> "left" })
    }

    /** Best guess at the title of the screen (the biggest short label in the top strip). */
    fun topTitle(): String {
        val dm = resources.displayMetrics
        val skip = setOf("navigate up", "back", "more options", "search", "menu", "more", "close")
        return candidates()
            .filter { it.label.length in 2..40 && it.rect.centerY() < dm.heightPixels * 0.17f && it.label.lowercase() !in skip && !it.editable }
            .maxByOrNull { it.rect.width() }?.label.orEmpty()
    }
}

/**
 * Waits for the screen to react to the last action and calm down, never longer than [maxMs]: the event-driven replacement for a fixed pause.
 * Without screen control it simply waits [maxMs] / 2.
 */
suspend fun settle(maxMs: Long) {
    val svc = NothingAccess.instance
    if (svc == null) { delay(maxMs / 2); return }
    val first = (maxMs * 6 / 10).coerceIn(220L, 900L)
    svc.awaitSettled(svc.actMark, maxMs = maxMs, quietMs = 110, firstEventMs = first)
}

/** Call right before launching an app or page: [settle] then waits for what that launch changes on screen. */
fun markAction() { NothingAccess.instance?.markAct() }
