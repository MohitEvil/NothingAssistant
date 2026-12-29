package com.demon.nothingassistant.action

import android.accessibilityservice.AccessibilityService
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import com.demon.nothingassistant.MainActivity
import com.demon.nothingassistant.PanelActivity
import com.demon.nothingassistant.access.NothingAccess
import com.demon.nothingassistant.access.settle
import com.demon.nothingassistant.access.Ocr
import com.demon.nothingassistant.debug.AppLog
import com.demon.nothingassistant.intent.AppOp
import com.demon.nothingassistant.intent.ClipOp
import com.demon.nothingassistant.intent.SwipeDir
import com.demon.nothingassistant.intent.TapKind
import com.demon.nothingassistant.intent.GlobalKey
import com.demon.nothingassistant.intent.ValueKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Drives Android's own screens through the accessibility service. Recipes jump straight to what they need
 * (scroll-search a label, click, type) instead of walking menus step by step, then press Back to return.
 * Without the service, each recipe falls back to opening the right page for the user.
 */
class UiControl(context: Context) {
    private val app = context.applicationContext

    class ToggleSpec(
        val key: String,
        val name: String,
        val action: String,
        val labels: List<String>,
        val path: List<List<String>> = emptyList(),
        val confirm: List<String> = emptyList(),
        val longPage: Boolean = false
    )

    companion object {
        private const val DEV = "android.settings.APPLICATION_DEVELOPMENT_SETTINGS"

        val specs: Map<String, ToggleSpec> = listOf(
            ToggleSpec("wifi", "Wi-Fi", "android.settings.WIFI_SETTINGS", listOf("Use Wi-Fi", "Wi-Fi")),
            ToggleSpec("bluetooth", "Bluetooth", "android.settings.BLUETOOTH_SETTINGS", listOf("Use Bluetooth", "Bluetooth")),
            ToggleSpec("airplane", "Airplane mode", "android.settings.AIRPLANE_MODE_SETTINGS", listOf("Use Airplane mode", "Airplane mode")),
            ToggleSpec("data", "Mobile data", "android.settings.NETWORK_OPERATOR_SETTINGS", listOf("Mobile data")),
            ToggleSpec("hotspot", "Hotspot", "android.settings.TETHER_SETTINGS", listOf("Use Wi-Fi hotspot", "Wi-Fi hotspot"), path = listOf(listOf("Wi-Fi hotspot", "Hotspot"))),
            ToggleSpec("nfc", "NFC", "android.settings.NFC_SETTINGS", listOf("Use NFC", "NFC")),
            ToggleSpec("location", "Location", "android.settings.LOCATION_SOURCE_SETTINGS", listOf("Use location", "Location")),
            ToggleSpec("batterysaver", "Battery Saver", "android.settings.BATTERY_SAVER_SETTINGS", listOf("Use Battery Saver", "Battery Saver")),
            ToggleSpec("dark", "Dark theme", "android.settings.DISPLAY_SETTINGS", listOf("Dark theme", "Dark mode")),
            ToggleSpec("usbdebug", "USB debugging", DEV, listOf("USB debugging"), confirm = listOf("OK", "Allow"), longPage = true),
            ToggleSpec("stayawake", "Stay awake", DEV, listOf("Stay awake"), longPage = true),
            ToggleSpec("showtouches", "Show taps", DEV, listOf("Show taps", "Show touches"), longPage = true)
        ).associateBy { it.key }
    }

    fun available(): Boolean = NothingAccess.instance != null

    private fun launch(intent: Intent): Boolean = try {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        app.also { com.demon.nothingassistant.access.markAction() }.startActivity(intent)
        true
    } catch (e: ActivityNotFoundException) {
        false
    } catch (e: SecurityException) {
        false
    }

    internal fun needAccess(doing: String, fallback: Intent? = null) = ActionResult.Success(
        "To $doing myself I need Accessibility access. Opening it now. Turn on Nothing Assistant, then ask again."
    ) {
        launch(fallback ?: Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    }

    private fun openPageFallback(name: String, intent: Intent) = ActionResult.Success(
        "Opening $name. Turn on Accessibility for me under Phone control access and I'll flip it myself next time."
    ) { launch(intent) }

    /** Makes sure the assistant's own window is out of the way so Back/Tap/Scroll reach the app underneath. */
    internal suspend fun clearWay(svc: NothingAccess) {
        if (PanelActivity.hide()) {
            settle(300)
        } else if (MainActivity.resumed) {
            svc.global(AccessibilityService.GLOBAL_ACTION_HOME)
            settle(380)
        }
    }

    private suspend fun back(svc: NothingAccess, times: Int) {
        repeat(times) {
            svc.global(AccessibilityService.GLOBAL_ACTION_BACK)
            settle(140)
        }
    }

    // ---- Switches ----

    suspend fun toggle(key: String, on: Boolean?): ActionResult = withContext(Dispatchers.Default) {
        if (key == "dev") return@withContext developerOptions(on)
        val spec = specs[key] ?: return@withContext ActionResult.Failure("I don't know how to switch that.")
        val svc = NothingAccess.instance ?: return@withContext openPageFallback(spec.name, Intent(spec.action))
        if (!launch(Intent(spec.action))) return@withContext ActionResult.Failure("This phone has no ${spec.name} page.")

        var depth = 0
        for (step in spec.path) {
            val n = svc.waitFind(step, 3000) ?: return@withContext ActionResult.Failure("I couldn't find ${step.first()} on this phone.")
            val c0 = svc.eventCount
            svc.click(n)
            depth++
            svc.awaitSettled(c0, maxMs = 1200, quietMs = 110, firstEventMs = 380)
        }
        val node = (if (spec.longPage) svc.scrollToFind(spec.labels) else svc.waitFind(spec.labels, 3000))
            ?: run {
                back(svc, depth + 1)
                return@withContext ActionResult.Failure("I couldn't find the ${spec.name} switch here. Its label may be different on this phone.")
            }
        val before = svc.switchState(node)
        val want = on ?: !(before ?: false)
        if (before == want) {
            back(svc, depth + 1)
            return@withContext ActionResult.Success("${spec.name} is already ${if (want) "on" else "off"}.")
        }
        svc.click(node)
        if (spec.confirm.isNotEmpty()) svc.waitFind(spec.confirm, 900)?.let { svc.click(it); settle(150) }
        settle(240)
        val after = svc.find(spec.labels)?.let { svc.switchState(it) }
        back(svc, depth + 1)
        if (after != null && after != want) {
            ActionResult.Failure("I tapped it, but ${spec.name} didn't change. It may need a confirmation on screen.")
        } else {
            ActionResult.Success("${spec.name} is now ${if (want) "on" else "off"}.")
        }
    }

    /** Developer options: flips the master switch, or unlocks it by tapping Build number seven times. */
    private suspend fun developerOptions(on: Boolean?): ActionResult {
        val svc = NothingAccess.instance ?: return openPageFallback("Developer options", Intent(DEV))
        launch(Intent(DEV))
        val sw = svc.waitFind(listOf("Use developer options", "Developer options"), 1400)
        val state = sw?.let { svc.switchState(it) }
        if (sw != null && state != null) {
            val want = on ?: !state
            if (state == want) {
                back(svc, 1)
                return ActionResult.Success("Developer options are already ${if (want) "on" else "off"}.")
            }
            svc.click(sw)
            settle(300)
            svc.waitFind(listOf("OK", "Turn off"), 600)?.let { if (!want) { svc.click(it); settle(150) } }
            back(svc, 1)
            return ActionResult.Success("Developer options are now ${if (want) "on" else "off"}.")
        }
        if (on == false) return ActionResult.Success("Developer options are already off.")
        // Not unlocked yet: tap Build number seven times in About phone.
        launch(Intent("android.settings.DEVICE_INFO_SETTINGS"))
        val build = svc.scrollToFind(listOf("Build number"), 20)
            ?: return ActionResult.Failure("I couldn't find Build number in About phone.")
        repeat(7) {
            svc.click(build)
            delay(110)
        }
        settle(300)
        return ActionResult.Success("I tapped Build number seven times. If your phone asks for your PIN or pattern, enter it and developer options will be on.")
    }

    // ---- Values ----

    suspend fun setValue(kind: ValueKind, value: String): ActionResult = withContext(Dispatchers.Default) {
        val svc = NothingAccess.instance ?: return@withContext needAccess("change that", Intent(DEV))
        AppLog.d("ui", "setValue $kind=$value")
        if (!launch(Intent(DEV))) return@withContext ActionResult.Failure("Developer options aren't available. Say “turn on developer options” first.")
        when (kind) {
            ValueKind.SMALLEST_WIDTH -> {
                var row = svc.scrollToFind(listOf("Smallest width", "Minimum width", "Display size"), 24)
                if (row == null) {
                    // Developer options may be locked: unlock them once, then look again.
                    developerOptions(true)
                    launch(Intent(DEV))
                    row = svc.scrollToFind(listOf("Smallest width", "Minimum width"), 24)
                }
                if (row == null) return@withContext ActionResult.Failure("I couldn't find Smallest width. Are developer options on?")
                svc.click(row)
                svc.waitFind(listOf("dp"), 1500) // the dialog
                settle(150)
                if (!svc.setText(value)) {
                    back(svc, 1)
                    return@withContext ActionResult.Failure("I couldn't type into the Smallest width box.")
                }
                settle(120)
                (svc.waitFind(listOf("OK", "Apply", "Set"), 1500))?.let { svc.click(it) }
                settle(300)
                back(svc, 1)
                ActionResult.Success("Smallest width is now $value.")
            }
            ValueKind.ANIMATION -> {
                val option = when (value) {
                    "off" -> listOf("Animation off")
                    "0.5" -> listOf("Animation scale .5x", "Animation scale 0.5x")
                    else -> listOf("Animation scale 1x")
                }
                for (name in listOf("Window animation scale", "Transition animation scale", "Animator duration scale")) {
                    val row = svc.scrollToFind(listOf(name), 24) ?: continue
                    svc.click(row)
                    val choice = svc.waitFind(option, 1500)
                    if (choice != null) svc.click(choice) else back(svc, 1)
                    settle(180)
                }
                back(svc, 1)
                ActionResult.Success(
                    when (value) {
                        "off" -> "Animations are off. Everything should feel snappier."
                        "0.5" -> "Animations are twice as fast."
                        else -> "Animations are back to normal."
                    }
                )
            }
        }
    }

    // ---- Per-app chores ----

    suspend fun appTask(op: AppOp, pkg: String, label: String): ActionResult = withContext(Dispatchers.Default) {
        val details = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg"))
        val svc = NothingAccess.instance ?: return@withContext needAccess("do that", details)
        if (!launch(details)) return@withContext ActionResult.Failure("Couldn't open $label's info.")
        when (op) {
            AppOp.FORCE_STOP -> {
                val b = svc.waitFind(listOf("Force stop"), 2500) ?: return@withContext ActionResult.Failure("I couldn't find Force stop for $label.")
                if (!b.isEnabled) {
                    back(svc, 1)
                    return@withContext ActionResult.Success("$label isn't running.")
                }
                svc.click(b)
                svc.waitFind(listOf("OK", "Force stop"), 1500)?.let { svc.click(it) }
                settle(200)
                back(svc, 1)
                ActionResult.Success("Stopped $label.")
            }
            AppOp.CLEAR_CACHE -> {
                val storage = svc.waitFind(listOf("Storage & cache", "Storage and cache", "Storage"), 2500)
                    ?: return@withContext ActionResult.Failure("I couldn't find Storage for $label.")
                svc.click(storage)
                val clear = svc.waitFind(listOf("Clear cache"), 2500)
                    ?: run { back(svc, 2); return@withContext ActionResult.Failure("I couldn't find Clear cache for $label.") }
                svc.click(clear)
                settle(250)
                back(svc, 2)
                ActionResult.Success("Cleared $label's cache.")
            }
            AppOp.ENABLE, AppOp.DISABLE -> {
                val on = op == AppOp.ENABLE
                val word = if (on) "Enable" else "Disable"
                val b = svc.waitFind(listOf(word), 3000) ?: return@withContext ActionResult.Failure("I opened $label's info, but there's no $word button on it.")
                if (!b.isEnabled) return@withContext ActionResult.Failure("Android doesn't allow $label to be disabled.")
                svc.clickSure(b)
                // Disabling asks once more in a dialog.
                if (!on) svc.waitFind(listOf("Disable app", "OK"), 2000)?.let { svc.click(it) }
                settle(250)
                ActionResult.Success("")
            }
            else -> ActionResult.Failure("Not something I can do here.")
        }
    }

    // ---- Anything on screen ----

    suspend fun global(key: GlobalKey): ActionResult = withContext(Dispatchers.Default) {
        val svc = NothingAccess.instance ?: return@withContext needAccess("do that")
        if (key == GlobalKey.BACK) clearWay(svc) else if (key != GlobalKey.HOME) PanelActivity.hide().also { if (it) settle(250) }
        val ok = when (key) {
            GlobalKey.BACK -> svc.global(AccessibilityService.GLOBAL_ACTION_BACK)
            GlobalKey.HOME -> svc.global(AccessibilityService.GLOBAL_ACTION_HOME)
            GlobalKey.RECENTS -> svc.global(AccessibilityService.GLOBAL_ACTION_RECENTS)
            GlobalKey.NOTIFICATIONS -> svc.global(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS)
            GlobalKey.QUICK_SETTINGS -> svc.global(AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS)
            GlobalKey.SCREENSHOT -> svc.global(AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT)
            GlobalKey.POWER_MENU -> svc.global(AccessibilityService.GLOBAL_ACTION_POWER_DIALOG)
            GlobalKey.SPLIT -> svc.global(AccessibilityService.GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN)
        }
        if (ok) ActionResult.Success(
            when (key) {
                GlobalKey.BACK -> "Done."
                GlobalKey.HOME -> "Home."
                GlobalKey.RECENTS -> "Here are your recent apps."
                GlobalKey.NOTIFICATIONS -> "Here are your notifications."
                GlobalKey.QUICK_SETTINGS -> "Quick settings."
                GlobalKey.SCREENSHOT -> "Screenshot taken."
                GlobalKey.POWER_MENU -> "Power menu."
                GlobalKey.SPLIT -> "Split screen."
            }
        ) else ActionResult.Failure("Android wouldn't let me do that here.")
    }

    suspend fun lockScreen(): ActionResult? = withContext(Dispatchers.Default) {
        val svc = NothingAccess.instance ?: return@withContext null
        PanelActivity.hide()
        if (svc.global(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN)) ActionResult.Success("Locked.") else null
    }

    private val searchWords = setOf("search", "search bar", "search box", "search field", "search icon", "search text box", "search input", "address bar", "url bar", "text box", "text field", "input box", "input field", "textbox")

    private val searchLike = Regex("^(?:the |a |an |this |that |my )?(?:(?:search|find|type|typing|text|input|address|url|query|enter|write|message|chat|entry)(?: or (?:type|enter|say|paste)(?: (?:a )?(?:url|address|text|something))?)?[ -]?)?(?:bar|box|field|input|icon|button|area|entry|tab|text ?box|text ?field|text ?bar|text ?area)(?: here| on (?:the )?screen)?$", RegexOption.IGNORE_CASE)
    internal fun isSearchLabel(label: String): Boolean {
        val l = label.lowercase().trim()
        return l in searchWords || (searchLike.matches(l) && !l.startsWith("message") && !l.startsWith("chat")) || l == "search"
    }

    /** Opens Android's default-assistant page and selects [name] there by itself (needs Accessibility). */
    suspend fun setDefaultAssistant(name: String = "Nothing Assistant"): ActionResult = withContext(Dispatchers.Default) {
        val mineName = name.equals("Nothing Assistant", true) || NothingAccess.norm(name) == "nothingassistant"
        fun isSet() = mineName && runCatching { Settings.Secure.getString(app.contentResolver, "assistant").orEmpty().contains(app.packageName) }.getOrDefault(false)
        if (isSet()) return@withContext ActionResult.Success("Nothing Assistant is already your default assistant.")
        if (mineName && com.demon.nothingassistant.priv.Priv.available() && com.demon.nothingassistant.priv.AutoGrant.setAssistant(app) && isSet())
            return@withContext ActionResult.Success("Done. Nothing Assistant is now your default assistant.")
        val i = Intent(Settings.ACTION_VOICE_INPUT_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (!launch(i)) launch(Intent(Settings.ACTION_SETTINGS))
        val svc = NothingAccess.instance ?: return@withContext ActionResult.Success("I opened the page. Pick $name there. Turn on Accessibility and I'll do it for you next time.")
        settle(1200)
        var picked = false
        repeat(4) {
            val row = svc.waitFind(listOf(name), 2500)
            if (row != null) {
                svc.clickSure(row)
                picked = true
                settle(500)
                // "Make $name your default?" dialog
                svc.waitFind(listOf("OK", "Set", "Yes", "Confirm", "Allow", "Agree"), 1800)?.takeIf { !it.isEditable }?.let { svc.click(it); settle(500) }
                if (isSet() || (!mineName && picked)) return@withContext ActionResult.Success("Done. $name is now your default assistant.")
            } else {
                // The first page only shows the current choice: open it.
                svc.find(listOf("Default digital assistant app", "Digital assistant app", "Assist app", "Default assistant"))?.let { svc.clickSure(it); settle(900) }
                    ?: Ocr.read(svc)?.firstOrNull { NothingAccess.norm(it.text).contains("digitalassistant") }?.let { l -> svc.tapAt(l.box.exactCenterX(), l.box.exactCenterY()); settle(900) }
            }
        }
        if (isSet() || (!mineName && picked)) ActionResult.Success("Done. $name is now your default assistant.")
        else ActionResult.Failure("I opened the page but couldn't select $name. Tap it in the list.")
    }

    /** Waits for one of [labels] to show as a button (accessibility first, then the pixels) and presses it. */
    suspend fun pressWhenVisible(labels: List<String>, ms: Long): Boolean {
        val svc = NothingAccess.instance ?: return false
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            val seen = svc.eventCount
            val n = svc.find(labels)?.takeIf { !it.isEditable }
            if (n != null) { svc.clickSure(n, expectChange = false); return true }
            svc.awaitChange(seen, 300)
        }
        val keys = labels.map { NothingAccess.norm(it) }
        val line = Ocr.read(svc)?.firstOrNull { NothingAccess.norm(it.text) in keys }
        if (line != null) return svc.tapAt(line.box.exactCenterX(), line.box.exactCenterY())
        return false
    }

    /** Gets a text box ready to type a search into, trying every way a screen can offer one. Null only when nothing worked. */
    suspend fun ensureSearchField(svc: NothingAccess): android.view.accessibility.AccessibilityNodeInfo? {
        // 1. A search box or a search icon in the accessibility tree.
        svc.waitSearch(1800)?.let { (node, isField) ->
            if (isField) { svc.click(node); settle(150); svc.waitEditable(900)?.let { return it } }
            else {
                svc.clickSure(node)
                svc.waitEditable(1800)?.let { return it }
            }
        }
        // 2. Anything labelled like search (text, description, tooltip, id), tapped by its position.
        val dm = app.resources.displayMetrics
        val tryNodes = svc.candidates().filter { c ->
            c.clickable && !c.editable && (c.label + " " + c.alts.joinToString(" ")).lowercase().let { it.contains("search") || it.contains("find") || it.contains("magnif") || it.contains("query") }
        }.sortedBy { it.hit.centerY() }.take(3)
        for (c in tryNodes) {
            svc.tapAt(c.hit.exactCenterX(), c.hit.exactCenterY())
            svc.waitEditable(1500)?.let { return it }
        }
        // 3. Read the pixels: a "Search …" line or the word Search near the top of the screen.
        val ocr = Ocr.read(svc)
        val line = ocr?.filter { it.box.centerY() < dm.heightPixels * 0.45 && Regex("^(?:search|find|type|ask)\\b.*|.*\\bsearch\\b.*", RegexOption.IGNORE_CASE).matches(it.text.trim()) }
            ?.minByOrNull { it.box.top }
        if (line != null) {
            svc.tapAt(line.box.exactCenterX(), line.box.exactCenterY())
            svc.waitEditable(1500)?.let { return it }
        }
        // 4. Any text box already on screen.
        svc.waitEditable(500)?.let { return it }
        // 5. Last resort: the usual place, top centre, then the top-right icon.
        for ((fx, fy) in listOf(0.5f to 0.09f, 0.9f to 0.07f)) {
            svc.tapAt(dm.widthPixels * fx, dm.heightPixels * fy)
            svc.waitEditable(1200)?.let { return it }
        }
        return null
    }

    private var lastTarget = ""

    internal val shutterWords = setOf("shutter", "shutterbutton", "takephoto", "takeapicture", "takepicture", "takeaphoto", "capture", "capturebutton", "clickphoto", "clickpicture", "camerabutton", "photobutton")

    suspend fun tap(label: String, kind: TapKind = TapKind.TAP): ActionResult = withContext(Dispatchers.Default) {
        val svc = NothingAccess.instance ?: return@withContext needAccess("tap things")
        clearWay(svc)
        var target = label.trim()
        if (target.lowercase() in setOf("it", "that", "this", "this one", "that one", "same")) target = lastTarget
        if (target.isEmpty()) return@withContext ActionResult.Failure("Which thing should I ${if (kind == TapKind.LONG) "press and hold" else if (kind == TapKind.DOUBLE) "double tap" else "tap"}?")
        AppLog.d("ui", "tap '$target' kind=$kind")
        if (target == "@first") {
            val f = svc.firstResult()
            return@withContext if (f != null && svc.click(f)) ActionResult.Success("Opened the first result.") else ActionResult.Failure("I can't see a result to open.")
        }
        val key = NothingAccess.norm(target)
        if (key in shutterWords) return@withContext takePhotoNow(svc, selfie = false, openCamera = false)
        lastTarget = target

        // A tap that changes nothing on screen is reported honestly instead of "Tapped it".
        var unsure = false
        suspend fun act(n: android.view.accessibility.AccessibilityNodeInfo): Boolean = when (kind) {
            TapKind.TAP -> { val r = svc.clickChecked(n); if (r == 0) unsure = true; r != -1 }
            TapKind.LONG -> svc.longClick(n)
            TapKind.DOUBLE -> svc.centre(n)?.let { svc.doubleTapAt(it.first, it.second) } ?: false
        }
        val done0 = when (kind) { TapKind.TAP -> "Tapped $target."; TapKind.LONG -> "Held $target."; TapKind.DOUBLE -> "Double tapped $target." }
        fun doneMsg() = if (unsure) "I tapped $target, but I couldn't see anything change, so I'm not sure it worked." else done0

        if (isSearchLabel(target) || key == "search") {
            // After typing, "click search" means submit; before typing it means open the search box.
            val button = svc.find(listOf("Search")).takeIf { it != null && !it.isEditable }
            if (button != null && kind == TapKind.TAP && svc.findEditable()?.text?.isNotEmpty() == true && svc.click(button)) return@withContext ActionResult.Success(doneMsg())
            val f = svc.findEditable()
            if (f != null) {
                if (kind == TapKind.TAP && f.text?.isNotEmpty() == true && svc.imeEnter()) return@withContext ActionResult.Success("Searching.")
                if (act(f)) return@withContext ActionResult.Success(doneMsg())
            }
            svc.findSearchTrigger()?.let { if (act(it.first)) return@withContext ActionResult.Success(doneMsg()) }
            ensureSearchField(svc)?.let { return@withContext ActionResult.Success("Opened the search box. What should I search for?") }
        }
        var n = svc.waitFind(listOf(target), 900)
        suspend fun byPixels(): ActionResult? {
            val line = Ocr.read(svc)?.firstOrNull { NothingAccess.norm(it.text).contains(key) }
            if (line != null) {
                val x = line.box.exactCenterX()
                val y = line.box.exactCenterY()
                val before = svc.signature()
                val ok = when (kind) { TapKind.TAP -> svc.tapAt(x, y); TapKind.LONG -> svc.holdAt(x, y, 800); TapKind.DOUBLE -> svc.doubleTapAt(x, y) }
                if (ok) {
                    if (kind == TapKind.TAP) { settle(800); if (svc.signature() == before) unsure = true }
                    return ActionResult.Success(doneMsg())
                }
            }
            return null
        }
        // Not in the accessibility tree: read what is drawn BEFORE scrolling anywhere, it may already be on screen.
        if (n == null) byPixels()?.let { return@withContext it }
        if (n == null) n = svc.scrollToFind(listOf(target), 8)
        if (n != null) {
            return@withContext if (act(n)) ActionResult.Success(doneMsg()) else ActionResult.Failure("I couldn't ${if (kind == TapKind.TAP) "tap" else "press"} $target.")
        }
        byPixels()?.let { return@withContext it }
        ActionResult.Failure("I can't see “$target” on this screen.")
    }

    suspend fun swipe(dir: SwipeDir): ActionResult = withContext(Dispatchers.Default) {
        val svc = NothingAccess.instance ?: return@withContext needAccess("swipe")
        clearWay(svc)
        if (svc.swipe(dir.name.lowercase())) ActionResult.Success("Swiped ${dir.name.lowercase()}.") else ActionResult.Failure("I couldn't swipe here.")
    }

    suspend fun zoom(zoomIn: Boolean): ActionResult = withContext(Dispatchers.Default) {
        val svc = NothingAccess.instance ?: return@withContext needAccess("zoom")
        clearWay(svc)
        if (svc.pinch(zoomIn)) ActionResult.Success(if (zoomIn) "Zoomed in." else "Zoomed out.") else ActionResult.Failure("I couldn't zoom here.")
    }

    suspend fun clip(op: ClipOp): ActionResult = withContext(Dispatchers.Default) {
        val svc = NothingAccess.instance ?: return@withContext needAccess("edit text")
        clearWay(svc)
        val ok = svc.clip(op.name.lowercase())
        if (ok) ActionResult.Success(when (op) { ClipOp.SELECT_ALL -> "Selected all."; ClipOp.COPY -> "Copied."; ClipOp.PASTE -> "Pasted."; ClipOp.CUT -> "Cut." })
        else ActionResult.Failure("There's no text box I can do that in.")
    }

    suspend fun enter(): ActionResult = withContext(Dispatchers.Default) {
        val svc = NothingAccess.instance ?: return@withContext needAccess("press enter")
        clearWay(svc)
        if (svc.imeEnter()) ActionResult.Success("Done.")
        else svc.findSend()?.let { if (svc.click(it)) ActionResult.Success("Done.") else null }
            ?: ActionResult.Failure("I couldn't find an enter key here.")
    }

    suspend fun scrollEdge(top: Boolean): ActionResult = withContext(Dispatchers.Default) {
        val svc = NothingAccess.instance ?: return@withContext needAccess("scroll")
        clearWay(svc)
        if (svc.scrollEdge(top)) ActionResult.Success(if (top) "At the top." else "At the bottom.") else ActionResult.Failure("Nothing to scroll here.")
    }

    // ---- Doing things inside whatever app is open ----

    /** Gets our own window out of the way. Call before a run of steps. */
    suspend fun prepare() {
        val svc = NothingAccess.instance ?: return
        clearWay(svc)
    }

    /** After launching something, waits (up to 3 s) until a different app is in front and has drawn. */
    suspend fun settleAfterLaunch(previous: String) {
        val svc = NothingAccess.instance ?: return
        val end = System.currentTimeMillis() + 3200
        while (System.currentTimeMillis() < end) {
            val seen = svc.eventCount
            val now = svc.frontPackage()
            if (now.isNotEmpty() && now != previous && now != app.packageName) break
            svc.awaitChange(seen, 90)
        }
        settle(350)
    }

    fun frontPackage(): String = NothingAccess.instance?.frontPackage().orEmpty()

    /** Finds the search box (or the search icon and opens it), types [query], submits, and optionally opens the best result. */
    suspend fun search(query: String, pick: Boolean, first: Boolean = false): ActionResult = withContext(Dispatchers.Default) {
        val svc = NothingAccess.instance ?: return@withContext needAccess("search in apps")
        clearWay(svc)
        AppLog.d("ui", "search '$query' pick=$pick in ${svc.frontPackage()}")
        val field = ensureSearchField(svc) ?: return@withContext ActionResult.Failure("I tried every way to open a search box here (the screen, its labels, and reading the pixels) but none showed up. Tap the search bar once and say it again.")
        svc.click(field)
        settle(80)
        if (!svc.setText(query)) return@withContext ActionResult.Failure("I couldn't type into the search box.")
        settle(220)
        if (!svc.imeEnter()) {
            svc.find(listOf("Search"))?.takeIf { !it.isEditable }?.let { svc.click(it) }
        }
        if (!pick) return@withContext ActionResult.Success("Searched for $query.")
        // Wait for results to show, then open the closest match.
        var hit: android.view.accessibility.AccessibilityNodeInfo? = null
        val end = System.currentTimeMillis() + (if (first) 3400 else 2600)
        while (System.currentTimeMillis() < end && hit == null) {
            val seen = svc.eventCount
            hit = svc.bestMatch(query)
            if (hit == null) svc.awaitChange(seen, 150)
        }
        val node = hit ?: (if (first) svc.firstBigResult() ?: svc.firstResult() else null) ?: return@withContext ActionResult.Failure("I searched for $query but couldn't see a matching result.")
        if (svc.click(node)) {
            settle(500)
            ActionResult.Success("Opened $query.")
        } else ActionResult.Failure("I found $query but couldn't open it.")
    }

    /** Types [body] into the message box and presses Send. */
    suspend fun send(body: String): ActionResult = withContext(Dispatchers.Default) {
        val svc = NothingAccess.instance ?: return@withContext needAccess("send messages")
        clearWay(svc)
        val field = svc.waitMessageBox(2500) ?: run {
            // The accessibility tree shows no box: read the screen and tap where a message box usually says "Message".
            val line = Ocr.read(svc)?.firstOrNull { Regex("^(?:type a )?(?:message|write a message|reply)").containsMatchIn(it.text.lowercase().trim()) }
            if (line != null) {
                svc.tapAt(line.box.exactCenterX(), line.box.exactCenterY())
                settle(400)
                svc.waitMessageBox(1200)
            } else null
        } ?: return@withContext ActionResult.Failure("I can't find a message box here. Open the chat first.")
        svc.click(field)
        settle(120)
        var typed = svc.setText(body)
        if (!typed) {
            // Some boxes refuse SET_TEXT: paste through the clipboard instead.
            runCatching {
                val cm = app.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                cm.setPrimaryClip(android.content.ClipData.newPlainText("text", body))
                field.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_FOCUS)
                typed = field.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_PASTE)
            }
        }
        if (!typed) return@withContext ActionResult.Failure("I couldn't type into the message box.")
        settle(350)
        // Send is usually an icon that only appears once there is text.
        var send = svc.waitFind(listOf("Send", "Send message", "Send button", "Submit", "Post"), 1500)
        if (send != null && send.isEditable) send = null
        var ok = false
        if (send != null) ok = svc.clickSure(send, expectChange = false)
        if (!ok) {
            val line = Ocr.read(svc)?.firstOrNull { it.text.lowercase().trim() in setOf("send", "post", "submit") }
            if (line != null) ok = svc.tapAt(line.box.exactCenterX(), line.box.exactCenterY())
        }
        if (!ok) {
            // Right edge of the message box is where Send sits in nearly every chat app.
            val r = android.graphics.Rect()
            field.refresh()
            field.getBoundsInScreen(r)
            val dm = app.resources.displayMetrics
            if (!r.isEmpty && svc.waitFind(listOf("Send"), 200) == null) ok = svc.imeEnter()
            if (!ok && !r.isEmpty) ok = svc.tapAt(dm.widthPixels - dm.widthPixels * 0.06f, r.exactCenterY())
        }
        if (ok) ActionResult.Success("Sent.") else ActionResult.Failure("I typed the message but couldn't find Send.")
    }

    suspend fun message(contact: String, body: String): ActionResult {
        val found = search(contact, pick = true)
        if (found is ActionResult.Failure) return found
        settle(700)
        return send(body)
    }

    // ---- Camera ----

    suspend fun takePhoto(selfie: Boolean): ActionResult = withContext(Dispatchers.Default) {
        val svc = NothingAccess.instance
        if (svc == null) {
            // Without screen control the best I can do is open the camera.
            return@withContext ActionResult.Success("Opening the camera. I need Accessibility access to press the shutter for you.") {
                launch(Intent(android.provider.MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))
            }
        }
        takePhotoNow(svc, selfie, openCamera = true)
    }

    private suspend fun takePhotoNow(svc: NothingAccess, selfie: Boolean, openCamera: Boolean): ActionResult {
        val front = svc.frontPackage()
        val inCamera = front.contains("camera", ignoreCase = true)
        if (openCamera && !inCamera) {
            val before = front
            if (!launch(Intent(android.provider.MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))) {
                return ActionResult.Failure("I couldn't open the camera.")
            }
            settleAfterLaunch(before)
        }
        clearWay(svc)
        if (selfie) {
            svc.waitFind(listOf("Switch camera", "Flip camera", "Switch to front camera", "Selfie", "Front camera", "Rotate camera", "Switch cameras"), 1200)?.let {
                svc.click(it)
                settle(700)
            }
        }
        val shutter = svc.findShutter() ?: svc.waitShutter(2500)
        if (shutter == null) {
            val dm = app.resources.displayMetrics
            if (svc.tapAt(dm.widthPixels / 2f, dm.heightPixels * 0.88f)) {
                return ActionResult.Success("I couldn't see the shutter button, so I tapped where it usually is.")
            }
            return ActionResult.Failure("I couldn't find the shutter button.")
        }
        if (selfie) delay(1500) // a moment to get ready
        val ok = svc.click(shutter)
        settle(500)
        return if (ok) ActionResult.Success(if (selfie) "Selfie taken." else "Photo taken.") else ActionResult.Failure("I couldn't press the shutter.")
    }

    /** "Can you find the search bar?": says whether it is there and where. */
    suspend fun find(label: String): ActionResult = withContext(Dispatchers.Default) {
        val svc = NothingAccess.instance ?: return@withContext needAccess("look at the screen")
        clearWay(svc)
        val clean = label.removePrefix("the ").removePrefix("a ").trim()
        val node = if (isSearchLabel(clean)) svc.findEditable() ?: svc.findSearchTrigger()?.first ?: svc.find(listOf("Search"))
        else svc.find(listOf(clean.removeSuffix(" button").removeSuffix(" icon").removeSuffix(" option").removeSuffix(" tab"))) ?: svc.scrollToFind(listOf(clean), 5)
        if (node != null) return@withContext ActionResult.Success("Yes, I can see ${if (isSearchLabel(clean)) "a search box" else clean} ${svc.where(node)}. Say tap $clean and I'll press it.")
        val line = Ocr.read(svc)?.firstOrNull { NothingAccess.norm(it.text).contains(NothingAccess.norm(clean)) }
        if (line != null) {
            val dm = app.resources.displayMetrics
            val y = line.box.centerY().toFloat() / dm.heightPixels
            return@withContext ActionResult.Success("Yes, I can see “${line.text}” ${if (y < 0.25f) "at the top" else if (y > 0.75f) "at the bottom" else "in the middle"} of the screen.")
        }
        ActionResult.Failure("I can't see $clean on this screen.")
    }

    suspend fun type(text: String): ActionResult = withContext(Dispatchers.Default) {
        val svc = NothingAccess.instance ?: return@withContext needAccess("type for you")
        clearWay(svc)
        var v = text.trim()
        // "one two three" -> 123
        if (Regex("^[a-z ]+$").matches(v)) {
            val d = com.demon.nothingassistant.intent.Canon.digits(v)
            if (Regex("^[0-9 ]+$").matches(d)) v = d.replace(" ", "")
        }
        if (svc.setText(v)) return@withContext ActionResult.Success("Typed $v.")
        // No text box is open yet: open the search box (or whatever input is on screen) first, then type.
        ensureSearchField(svc)?.let { f ->
            svc.click(f); settle(120)
            if (svc.setText(v)) return@withContext ActionResult.Success("Typed $v.")
        }
        val hintWords = listOf("message", "type", "write", "enter", "reply", "comment", "note", "name", "email", "password", "username", "url", "address", "number", "phone")
        val box = svc.candidates().firstOrNull { c -> (c.editable || c.clickable) && hintWords.any { c.label.lowercase().contains(it) } }
        if (box != null) {
            svc.click(box.node)
            settle(350)
            svc.waitEditable(1800)?.let { if (svc.setText(v)) return@withContext ActionResult.Success("Typed $v.") }
        }
        ActionResult.Failure("I can't find a box to type in on this screen. Tap one, or tell me which, and I'll type it.")
    }

    suspend fun scroll(forward: Boolean): ActionResult = withContext(Dispatchers.Default) {
        val svc = NothingAccess.instance ?: return@withContext needAccess("scroll")
        clearWay(svc)
        if (svc.scrollStep(forward)) ActionResult.Success(if (forward) "Scrolled down." else "Scrolled up.")
        else ActionResult.Failure("This page doesn't move any further.")
    }

    /** "What's on screen?": the app, the main text, what can be tapped, and any text boxes. Falls back to reading pixels. */
    suspend fun readScreen(): ActionResult = withContext(Dispatchers.Default) {
        val svc = NothingAccess.instance ?: return@withContext needAccess("read the screen")
        clearWay(svc)
        val sc = svc.describeScreen()
        val parts = ArrayList<String>()
        if (sc.app.isNotBlank()) parts.add("You're in ${sc.app}.")
        if (sc.texts.isNotEmpty()) parts.add("I can see: " + sc.texts.take(8).joinToString(". ") { it.take(80) } + ".")
        if (sc.buttons.isNotEmpty()) parts.add("You can tap: " + sc.buttons.take(8).joinToString(", ") + ".")
        if (sc.fields.isNotEmpty()) parts.add("There's a text box" + (if (sc.fields.size > 1) "es" else "") + ".")
        if (sc.texts.size + sc.buttons.size < 5) {
            val ocr = Ocr.read(svc)
            if (!ocr.isNullOrEmpty()) {
                parts.add("Reading the pixels: " + ocr.take(10).joinToString(". ") { it.text.take(80) } + ".")
            }
        }
        if (parts.size <= 1) ActionResult.Failure("I can't make out anything on this screen.")
        else ActionResult.Success(parts.joinToString(" "))
    }
}
