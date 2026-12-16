package com.demon.nothingassistant.action

/**
 * A map of the Settings app: where every option lives (Android 16 and Nothing OS), with the names people use for it.
 * Used two ways: (1) "open pin media player settings" is followed step by step with no AI at all; (2) when the AI does need to
 * step in, the likely routes are handed to it so it goes straight there instead of exploring.
 *
 * Line format:  Page > Sub page > Option[*] ; alias, alias ; @android.intent.ACTION/depth
 *   "A|B" are alternative labels for one step (different Android / Nothing OS wording).
 *   "*" marks a control (switch, slider, choice): the route stops with it visible instead of pressing it.
 *   "@ACTION/n": that intent already opens the first n steps of the path.
 */
object SettingsMap {
    class Entry(val path: List<List<String>>, val control: Boolean, val aliases: List<String>, val action: String?, val depth: Int) {
        val name: String = path.last().first()
        val crumbs: String get() = path.joinToString(" › ") { it.first() }
        val keys: List<String> = (listOf(name) + path.last().drop(1) + aliases).map { norm(it) }.filter { it.isNotEmpty() }.distinct()
        val keyTokens: List<List<String>> = (listOf(name) + path.last().drop(1) + aliases).map { tokens(it) }.filter { it.isNotEmpty() }
    }

    class Match(val entry: Entry, val score: Double)

    private fun norm(s: String) = s.lowercase().filter { it.isLetterOrDigit() }
    private val stopWords = setOf("the", "a", "an", "my", "of", "to", "in", "on", "for", "and", "&", "phone", "mobile", "setting", "settings", "option", "options", "page", "menu", "section", "feature", "mode")
    private fun tokens(s: String) = s.lowercase().replace(Regex("[^a-z0-9 ]"), " ").split(Regex("\\s+")).filter { it.isNotEmpty() && it !in stopWords }

    private const val S = "android.settings."

    private val raw = """
Network & internet ; network, network and internet, connections ; @${S}WIRELESS_SETTINGS/1
Network & internet > Internet|Wi-Fi ; wifi, wi-fi, internet, wireless, wlan ; @${S}WIFI_SETTINGS/2
Network & internet > Internet|Wi-Fi > Wi-Fi preferences ; wifi preferences, wifi scanning, turn on wifi automatically, network notification
Network & internet > Internet|Wi-Fi > Saved networks ; saved wifi, saved networks, forget wifi network, known networks
Network & internet > Internet|Wi-Fi > Add network ; add wifi network, add hidden network, connect hidden wifi
Network & internet > SIMs|Mobile network ; mobile network, sim, sims, cellular, sim settings, dual sim, sim cards ; @${S}NETWORK_OPERATOR_SETTINGS/2
Network & internet > SIMs|Mobile network > Mobile data* ; mobile data, cellular data, data connection
Network & internet > SIMs|Mobile network > Roaming* ; roaming, data roaming ; @${S}DATA_ROAMING_SETTINGS/3
Network & internet > SIMs|Mobile network > Preferred network type ; preferred network, network type, network mode, 5g, 4g, lte, 5g mode
Network & internet > SIMs|Mobile network > Wi-Fi calling* ; wifi calling, wi-fi calling, vowifi
Network & internet > SIMs|Mobile network > VoLTE|4G calling*|Enhanced 4G LTE Mode* ; volte, 4g calling, hd calling, vo lte
Network & internet > SIMs|Mobile network > Access Point Names ; apn, apns, access point names, apn settings
Network & internet > SIMs|Mobile network > App data usage ; data usage, app data usage, mobile data usage, internet usage ; @${S}DATA_USAGE_SETTINGS/3
Network & internet > SIMs|Mobile network > Data warning & limit ; data limit, data warning, data cap
Network & internet > Hotspot & tethering ; hotspot, tethering, hotspot and tethering ; @${S}TETHER_SETTINGS/2
Network & internet > Hotspot & tethering > Wi-Fi hotspot ; wifi hotspot, portable hotspot, hotspot name, hotspot password, mobile hotspot
Network & internet > Hotspot & tethering > USB tethering* ; usb tethering
Network & internet > Hotspot & tethering > Bluetooth tethering* ; bluetooth tethering
Network & internet > Airplane mode* ; airplane mode, flight mode, aeroplane mode ; @${S}AIRPLANE_MODE_SETTINGS/1
Network & internet > Data Saver* ; data saver, data saving
Network & internet > VPN ; vpn, virtual private network ; @${S}VPN_SETTINGS/2
Network & internet > Private DNS ; private dns, dns, dns over tls
Network & internet > Adaptive connectivity* ; adaptive connectivity, auto network switching
Connected devices ; connected devices, connections, devices ; 
Connected devices > Pair new device ; pair device, pair bluetooth, pair new device, connect bluetooth device ; @${S}BLUETOOTH_SETTINGS/1
Connected devices > Connection preferences > Bluetooth ; bluetooth, bt, blue tooth ; @${S}BLUETOOTH_SETTINGS/1
Connected devices > Connection preferences > NFC ; nfc, near field communication, contactless ; @${S}NFC_SETTINGS/2
Connected devices > Connection preferences > Cast ; cast, screen cast, casting, chromecast ; @${S}CAST_SETTINGS/2
Connected devices > Connection preferences > Printing ; printing, print, printers ; @android.settings.ACTION_PRINT_SETTINGS/2
Connected devices > Connection preferences > USB ; usb, usb preferences, usb mode, file transfer, usb settings
Connected devices > Connection preferences > Quick Share|Nearby Share ; quick share, nearby share, share nearby
Connected devices > Connection preferences > Android Auto ; android auto, car mode
Connected devices > Connection preferences > Files received via Bluetooth ; bluetooth received files, bluetooth files
Connected devices > Previously connected devices ; previously connected devices, paired devices, saved bluetooth devices, forget bluetooth device
Apps ; apps, applications, app settings ; @${S}APPLICATION_SETTINGS/1
Apps > All apps|See all apps ; all apps, installed apps, manage apps, app list, app info ; @${S}MANAGE_ALL_APPLICATIONS_SETTINGS/2
Apps > Default apps ; default apps, default app ; @${S}MANAGE_DEFAULT_APPS_SETTINGS/2
Apps > Default apps > Browser app ; default browser, browser app, change browser
Apps > Default apps > Home app ; default launcher, home app, default home app, change launcher
Apps > Default apps > Phone app ; default dialer, phone app, default phone app
Apps > Default apps > SMS app ; default sms, sms app, default messaging app, default messages
Apps > Default apps > Digital assistant app ; default assistant, digital assistant, assistant app, voice assistant, change assistant ; @${S}VOICE_INPUT_SETTINGS/3
Apps > Default apps > Opening links ; opening links, open links, link handling, open supported links
Apps > Default apps > Autofill service ; autofill service, autofill app, password manager
Apps > Special app access ; special app access, special access, special permissions
Apps > Special app access > Display over other apps ; display over other apps, draw over other apps, overlay, appear on top, overlay permission ; @android.settings.action.MANAGE_OVERLAY_PERMISSION/3
Apps > Special app access > Modify system settings ; modify system settings, write settings ; @android.settings.action.MANAGE_WRITE_SETTINGS/3
Apps > Special app access > Usage access|Usage data access ; usage access, usage data access, app usage access ; @${S}USAGE_ACCESS_SETTINGS/3
Apps > Special app access > Notification read, reply & control|Device & app notifications ; notification access, notification listener, notification read access ; @android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS/3
Apps > Special app access > Do Not Disturb access|Modes access ; do not disturb access, dnd access, modes access ; @android.settings.NOTIFICATION_POLICY_ACCESS_SETTINGS/3
Apps > Special app access > Battery optimization|Battery optimisation ; battery optimization, battery optimisation, unrestricted battery, ignore battery optimization ; @${S}IGNORE_BATTERY_OPTIMIZATION_SETTINGS/3
Apps > Special app access > Install unknown apps ; install unknown apps, unknown sources, install from unknown sources, sideload apps ; @${S}MANAGE_UNKNOWN_APP_SOURCES/3
Apps > Special app access > All files access ; all files access, manage all files, file access, manage external storage ; @${S}MANAGE_ALL_FILES_ACCESS_PERMISSION/3
Apps > Special app access > Alarms & reminders ; alarms and reminders, exact alarms, schedule exact alarms
Apps > Special app access > Picture-in-picture ; picture in picture, pip, floating video
Apps > Special app access > Device admin apps|Phone admin apps ; device admin apps, device administrators, admin apps
Apps > Special app access > Premium SMS access ; premium sms
Apps > Special app access > Unrestricted data|Unrestricted data access ; unrestricted data, data saver exception
Apps > Special app access > Wi-Fi control ; wifi control, change wifi state
Apps > Special app access > Media management apps ; media management apps
Apps > Unused apps ; unused apps, hibernation, pause app activity if unused, remove permissions if app unused
Apps > Screen time ; app screen time, app usage time
Notifications ; notifications, notification settings ; @${S}NOTIFICATION_SETTINGS/1
Notifications > Notification history* ; notification history, notification log, past notifications, old notifications ; @${S}NOTIFICATION_HISTORY/2
Notifications > App notifications|Notifications from apps ; app notifications, notifications from apps, per app notifications, manage app notifications
Notifications > Conversations ; conversations, priority conversations
Notifications > Notifications on lock screen|Lock screen notifications|Notifications on lockscreen ; lock screen notifications, notifications on lock screen, hide sensitive notifications
Notifications > Notification cooldown* ; notification cooldown
Notifications > Allow notification snoozing* ; snooze notifications, notification snooze
Notifications > Do Not Disturb|Modes ; do not disturb, dnd, modes, silent mode schedule, focus mode, quiet mode
Notifications > Wireless emergency alerts ; wireless emergency alerts, emergency alerts, amber alerts
Notifications > Flash notification|Flash on notification* ; flash notification, flash on notification, led notification, camera flash notification
Battery ; battery, battery settings, power ; @android.intent.action.POWER_USAGE_SUMMARY/1
Battery > Battery Saver|Battery saver ; battery saver, power saving, power saver, low power mode ; @${S}BATTERY_SAVER_SETTINGS/2
Battery > Battery Saver|Battery saver > Set a schedule ; battery saver schedule, battery saver timing, auto battery saver
Battery > Battery percentage* ; battery percentage, show battery percentage, battery percent
Battery > Adaptive Battery|Adaptive preferences ; adaptive battery, adaptive preferences, smart battery
Battery > Battery usage|App battery usage ; battery usage, battery stats, what is using my battery, app battery usage, battery consumption
Battery > Battery health|Battery Health|Charging ; battery health, battery condition, battery capacity, optimized charging, charging optimization, protect battery
Battery > Background usage limits ; background usage limits, background restrictions, sleeping apps, deep sleeping apps
Storage ; storage, memory, internal storage, phone storage, disk space ; @${S}INTERNAL_STORAGE_SETTINGS/1
Storage > Free up space|Manage storage ; free up space, clean storage, clear storage space, storage manager, clean up
Storage > Storage Manager*|Storage manager* ; smart storage, auto remove backed up photos
Sound & vibration ; sound, sounds, audio, sound settings, sound and vibration, volume ; @${S}SOUND_SETTINGS/1
Sound & vibration > Media ; media volume, media settings, media sound, media output
Sound & vibration > Media > Pin media player* ; pin media player, media player pin, pin the media player, media player, media controls, media player settings, media widget
Sound & vibration > Media > Show media on lock screen*|Media on lock screen* ; media on lock screen, show media on lock screen, lock screen media
Sound & vibration > Media > Media resumption*|Show media recommendations* ; media resume, resume media, media recommendations
Sound & vibration > Media volume* ; media volume, music volume, video volume
Sound & vibration > Call volume* ; call volume, in call volume, voice volume
Sound & vibration > Ring volume*|Ring & notification volume* ; ring volume, ringer volume, ringtone volume, notification volume
Sound & vibration > Alarm volume* ; alarm volume, alarm loudness
Sound & vibration > Vibration & haptics|Vibration|Haptics ; vibration, vibration settings, haptics, haptic feedback, vibrate, vibration and haptics
Sound & vibration > Phone ringtone ; ringtone, phone ringtone, change ringtone, ring tone, call ringtone, set ringtone
Sound & vibration > Default notification sound ; notification sound, notification tone, default notification tone, message tone, change notification sound
Sound & vibration > Default alarm sound ; alarm sound, alarm tone, default alarm tone, change alarm sound
Sound & vibration > Live Caption* ; live caption, captions, auto captions, subtitles
Sound & vibration > Spatial audio* ; spatial audio, 3d audio, surround sound
Sound & vibration > Dial pad tones* ; dial pad tones, keypad tones, dialpad sound
Sound & vibration > Screen locking sound* ; screen locking sound, lock sound, lock screen sound
Sound & vibration > Charging sounds & vibration* ; charging sound, charging sounds, charging vibration
Sound & vibration > Touch sounds*|Tap & click sounds* ; touch sounds, tap sounds, click sounds, touch feedback sound
Sound & vibration > Shortcut to prevent ringing ; shortcut to prevent ringing, prevent ringing, mute shortcut
Sound & vibration > Audio adjustments|Sound effects|Equalizer ; equalizer, sound effects, audio adjustments, sound quality, dolby
Display ; display, display settings, screen settings ; @${S}DISPLAY_SETTINGS/1
Display > Brightness level|Brightness ; brightness, screen brightness, brightness level
Display > Adaptive brightness* ; adaptive brightness, auto brightness, automatic brightness
Display > Dark theme*|Dark mode*|Dark Mode* ; dark mode, dark theme, night theme, black theme
Display > Dark theme|Dark mode > Schedule ; dark mode schedule, dark theme schedule
Display > Night Light|Night light|Eye comfort ; night light, blue light filter, eye comfort, eye protection, warm screen, reading mode ; @${S}NIGHT_DISPLAY_SETTINGS/2
Display > Screen timeout|Sleep|Display timeout ; screen timeout, sleep, display timeout, screen off time, auto lock time, screen sleep
Display > Auto-rotate screen*|Auto rotate* ; auto rotate, auto-rotate, rotation, screen rotation, rotate screen
Display > Smooth Display*|Refresh rate|Screen refresh rate|Smooth display ; refresh rate, screen refresh rate, 120hz, 90hz, 60hz, smooth display, high refresh rate
Display > Font size and style|Display size and text|Text size ; font size, text size, font style, font, display size and text
Display > Display size ; display size, screen zoom, ui size, dpi
Display > Screen saver ; screen saver, daydream ; @${S}DREAM_SETTINGS/2
Display > Lock screen ; lock screen, lockscreen, lock screen settings
Display > Lock screen > Always show time and info*|Always-on display* ; always on display, aod, always show time and info, ambient display
Display > Lock screen > Wallpaper ; lock screen wallpaper
Display > Lock screen > Clock|Lock screen clock ; lock screen clock, clock style
Display > Lift to check phone*|Lift to wake* ; lift to check phone, lift to wake, raise to wake
Display > Screen attention*|Attention aware* ; screen attention, attention aware, stay on while looking
Display > Touch sensitivity*|Screen protector mode* ; touch sensitivity, screen protector mode, glove mode
Display > Colors|Colours|Color mode ; colors, colours, color mode, screen color, color temperature, vivid, natural color
Display > Extra dim* ; extra dim, reduce brightness further
Wallpaper & style ; wallpaper and style, wallpapers, themes, style, personalization
Wallpaper & style > Wallpapers|Change wallpaper ; wallpaper, change wallpaper, set wallpaper, home wallpaper
Wallpaper & style > Colors|Wallpaper colors|Theme colors ; theme colors, wallpaper colors, accent color, themed icons, material you
Wallpaper & style > Icon pack|Icons ; icon pack, icon style, change icons, themed icons
Wallpaper & style > Home screen|Home settings|Home screen settings ; home screen, home settings, home screen settings, launcher settings, nothing launcher, grid size, home screen layout
Accessibility ; accessibility, accessibility settings ; @${S}ACCESSIBILITY_SETTINGS/1
Accessibility > Downloaded apps|Installed apps|Downloaded services ; accessibility services, downloaded apps accessibility, installed accessibility, accessibility apps, accessibility permission
Accessibility > TalkBack ; talkback, screen reader, voice feedback
Accessibility > Select to Speak ; select to speak, read aloud, speak screen
Accessibility > Live Caption* ; accessibility live caption, captions accessibility
Accessibility > Caption preferences ; caption preferences, caption size, subtitle style, subtitles
Accessibility > Hearing devices|Hearing aids ; hearing devices, hearing aids, hearing aid compatibility
Accessibility > Audio adjustment|Mono audio* ; mono audio, audio balance, audio adjustment
Accessibility > Magnification ; magnification, zoom screen, magnify screen, screen magnifier
Accessibility > Color and motion > Remove animations*|Reduce animations* ; remove animations, reduce animations, reduce motion, disable animations
Accessibility > Color and motion > Color correction ; color correction, colorblind mode, color blind, daltonizer
Accessibility > Color and motion > Color inversion* ; color inversion, invert colors, negative colors
Accessibility > Color and motion > Extra dim* ; extra dim, dim screen more
Accessibility > Display size and text > Bold text* ; bold text, make text bold
Accessibility > Display size and text > High contrast text* ; high contrast text, high contrast
Accessibility > Interaction controls > Touch & hold delay ; touch and hold delay, long press delay, press and hold delay
Accessibility > Interaction controls > Auto click ; auto click, dwell click, click after pointer stops
Accessibility > Accessibility Menu ; accessibility menu, assistant menu, floating menu, accessibility button
Accessibility > Volume key shortcut ; volume key shortcut, accessibility shortcut, accessibility button shortcut
Accessibility > Timing controls > Time to take action ; time to take action, accessibility timeout
Security & privacy ; security, privacy, security and privacy, safety ; @${S}SECURITY_SETTINGS/1
Security & privacy > Device unlock > Screen lock ; screen lock, lock screen password, change pin, change password, pattern lock, lock type, set pin
Security & privacy > Device unlock > Fingerprint|Fingerprint Unlock|Face & Fingerprint Unlock|Fingerprint & face unlock ; fingerprint, add fingerprint, fingerprint unlock, biometric, biometrics ; @${S}BIOMETRIC_ENROLL/3
Security & privacy > Device unlock > Face unlock|Face Unlock|Face & Fingerprint Unlock ; face unlock, add face, face recognition, face lock
Security & privacy > Device unlock > Smart Lock|Extend Unlock ; smart lock, extend unlock, trusted places, trusted devices, on-body detection
Security & privacy > Privacy|Privacy controls > Permission manager ; permission manager, app permissions, permissions, camera permission, microphone permission, location permission, contacts permission
Security & privacy > Privacy|Privacy controls > Privacy dashboard ; privacy dashboard, permission usage, permission history, who used my camera
Security & privacy > Privacy|Privacy controls > Camera access* ; camera access, block camera, camera toggle, camera privacy
Security & privacy > Privacy|Privacy controls > Microphone access* ; microphone access, block microphone, mic access, mic toggle, microphone privacy
Security & privacy > Privacy|Privacy controls > Show clipboard access* ; clipboard access, show clipboard access
Security & privacy > Privacy|Privacy controls > Show passwords* ; show passwords, show password as typing, show passwords while typing
Security & privacy > Privacy|Privacy controls > Ads|Ads > Delete advertising ID ; advertising id, ads, reset advertising id, delete advertising id, personalised ads, ads privacy
Security & privacy > Privacy|Privacy controls > Notifications on lock screen ; sensitive notifications, lock screen privacy
Security & privacy > More security & privacy|More security settings > Device admin apps|Phone admin apps ; device admin apps, device administrators, phone admin apps
Security & privacy > More security & privacy|More security settings > Encryption & credentials ; encryption, credentials, install certificate, user certificates, clear credentials
Security & privacy > More security & privacy|More security settings > Screen pinning|App pinning ; screen pinning, app pinning, pin screen, pin app
Security & privacy > More security & privacy|More security settings > SIM card lock|SIM lock ; sim lock, sim pin, sim card lock, lock sim card
Security & privacy > More security & privacy|More security settings > Install unknown apps ; unknown apps, install unknown apps, unknown sources
Security & privacy > Find Hub|Find My Device|Find Device ; find hub, find my device, find my phone, find device, locate phone, lost phone
Security & privacy > Google Play Protect|App security ; play protect, google play protect, scan apps, app security, malware scan
Security & privacy > Security update|Security & updates ; security update, security patch, security patch level, google play system update, play system update
Location ; location, gps, location services ; @${S}LOCATION_SOURCE_SETTINGS/1
Location > Use location* ; use location, location on off, turn on location, location toggle, gps toggle
Location > App location permissions|App permissions ; app location permissions, location permissions, location access for apps
Location > Location services > Google Location Accuracy* ; google location accuracy, improve location accuracy, location accuracy
Location > Location services > Wi-Fi scanning*|Wi-Fi and Bluetooth scanning ; wifi scanning, bluetooth scanning, scanning, wifi and bluetooth scanning
Location > Location services > Emergency Location Service ; emergency location service, emergency location
Location > Location services > Timeline|Location History ; timeline, location history, google timeline
Safety & emergency ; safety and emergency, emergency, safety
Safety & emergency > Emergency SOS ; emergency sos, sos, power button emergency, press power button 5 times
Safety & emergency > Medical information ; medical information, medical info, medical id, blood group
Safety & emergency > Emergency contacts ; emergency contacts, emergency contact, sos contacts
Safety & emergency > Wireless emergency alerts ; wireless emergency alerts, emergency alerts, amber alerts, government alerts
Passwords, passkeys & accounts|Passwords & accounts|Accounts ; accounts, passwords and accounts, passwords, passkeys, account settings, sync accounts ; @${S}ADD_ACCOUNT_SETTINGS/1
Passwords, passkeys & accounts|Passwords & accounts|Accounts > Add account ; add account, add google account, add email account, sign in to google, add gmail account ; @${S}ADD_ACCOUNT_SETTINGS/2
Passwords, passkeys & accounts|Passwords & accounts|Accounts > Automatically sync app data* ; sync, auto sync, automatically sync app data, background sync, sync data ; @${S}SYNC_SETTINGS/2
Passwords, passkeys & accounts|Passwords & accounts|Accounts > Preferred service|Autofill service ; autofill, password autofill, autofill service, preferred service
Digital Wellbeing & parental controls ; digital wellbeing, screen time, parental controls, app timers, wellbeing
Digital Wellbeing & parental controls > Bedtime mode|Bedtime ; bedtime mode, bedtime, wind down, sleep mode, grayscale at night
Digital Wellbeing & parental controls > Focus mode ; focus mode, pause distracting apps
Digital Wellbeing & parental controls > Dashboard|Show your usage data ; screen time dashboard, usage dashboard, app usage time, phone usage, screen time today
Digital Wellbeing & parental controls > Parental controls ; parental controls, family link, kids mode, supervise child
Digital Wellbeing & parental controls > Show icon in the app list* ; digital wellbeing icon
Google ; google settings, google services, google account settings
Google > Backup ; google backup, backup to google, back up phone, google one backup
Google > Autofill with Google ; autofill with google, google autofill, google password manager
Google > Devices & sharing ; devices and sharing, google devices, nearby sharing
Google > All services > Ads ; google ads settings
System ; system, system settings, general
System > Languages & input|Languages ; languages and input, languages, input settings, region settings ; @${S}LOCALE_SETTINGS/2
System > Languages & input|Languages > Languages|System languages ; language, change language, phone language, system language, display language, add language
System > Languages & input|Languages > App languages ; app languages, per app language, app language
System > Languages & input|Languages > On-screen keyboard|Keyboard ; keyboard, on-screen keyboard, gboard, virtual keyboard, change keyboard, keyboard settings ; @${S}INPUT_METHOD_SETTINGS/3
System > Languages & input|Languages > Physical keyboard ; physical keyboard, external keyboard, hardware keyboard
System > Languages & input|Languages > Voice input ; voice input, voice typing, speech input ; @${S}VOICE_INPUT_SETTINGS/3
System > Languages & input|Languages > Text-to-speech output ; text to speech, tts, text-to-speech output, speech rate, narration voice
System > Languages & input|Languages > Spell checker ; spell checker, spelling, spellcheck
System > Languages & input|Languages > Personal dictionary ; personal dictionary, custom words, user dictionary
System > Languages & input|Languages > Pointer speed ; pointer speed, mouse speed, trackpad speed
System > Languages & input|Languages > Autofill service ; autofill service, autofill, password manager
System > Gestures ; gestures, motion gestures, shortcuts
System > Gestures > System navigation ; system navigation, navigation mode, gesture navigation, 3 button navigation, three button navigation, navigation bar, navigation buttons
System > Gestures > Quick Tap|Quick tap* ; quick tap, double tap back, back tap, tap back of phone
System > Gestures > Double tap to check phone*|Tap to check phone* ; double tap to check phone, double tap to wake, tap to wake
System > Gestures > Press and hold power button|Power button ; power button, hold power button, power button assistant, power button menu, side key
System > Gestures > Jump to camera*|Open camera* ; jump to camera, double press power for camera, open camera shortcut
System > Gestures > Flip to Shhh*|Flip to shhh* ; flip to shhh, flip to silence, flip to mute, flip phone to silence
System > Gestures > Swipe fingerprint for notifications* ; swipe fingerprint, fingerprint swipe, fingerprint notifications
System > Gestures > One-handed mode* ; one handed mode, one-handed mode, one hand mode, reachability
System > Gestures > Screenshot gesture|Three finger screenshot* ; three finger screenshot, screenshot gesture, swipe to screenshot
System > Date & time ; date and time, date, time, clock settings, time settings ; @${S}DATE_SETTINGS/2
System > Date & time > Set time automatically*|Use network-provided time* ; automatic time, set time automatically, network time, auto time
System > Date & time > Set time zone automatically* ; automatic time zone, auto time zone, set time zone automatically
System > Date & time > Time zone ; time zone, timezone, change time zone, select time zone
System > Date & time > Use 24-hour format*|Use locale default ; 24 hour format, 24 hour clock, 12 hour format, use 24-hour format, military time
System > Date & time > Set date ; set date, change date, set time, change time, manual time
System > Backup|Backup & restore ; backup, backup and restore, backup settings, restore data
System > Backup|Backup & restore > Backup by Google One*|Back up now ; google one backup, back up now, backup by google one
System > System update|Software updates|Software update ; system update, software update, update phone, check for updates, ota, android update, nothing os update ; @${S}SYSTEM_UPDATE_SETTINGS/2
System > Developer options ; developer options, developer settings, dev options, developer menu, developer mode, dev settings ; @${S}APPLICATION_DEVELOPMENT_SETTINGS/2
System > Developer options > USB debugging* ; usb debugging, adb, android debug bridge, enable adb
System > Developer options > Wireless debugging* ; wireless debugging, wifi debugging, adb wireless, adb over wifi, pair device with pairing code
System > Developer options > Stay awake* ; stay awake, keep screen on while charging, screen on while charging
System > Developer options > OEM unlocking* ; oem unlocking, bootloader unlock, unlock bootloader
System > Developer options > Don't keep activities* ; dont keep activities, destroy activities
System > Developer options > Window animation scale ; window animation scale, animation scale, window animations
System > Developer options > Transition animation scale ; transition animation scale, transition animations
System > Developer options > Animator duration scale ; animator duration scale, animator duration, animation speed, animation duration
System > Developer options > Show touches* ; show touches, touch visualization, show taps
System > Developer options > Pointer location* ; pointer location, touch coordinates
System > Developer options > Select mock location app ; mock location, mock location app, fake gps, fake location
System > Developer options > Default USB configuration|Select USB configuration ; default usb configuration, usb configuration, usb default mode
System > Developer options > Background process limit ; background process limit, limit background processes
System > Developer options > Override force-dark*|Override force dark* ; force dark, override force dark, force dark mode apps
System > Developer options > Force 4x MSAA* ; force 4x msaa, msaa
System > Developer options > Disable absolute volume* ; disable absolute volume, absolute volume, bluetooth volume bug
System > Developer options > Bluetooth HCI snoop log ; bluetooth hci snoop log, hci snoop
System > Developer options > Running services ; running services, running processes, memory usage, process stats
System > Developer options > Take bug report ; bug report, take bug report
System > Developer options > Force RTL layout direction* ; force rtl, rtl layout
System > Developer options > Show layout bounds* ; show layout bounds, layout bounds
System > Developer options > Profile GPU rendering ; gpu rendering, profile gpu, gpu profile
System > Developer options > Show CPU usage* ; cpu usage overlay
System > Reset options|Reset ; reset options, reset, reset phone, factory reset options
System > Reset options|Reset > Reset Wi-Fi, mobile & Bluetooth|Reset network settings ; reset network settings, reset wifi, reset bluetooth, reset wifi mobile and bluetooth, network reset
System > Reset options|Reset > Reset app preferences ; reset app preferences, reset app settings, reset all app preferences
System > Reset options|Reset > Erase all data (factory reset)|Erase all data ; factory reset, erase all data, wipe phone, format phone, reset to factory settings
System > Multiple users|Users ; multiple users, users, guest user, add user, guest mode
System > Nothing OS|Software info ; nothing os version, software info, os version
About phone ; about phone, about device, phone info, device info, about ; @${S}DEVICE_INFO_SETTINGS/1
About phone > Device name ; device name, phone name, rename phone, change phone name, bluetooth name, hotspot name
About phone > Android version ; android version, which android, android build, android security patch, security patch level
About phone > Build number ; build number, tap build number, enable developer options, unlock developer options
About phone > Model & hardware|Model ; model, model number, hardware, hardware info, model and hardware, serial number
About phone > Legal information|Legal ; legal information, open source licenses, licenses, terms
About phone > SIM status|Phone number ; phone number, my number, sim status, imei, imei number, mobile number
About phone > IMEI ; imei, imei number, device imei
About phone > Software info|Nothing OS version ; software info, software information, nothing os version, os version, baseband version, kernel version
About phone > Battery information|Battery info ; battery info, battery information, battery model
About phone > Regulatory labels|Regulatory information ; regulatory labels, regulatory information, certifications
""".trimIndent()

    val all: List<Entry> by lazy {
        raw.lines().mapNotNull { line ->
            val l = line.trim()
            if (l.isEmpty()) return@mapNotNull null
            val parts = l.split(";").map { it.trim() }
            val pathPart = parts.getOrNull(0).orEmpty()
            if (pathPart.isEmpty()) return@mapNotNull null
            val control = pathPart.contains("*")
            val steps = pathPart.split(">").map { st -> st.split("|").map { it.replace("*", "").trim() }.filter { it.isNotEmpty() } }.filter { it.isNotEmpty() }
            if (steps.isEmpty()) return@mapNotNull null
            val aliases = parts.getOrNull(1).orEmpty().split(",").map { it.trim() }.filter { it.isNotEmpty() }
            val act = parts.getOrNull(2)?.takeIf { it.startsWith("@") }?.removePrefix("@")
            val action = act?.substringBefore("/")?.trim()?.takeIf { it.isNotEmpty() }
            val depth = act?.substringAfter("/", "")?.trim()?.toIntOrNull() ?: (if (action != null) 1 else 0)
            Entry(steps, control, aliases, action, depth.coerceIn(0, steps.size))
        }
    }

    private val lead = Regex("^(?:(?:please|hey|ok|okay|can you|could you|would you|will you|i want to|i wanna|i need to|let me|take me to|bring me to|get me to|navigate to|go to|go into|open up|open|show me|show|find me|find|where is|where's|where are|launch|start|bring up|pull up|look for|search for|i want|i need)\\s+)+", RegexOption.IGNORE_CASE)
    private val tail = Regex("\\s+(?:please|for me|now|in settings|from settings|inside settings|in the settings|in my phone|on my phone|on my device|in phone settings|settings page|settings menu|settings option|setting option|settings|setting|option|options|page|menu|section|feature)$", RegexOption.IGNORE_CASE)
    private val toggleVerb = Regex("^(?:please\\s+)?(?:turn|switch|toggle|enable|disable|set|change|increase|decrease|raise|lower|mute|unmute|make|put)\\b", RegexOption.IGNORE_CASE)
    private val navVerb = Regex("^(?:please\\s+|hey\\s+|can you\\s+|could you\\s+)?(?:open|go to|go into|show|take me|bring me|get me to|navigate|launch|find|where|bring up|pull up|look for)\\b", RegexOption.IGNORE_CASE)
    private val trailing = Regex("\\b(?:settings?|options?|page|menu)$", RegexOption.IGNORE_CASE)

    /** What the person asked for, with the polite and filler words taken away: "open the pin media player settings" -> "pin media player". */
    fun clean(text: String): String {
        var t = text.trim().trim('.', '!', '?', ',').lowercase()
        t = t.replace(Regex("\\btime[- ]out\\b"), "timeout").replace(Regex("\\bscreen time how to\\b"), "screen timeout")
        t = lead.replace(t, "")
        var prev: String
        do { prev = t; t = tail.replace(t, "").trim() } while (t != prev)
        t = t.removePrefix("the ").removePrefix("my ").trim()
        return t
    }

    private fun scoreOf(q: String, qTokens: List<String>, e: Entry): Double {
        val nq = norm(q)
        var best = 0.0
        for (k in e.keys) {
            if (k == nq) { best = 1.0; break }
            if (nq.length >= 5 && k.length >= 5) {
                val s = Fuzzy.similarity(nq, k)
                if (s >= 0.86) best = maxOf(best, s - 0.02)
            }
        }
        if (best < 1.0 && qTokens.isNotEmpty()) for (kt in e.keyTokens) {
            if (kt.size >= 2 && qTokens.containsAll(kt)) best = maxOf(best, 0.9 - 0.02 * (qTokens.size - kt.size).coerceAtMost(3))
            else if (qTokens.size >= 2 && kt.containsAll(qTokens)) best = maxOf(best, 0.86 - 0.02 * (kt.size - qTokens.size).coerceAtMost(3))
            else if (qTokens.size == 1 && kt.size == 1 && qTokens[0] == kt[0]) best = maxOf(best, 0.95)
        }
        return best
    }

    /** The settings entry the sentence names, if one is named clearly enough. */
    fun find(text: String, min: Double = 0.84): Match? {
        val q = clean(text)
        if (q.length < 3) return null
        val qt = tokens(q)
        val hits = all.map { Match(it, scoreOf(q, qt, it)) }.filter { it.score >= min }
        // The highest score wins; at a tie the more specific entry (longer path) is the one meant.
        return hits.maxWithOrNull(compareBy<Match>({ it.score }, { it.entry.path.size }))
    }

    /**
     * A request to GO to a setting (not to change it): "open pin media player settings", "where is private DNS", "take me to developer options".
     * Null when it is a change ("turn on", "set") or the words are not about a settings entry.
     */
    fun navGoal(text: String): Match? {
        val t = text.trim().trim('.', '!', '?')
        if (t.split(Regex("\\s+")).size > 12) return null
        if (toggleVerb.containsMatchIn(t)) return null
        val verb = navVerb.containsMatchIn(t)
        val endsWithSettings = trailing.containsMatchIn(t)
        if (!verb && !endsWithSettings) return null
        return find(t)
    }

    /** Likely routes for a request, for the AI to start from (even when nothing matched clearly). */
    fun hints(text: String, n: Int = 4): String {
        val q = clean(text)
        val qt = tokens(q).filter { it.length > 2 }
        if (qt.isEmpty()) return ""
        val scored = all.map { e ->
            val set = e.keyTokens.flatten().toSet() + tokens(e.crumbs).toSet()
            val overlap = qt.count { it in set }
            val direct = scoreOf(q, qt, e)
            e to (overlap.toDouble() / qt.size + direct)
        }.filter { it.second >= 0.6 }.sortedByDescending { it.second }.take(n)
        if (scored.isEmpty()) return ""
        return "\nKNOWN SETTINGS ROUTES on this phone (from the map; labels can differ slightly, so match by meaning):\n" +
            scored.joinToString("\n") { (e, _) -> "- " + e.crumbs + (if (e.control) "  (a control: switch/choice)" else "") + (e.action?.let { "  [intent $it opens ${e.path.take(e.depth).joinToString(" › ") { p -> p.first() }}]" } ?: "") }
    }
}
