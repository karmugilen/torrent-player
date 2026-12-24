import QtQuick
import QtQuick.Controls
import QtQuick.Controls.Material
import QtQuick.Layouts

// Settings, in the order and wording of Android's SettingsScreen.kt. Desktop-only rows:
// the mpv window choice, Start at login and the theme note under Appearance.
Page {
    id: page
    readonly property string pageTitle: qsTr("Settings")
    background: Rectangle { color: "#0e0e10" }
    focus: true

    // Storage and cache figures are read from disk: refreshed on open, every few
    // seconds while the page is shown, and after an action that changes them.
    property int diskTick: 0
    readonly property double managedBytes: { diskTick; return library.managedBytes() }
    readonly property double freeBytes: { diskTick; return library.freeBytes() }
    readonly property double cacheBytes: { diskTick; return library.orphanCacheBytes() }
    Timer { interval: 5000; repeat: true; running: page.visible; onTriggered: page.diskTick++ }
    Connections {
        target: library
        function onSaveDirectoryChanged() { page.diskTick++ }
        function onCountChanged() { page.diskTick++ }
    }

    // Tablet-style hub: two panes on a wide window, drill-in on a narrow one.
    property string category: ""
    readonly property bool twoPane: width >= 840
    readonly property bool showingHub: twoPane || category === ""
    readonly property bool showingDetail: twoPane || category !== ""
    readonly property var hubGroups: [
        {
            title: qsTr("Library and playback"),
            items: [
                { id: "playback", title: qsTr("Playback"), sub: qsTr("Video player, Direct Play and streaming") },
                { id: "appearance", title: qsTr("Appearance"), sub: qsTr("Theme and motion") },
                { id: "storage", title: qsTr("Storage"), sub: qsTr("Save folder and memory per torrent") }
            ]
        },
        {
            title: qsTr("Network and seeding"),
            items: [
                { id: "connections", title: qsTr("Connections"), sub: qsTr("Network, speed limit and peers") },
                { id: "seeding", title: qsTr("Seeding"), sub: qsTr("Share finished downloads") }
            ]
        },
        {
            title: qsTr("System"),
            items: [
                { id: "maintenance", title: qsTr("Maintenance"), sub: qsTr("Cache, transfers and startup") },
                { id: "experimental", title: qsTr("Experimental"), sub: qsTr("Anti-DPI and features in test") },
                { id: "about", title: qsTr("About"), sub: qsTr("Privacy, source and version") }
            ]
        }
    ]

    function categoryTitle(id) {
        switch (id) {
        case "playback": return qsTr("Playback")
        case "appearance": return qsTr("Appearance")
        case "storage": return qsTr("Storage")
        case "connections": return qsTr("Connections")
        case "seeding": return qsTr("Seeding")
        case "maintenance": return qsTr("Maintenance")
        case "experimental": return qsTr("Experimental")
        case "about": return qsTr("About")
        default: return qsTr("Settings")
        }
    }
    function goBack() {
        if (!twoPane && category !== "") {
            category = ""
            return true
        }
        return false
    }
    onTwoPaneChanged: if (twoPane && category === "") category = "playback"
    Component.onCompleted: if (twoPane) category = "playback"

    // The labels Android shows (policy.json optionLabels), translatable.
    function optionLabel(key, value) {
        switch (key) {
        case "builtInPlayer": return value ? qsTr("Built-in player") : qsTr("mpv window")
        case "directPlayDefault": return value ? qsTr("Direct Play") : qsTr("Download")
        case "idleDropMinutes":
            return value === 0 ? qsTr("Off") : value === 5 ? qsTr("5 min") : value === 15 ? qsTr("15 min")
                 : value === 30 ? qsTr("30 min") : String(value)
        case "networkPolicy":
            return value === "ANY" ? qsTr("Any network") : value === "WIFI_ONLY" ? qsTr("Wi-Fi") : qsTr("Unmetered")
        case "downloadRateKiB":
            return value === 0 ? qsTr("None") : value === 1024 ? qsTr("1 MB/s") : value === 4096 ? qsTr("4 MB/s")
                 : value === 8192 ? qsTr("8 MB/s") : String(value)
        case "seedRatioMilli":
            return value === 500 ? qsTr("0.5×") : value === 1000 ? qsTr("1×") : value === 2000 ? qsTr("2×") : String(value)
        case "seedTimeMinutes":
            return value === 15 ? qsTr("15 min") : value === 60 ? qsTr("1 hour") : value === 180 ? qsTr("3 hours") : String(value)
        case "seedUploadKiB": return value + " KiB/s"
        }
        return String(value)
    }

    // Why torrent data waits under "Transfer on" (empty when it flows).
    readonly property string networkReason: {
        if (!deviceStatus.connected)
            return qsTr("Waiting for a network.")
        if (settings.networkPolicy === "WIFI_ONLY" && !deviceStatus.wifi)
            return qsTr("Waiting for Wi-Fi.")
        if (settings.networkPolicy === "UNMETERED" && deviceStatus.metered)
            return qsTr("Waiting for an unmetered network.")
        return ""
    }

    // Keeps the focused control in view while tabbing through the page.
    function ensureVisible(item) {
        if (!item)
            return
        let p = item
        while (p && p !== column)
            p = p.parent
        if (!p)
            return
        const top = item.mapToItem(column, 0, 0).y + column.y
        const bottom = top + item.height
        const margin = 24
        if (top - margin < settingsFlick.contentY)
            settingsFlick.contentY = Math.max(0, top - margin)
        else if (bottom + margin > settingsFlick.contentY + settingsFlick.height)
            settingsFlick.contentY = Math.min(settingsFlick.contentHeight - settingsFlick.height, bottom + margin - settingsFlick.height)
    }
    Connections {
        target: page.Window.window
        function onActiveFocusItemChanged() {
            if (page.StackView.status === StackView.Active)
                page.ensureVisible(page.Window.activeFocusItem)
        }
    }

    readonly property Flickable activeFlick: page.showingDetail ? settingsFlick : hubFlick

    // Arrows, Page Up/Down, Home and End scroll when no control has the keys.
    Keys.onPressed: (event) => {
        const flick = page.activeFlick
        if (!flick)
            return
        const step = event.key === Qt.Key_Up ? -60 : event.key === Qt.Key_Down ? 60
                   : event.key === Qt.Key_PageUp ? -flick.height * 0.9
                   : event.key === Qt.Key_PageDown ? flick.height * 0.9
                   : event.key === Qt.Key_Home ? -flick.contentHeight
                   : event.key === Qt.Key_End ? flick.contentHeight : 0
        if (step === 0)
            return
        flick.contentY = Math.max(0, Math.min(Math.max(0, flick.contentHeight - flick.height), flick.contentY + step))
        event.accepted = true
    }

    header: Rectangle {
        color: "#0e0e10"
        implicitHeight: headerRow.implicitHeight + (win.compact ? 8 : 16)
        RowLayout {
            id: headerRow
            anchors { left: parent.left; right: parent.right; verticalCenter: parent.verticalCenter
                      leftMargin: win.compact ? 4 : 12; rightMargin: win.pageMargin }
            spacing: 4
            IconToolButton {
                id: backButton
                iconName: "back"
                tip: qsTr("Back (Esc)")
                onClicked: { if (!page.goBack()) stack.pop() }
                FocusRing { target: backButton }
            }
            Label {
                text: page.twoPane || page.category === "" ? qsTr("Settings") : page.categoryTitle(page.category)
                font.pixelSize: win.compact ? 19 : 22
                font.weight: Font.DemiBold
                color: win.textColor
                elide: Text.ElideRight
                Layout.fillWidth: true
            }
            // The whole app's speeds, handy while changing the limits below.
            Label {
                visible: library.downloadSpeed > 0 || library.uploadSpeed > 0
                text: "↓ " + fmt.speed(library.downloadSpeed) + "   ↑ " + fmt.speed(library.uploadSpeed)
                color: win.muted
                font.pixelSize: win.compact ? 12 : 13
                elide: Text.ElideRight
                horizontalAlignment: Text.AlignRight
                Layout.maximumWidth: Math.max(80, page.width * 0.45)
                Accessible.name: qsTr("Download %1, upload %2").arg(fmt.speed(library.downloadSpeed)).arg(fmt.speed(library.uploadSpeed))
            }
        }
    }

    RowLayout {
        anchors.fill: parent
        spacing: 0

        Flickable {
            id: hubFlick
            objectName: "settingsHub"
            visible: page.showingHub
            Layout.preferredWidth: page.twoPane ? Math.round(parent.width * 0.38) : parent.width
            Layout.fillWidth: !page.twoPane
            Layout.fillHeight: true
            Layout.minimumWidth: 0
            contentWidth: width
            contentHeight: hubColumn.height + 40
            clip: true
            boundsBehavior: Flickable.StopAtBounds
            ScrollBar.vertical: ScrollBar { policy: hubFlick.contentHeight > hubFlick.height ? ScrollBar.AsNeeded : ScrollBar.AlwaysOff }
            WheelScroll {
                flickable: hubFlick
                lineHeight: 48
            }

            ColumnLayout {
                id: hubColumn
                width: hubFlick.width - (win.compact ? 16 : 28)
                x: win.compact ? 8 : 16
                y: win.compact ? 4 : 8
                spacing: 20

                Repeater {
                    model: page.hubGroups
                    delegate: ColumnLayout {
                        required property var modelData
                        Layout.fillWidth: true
                        spacing: 6
                        Label {
                            text: modelData.title
                            color: theme.accent
                            font.pixelSize: 12
                            font.weight: Font.DemiBold
                            leftPadding: 4
                            Layout.fillWidth: true
                        }
                        Repeater {
                            model: modelData.items
                            delegate: Item {
                                id: hubItem
                                required property var modelData
                                Layout.fillWidth: true
                                implicitHeight: hubRow.implicitHeight + 12
                                readonly property bool selected: page.twoPane && page.category === modelData.id
                                Rectangle {
                                    anchors.fill: parent
                                    radius: win.radius
                                    color: parent.selected ? Qt.rgba(theme.accent.r, theme.accent.g, theme.accent.b, 0.16)
                                           : hubMouse.containsMouse ? win.surfaceHigh : "transparent"
                                    border.color: parent.selected ? theme.accent : "transparent"
                                }
                                MouseArea {
                                    id: hubMouse
                                    anchors.fill: parent
                                    hoverEnabled: true
                                    cursorShape: Qt.PointingHandCursor
                                    onClicked: page.category = modelData.id
                                }
                                RowLayout {
                                    id: hubRow
                                    anchors { left: parent.left; right: parent.right; verticalCenter: parent.verticalCenter; leftMargin: 12; rightMargin: 12 }
                                    spacing: 12
                                    ColumnLayout {
                                        Layout.fillWidth: true
                                        spacing: 2
                                        Label {
                                            Layout.fillWidth: true
                                            text: modelData.title
                                            color: hubItem.selected ? theme.accent : win.textColor
                                            font.pixelSize: 15
                                            font.weight: hubItem.selected ? Font.DemiBold : Font.Normal
                                            wrapMode: Text.Wrap
                                        }
                                        Label {
                                            Layout.fillWidth: true
                                            text: modelData.sub
                                            color: win.muted
                                            font.pixelSize: 12
                                            wrapMode: Text.Wrap
                                            maximumLineCount: 1
                                            elide: Text.ElideRight
                                        }
                                    }
                                    Label {
                                        visible: !page.twoPane
                                        text: "›"
                                        color: win.muted
                                        font.pixelSize: 22
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        Flickable {
        id: settingsFlick
        objectName: "settingsFlick"
        visible: page.showingDetail
        Layout.fillWidth: true
        Layout.fillHeight: true
        opacity: visible ? 1 : 0
        Behavior on opacity { enabled: !settings.reducedEffects; NumberAnimation { duration: 160 } }
        contentWidth: width
        contentHeight: column.height + 48
        clip: true
        // WheelScroll applies compositor deltas 1:1 (including ScrollMomentum).
        boundsBehavior: Flickable.StopAtBounds
        ScrollBar.vertical: ScrollBar { policy: settingsFlick.contentHeight > settingsFlick.height ? ScrollBar.AsNeeded : ScrollBar.AlwaysOff }
        WheelScroll {
            flickable: settingsFlick
            lineHeight: 48
        }

        ColumnLayout {
            id: column
            width: Math.min(760, settingsFlick.width - 2 * win.pageMargin)
            x: Math.max(0, (settingsFlick.width - width) / 2)
            y: win.compact ? 4 : 8
            spacing: win.compact ? 16 : 20

            // ---- Video player (first, as on Android) ----
            SettingsGroup {
                visible: page.category === "playback"
                title: qsTr("Video player")
                ChoiceSetting {
                    title: qsTr("Video player")
                    supporting: settings.builtInPlayer
                                ? qsTr("Built-in: plays inside this app and fetches the spot you seek to first.")
                                : qsTr("mpv window: opens the stream in mpv in its own window.")
                    options: settings.options("builtInPlayer")
                    selected: settings.builtInPlayer
                    labelFor: (v) => page.optionLabel("builtInPlayer", v)
                    onSelect: (v) => { settings.builtInPlayer = v }
                }
            }

            // ---- Downloads ----
            SettingsGroup {
                visible: page.category === "storage"
                title: qsTr("Downloads")
                SettingRow {
                    title: qsTr("Save folder")
                    supporting: library.saveDirectory
                    Button {
                        id: changeFolder
                        text: qsTr("Change")
                        flat: true
                        onClicked: picker.open("directory")
                        FocusRing { target: changeFolder }
                    }
                }
                ProgressBar {
                    Layout.fillWidth: true
                    visible: page.freeBytes >= 0
                    from: 0
                    to: 1
                    value: page.managedBytes / Math.max(1, page.managedBytes + page.freeBytes)
                    Accessible.name: qsTr("Storage used by downloads")
                }
                Label {
                    Layout.fillWidth: true
                    color: win.muted
                    font.pixelSize: 12
                    wrapMode: Text.Wrap
                    text: page.freeBytes >= 0
                          ? qsTr("%1 used by downloads · %2 free").arg(fmt.bytes(page.managedBytes)).arg(fmt.bytes(page.freeBytes))
                          : qsTr("Free space unavailable")
                }
                Button {
                    id: defaultFolder
                    visible: settings.downloadFolder !== "" && settings.downloadFolder !== settings.defaultDownloadFolder
                    text: qsTr("Use Downloads/Torrent Player again")
                    flat: true
                    Layout.fillWidth: true
                    leftPadding: 0
                    rightPadding: 0
                    topPadding: 6
                    bottomPadding: 6
                    topInset: 0
                    bottomInset: 0
                    background: Rectangle {
                        radius: win.smallRadius
                        color: defaultFolder.hovered ? win.surfaceHigh : "transparent"
                    }
                    onClicked: {
                        library.setSaveDirectory(settings.defaultDownloadFolder)
                        settings.downloadFolder = ""
                    }
                    contentItem: Label {
                        text: defaultFolder.text
                        color: theme.accent
                        font: defaultFolder.font
                        wrapMode: Text.Wrap
                        horizontalAlignment: Text.AlignLeft
                    }
                    FocusRing { target: defaultFolder }
                }
                Divider {}
                ChoiceSetting {
                    title: qsTr("When adding a torrent")
                    supporting: settings.directPlayDefault
                                ? qsTr("Direct Play streams the video from RAM and saves only what makes it open fast. Both stay available each time.")
                                : qsTr("Download saves the selected files for offline play. Both stay available each time.")
                    options: settings.options("directPlayDefault")
                    selected: settings.directPlayDefault
                    labelFor: (v) => page.optionLabel("directPlayDefault", v)
                    onSelect: (v) => { settings.directPlayDefault = v }
                }
            }

            // ---- Playback ----
            SettingsGroup {
                visible: page.category === "playback"
                title: qsTr("Playback")
                ChoiceSetting {
                    title: qsTr("Stop idle Direct Play")
                    supporting: qsTr("Frees memory when the player is closed and nothing has played for this long. Play starts it again.")
                    options: settings.options("idleDropMinutes")
                    selected: settings.idleDropMinutes
                    labelFor: (v) => page.optionLabel("idleDropMinutes", v)
                    onSelect: (v) => { settings.idleDropMinutes = v }
                }
            }

            // ---- Network ----
            SettingsGroup {
                visible: page.category === "connections"
                title: qsTr("Network")
                ChoiceSetting {
                    title: qsTr("Transfer on")
                    supporting: page.networkReason !== "" ? page.networkReason : qsTr("Torrent data waits until the network matches.")
                    supportingColor: page.networkReason !== "" ? win.danger : win.muted
                    options: settings.options("networkPolicy")
                    selected: settings.networkPolicy
                    labelFor: (v) => page.optionLabel("networkPolicy", v)
                    onSelect: (v) => { settings.networkPolicy = v }
                }
                Divider {}
                ChoiceSetting {
                    title: qsTr("Download speed limit")
                    options: settings.options("downloadRateKiB")
                    selected: settings.downloadRateKiB
                    labelFor: (v) => page.optionLabel("downloadRateKiB", v)
                    onSelect: (v) => { settings.downloadRateKiB = v }
                }
                Divider {}
                SliderSetting {
                    title: qsTr("Peers per torrent")
                    supporting: qsTr("More peers can be faster and use more battery.")
                    badge: String(settings.maxPeers)
                    from: 8
                    to: 500
                    value: settings.maxPeers
                    onMoved: (v) => { settings.maxPeers = Math.round(v) }
                }
                Divider {}
                SettingRow {
                    title: qsTr("Incoming port")
                    supporting: deviceStatus.listenPort > 0
                                ? qsTr("%1, forwarded by the router when it allows it.").arg(deviceStatus.listenPort)
                                : qsTr("Not ready yet.")
                }
            }

            // ---- Seeding ----
            SettingsGroup {
                visible: page.category === "seeding"
                title: qsTr("Seeding")
                SwitchSetting {
                    title: qsTr("Seed finished downloads")
                    supporting: qsTr("Shares what you downloaded until a limit below is reached. Pauses while a video plays.")
                    checked: settings.seedingEnabled
                    onToggled: (v) => { settings.seedingEnabled = v }
                }
                ColumnLayout {
                    visible: settings.seedingEnabled
                    Layout.fillWidth: true
                    spacing: 8
                    Divider {}
                    ChoiceSetting {
                        title: qsTr("Stop at share ratio")
                        options: settings.options("seedRatioMilli")
                        selected: settings.seedRatioMilli
                        labelFor: (v) => page.optionLabel("seedRatioMilli", v)
                        onSelect: (v) => { settings.seedRatioMilli = v }
                    }
                    Divider {}
                    ChoiceSetting {
                        title: qsTr("Or after seeding for")
                        options: settings.options("seedTimeMinutes")
                        selected: settings.seedTimeMinutes
                        labelFor: (v) => page.optionLabel("seedTimeMinutes", v)
                        onSelect: (v) => { settings.seedTimeMinutes = v }
                    }
                    Divider {}
                    ChoiceSetting {
                        title: qsTr("Upload speed limit")
                        options: settings.options("seedUploadKiB")
                        selected: settings.seedUploadKiB
                        labelFor: (v) => page.optionLabel("seedUploadKiB", v)
                        onSelect: (v) => { settings.seedUploadKiB = v }
                    }
                    Divider {}
                    SwitchSetting {
                        title: qsTr("Only on Wi-Fi")
                        supporting: qsTr("A wired connection counts as Wi-Fi.")
                        checked: settings.seedWiFiOnly
                        onToggled: (v) => { settings.seedWiFiOnly = v }
                    }
                    Divider {}
                    SwitchSetting {
                        title: qsTr("Only while charging")
                        checked: settings.seedChargingOnly
                        onToggled: (v) => { settings.seedChargingOnly = v }
                    }
                }
            }

            // ---- Battery and memory ----
            SettingsGroup {
                visible: page.category === "playback"
                title: qsTr("Power")
                SwitchSetting {
                    title: qsTr("Pause on low battery")
                    supporting: deviceStatus.batteryPaused
                                ? qsTr("Paused now: battery is under 15% and the computer is not charging.")
                                : qsTr("Stops torrent data and playback under 15% battery unless the computer is charging.")
                    checked: settings.pauseOnLowBattery
                    onToggled: (v) => { settings.pauseOnLowBattery = v }
                }
            }

            SettingsGroup {
                visible: page.category === "storage"
                title: qsTr("Memory")
                SliderSetting {
                    id: ramSetting
                    title: qsTr("Memory per torrent")
                    supporting: settings.ramCacheAuto
                                ? qsTr("Auto picks a size from free memory. Move the slider to set your own.")
                                : qsTr("Used for downloads and Direct Play. Smaller keeps seeking quick.")
                    // While dragging, the badge shows the stop under the handle.
                    badge: (pressed ? settings.ramCacheSteps[Math.round(sliderValue)] : settings.ramCacheMiB) + " MiB"
                    from: 0
                    to: Math.max(0, settings.ramCacheSteps.length - 1)
                    snap: true
                    value: {
                        const steps = settings.ramCacheSteps
                        let best = 0
                        for (let i = 0; i < steps.length; ++i)
                            if (steps[i] <= settings.ramCacheMiB)
                                best = i
                        return best
                    }
                    // As on Android, the engine hears the size when the handle is let go.
                    onReleased: (v) => {
                        const steps = settings.ramCacheSteps
                        const i = Math.round(v)
                        if (i >= 0 && i < steps.length)
                            settings.ramCacheMiB = steps[i]
                    }
                }
                Button {
                    id: autoButton
                    text: settings.ramCacheAuto ? "✓ " + qsTr("Auto") : qsTr("Auto")
                    flat: true
                    checkable: true
                    checked: settings.ramCacheAuto
                    implicitHeight: 36
                    topInset: 0
                    bottomInset: 0
                    onClicked: { checked = Qt.binding(() => settings.ramCacheAuto); settings.ramCacheAuto = true }
                    Accessible.name: qsTr("Auto memory size")
                    background: ChipBackground { control: autoButton }
                    FocusRing { target: autoButton }
                }
            }

            // ---- Appearance ----
            SettingsGroup {
                visible: page.category === "appearance"
                title: qsTr("Appearance")
                SettingRow {
                    title: qsTr("Colors")
                    supporting: qsTr("Follows your Omarchy theme: the accent and corners change with it. Without Omarchy the app uses yellow.")
                    Rectangle {
                        width: 28; height: 28
                        radius: Math.min(14, theme.radius)
                        color: theme.accent
                        border.color: win.line
                        Accessible.name: qsTr("Accent color %1").arg(theme.accent)
                    }
                }
                Divider {}
                SwitchSetting {
                    title: qsTr("Reduce motion")
                    supporting: qsTr("Fewer animations.")
                    checked: settings.reducedEffects
                    onToggled: (v) => { settings.reducedEffects = v }
                }
            }

            // ---- Startup (desktop) ----
            SettingsGroup {
                visible: page.category === "maintenance"
                title: qsTr("Startup")
                SwitchSetting {
                    title: qsTr("Start at login")
                    supporting: qsTr("Opens in the tray with downloads running in the background.")
                    checked: autostart.enabled
                    onToggled: (v) => { autostart.enabled = v }
                }
                Divider {}
                SettingRow {
                    title: qsTr("Closing the window")
                    supporting: tray.available
                                ? qsTr("Keeps Torrent Player running in the tray. Quit from the tray menu or with Ctrl+Q.")
                                : qsTr("Quits Torrent Player: no tray was found on this desktop.")
                }
            }

            // ---- Data ----
            SettingsGroup {
                visible: page.category === "maintenance"
                title: qsTr("Data")
                SettingRow {
                    title: qsTr("Cache")
                    supporting: qsTr("%1 of previews and engine caches for torrents no longer in the library. Saved downloads are kept.").arg(fmt.bytes(page.cacheBytes))
                    Button {
                        id: clearCache
                        text: qsTr("Clear")
                        flat: true
                        enabled: page.cacheBytes > 0
                        onClicked: {
                            const n = library.clearOrphanBoundaryCache()
                            page.diskTick++
                            win.toast(n > 0 ? qsTr("Cache cleared: %1 reclaimed.").arg(fmt.bytes(n))
                                            : qsTr("Temporary files were removed."))
                        }
                        FocusRing { target: clearCache }
                    }
                }
                Divider {}
                SettingRow {
                    title: qsTr("Stop all transfers")
                    supporting: qsTr("Disconnects peers. Saved files are kept.")
                    Button {
                        id: stopAll
                        text: qsTr("Stop")
                        flat: true
                        enabled: library.count > 0
                        onClicked: {
                            library.pauseAll()
                            win.toast(qsTr("All transfers paused"))
                        }
                        FocusRing { target: stopAll }
                    }
                }
                Divider {}
                SettingRow {
                    title: qsTr("Shut down")
                    supporting: qsTr("Stops transfers and closes the app.")
                    Button {
                        id: exitButton
                        text: qsTr("Exit")
                        flat: true
                        onClicked: win.requestQuit()
                        FocusRing { target: exitButton }
                    }
                }
                Divider {}
                SettingRow {
                    title: qsTr("Delete downloaded files")
                    titleColor: win.danger
                    supporting: qsTr("Erases every saved download. The library list stays.")
                    Button {
                        id: deleteFiles
                        text: qsTr("Delete")
                        flat: true
                        Material.foreground: win.danger
                        onClicked: clearDialog.open()
                        FocusRing { target: deleteFiles }
                    }
                }
            }

            SettingsGroup {
                visible: page.category === "experimental"
                title: qsTr("Experimental")
                SwitchSetting {
                    title: qsTr("Anti-DPI")
                    supporting: !settings.antiDpiEnabled
                                ? qsTr("Experimental, for networks that block torrents. Not working in this version yet.")
                                : settings.bypassError !== "" ? qsTr("Not running: %1.").arg(settings.bypassError)
                                : settings.bypassActive ? qsTr("On for new TCP peer connections. It does not hide your address.")
                                : qsTr("Turning on…")
                    checked: settings.antiDpiEnabled
                    onToggled: (v) => { settings.antiDpiEnabled = v }
                }
            }

            // ---- About ----
            SettingsGroup {
                visible: page.category === "about"
                title: qsTr("About")
                SettingRow {
                    title: qsTr("Privacy policy")
                    supporting: qsTr("Nothing is collected. Lists every connection the app makes.")
                    link: true
                    onClicked: Qt.openUrlExternally("https://github.com/karmugilen/torrent-player/blob/v2.4.0/PRIVACY.md")
                }
                Divider {}
                SettingRow {
                    title: qsTr("Source code")
                    supporting: qsTr("Free and open source.")
                    link: true
                    onClicked: Qt.openUrlExternally("https://github.com/karmugilen/torrent-player")
                }
                Divider {}
                SettingRow {
                    title: qsTr("Open source licenses")
                    supporting: qsTr("Licenses of the libraries the app is built with.")
                    link: true
                    onClicked: Qt.openUrlExternally("https://github.com/karmugilen/torrent-player/blob/v2.4.4/NOTICE.md")
                }
                Divider {}
                SettingRow {
                    title: qsTr("Version")
                    supporting: Qt.application.version
                }
                Divider {}
                SettingRow {
                    readonly property string size: updater.automatic ? " · " + fmt.bytes(updater.size) : ""
                    link: updater.state !== "checking" && updater.state !== "downloading"
                    title: updater.state === "available" || (updater.state === "error" && updater.version !== "")
                               ? (updater.automatic ? qsTr("Update to %1").arg(updater.version) : qsTr("Get version %1").arg(updater.version))
                         : updater.state === "downloading" ? qsTr("Downloading %1").arg(updater.version)
                         : updater.state === "ready" ? qsTr("Restart to finish the update")
                         : qsTr("Check for updates")
                    supporting: updater.state === "checking" ? qsTr("Checking…")
                              : updater.state === "current" ? qsTr("You have the newest version.")
                              : updater.state === "available" ? (updater.automatic ? qsTr("Downloads from GitHub") + size : qsTr("Opens the download page."))
                              : updater.state === "downloading" ? fmt.percent(updater.progress) + size
                              : updater.state === "ready" ? qsTr("Version %1 is ready. Downloads continue after the restart.").arg(updater.version)
                              : updater.state === "error" ? updater.error
                              : qsTr("Asks GitHub for the newest version. The app never checks by itself.")
                    onClicked: {
                        if (updater.state === "ready") updater.restart()
                        else if (updater.state === "available" || (updater.state === "error" && updater.version !== "")) updater.update()
                        else updater.check()
                    }
                }
            }
        }
        }
    }

    Dialog {
        id: clearDialog
        anchors.centerIn: parent
        modal: true
        // Material dims a dark app with a light veil.
        Overlay.modal: Rectangle { color: "#a6000000" }
        title: qsTr("Delete downloaded files?")
        width: win.dialogWidth(480)
        height: Math.min(implicitHeight, page.height - 16)
        padding: win.compact ? 16 : 24
        Material.roundedScale: theme.radius
        background: Rectangle { color: win.surface; radius: win.radius; border.color: win.line }
        Label {
            width: clearDialog.availableWidth
            wrapMode: Text.Wrap
            color: win.muted
            text: qsTr("Erases every saved download from disk. The library list stays.")
        }
        footer: DialogButtonBox {
            Button { text: qsTr("Cancel"); flat: true; DialogButtonBox.buttonRole: DialogButtonBox.RejectRole }
            Button {
                text: qsTr("Delete")
                flat: true
                Material.foreground: win.danger
                DialogButtonBox.buttonRole: DialogButtonBox.AcceptRole
            }
        }
        onAccepted: { library.deleteDownloadedFiles(); page.diskTick++ }
    }

    // --- small building blocks ---

    // A keyboard focus ring around target (shown for Tab focus, not mouse clicks).
    component FocusRing: Rectangle {
        required property Item target
        parent: target
        anchors.fill: parent
        anchors.margins: -2
        radius: win.smallRadius + 2
        color: "transparent"
        border.width: 2
        border.color: theme.accent
        visible: target.visualFocus === true
        z: 10
    }

    component ChipBackground: Rectangle {
        required property var control
        implicitHeight: 36
        radius: win.smallRadius
        color: control.checked ? Qt.rgba(theme.accent.r, theme.accent.g, theme.accent.b, control.hovered ? 0.35 : 0.25)
                               : control.hovered ? Qt.lighter(win.surfaceHigh, 1.35) : win.surfaceHigh
        border.color: control.checked ? theme.accent : control.hovered ? win.muted : win.line
    }

    component Divider: Rectangle {
        Layout.fillWidth: true
        Layout.topMargin: 2
        Layout.bottomMargin: 2
        implicitHeight: 1
        color: win.line
    }

    component SettingsGroup: ColumnLayout {
        property string title
        default property alias content: body.data
        spacing: 8
        Layout.fillWidth: true
        Label {
            text: title
            color: theme.accent
            font.pixelSize: 13
            font.weight: Font.DemiBold
            leftPadding: 4
            Layout.fillWidth: true
            wrapMode: Text.Wrap
            Accessible.role: Accessible.Heading
        }
        Rectangle {
            Layout.fillWidth: true
            implicitHeight: body.implicitHeight + (win.compact ? 20 : 28)
            color: win.surface
            radius: win.radius
            border.color: win.line
            ColumnLayout {
                id: body
                width: parent.width - (win.compact ? 24 : 32)
                x: win.compact ? 12 : 16
                y: win.compact ? 10 : 14
                spacing: 8
            }
        }
    }

    // Title, description, and an optional trailing control. With link: true the whole
    // row is a button (hover, Tab focus, Enter or Space opens it).
    component SettingRow: Item {
        id: row
        property string title
        property string supporting
        property color titleColor: win.textColor
        property bool link: false
        default property alias trailing: trailingSlot.data
        signal clicked()
        Layout.fillWidth: true
        implicitHeight: rowLayout.implicitHeight + (link ? 8 : 0)
        activeFocusOnTab: link
        Accessible.role: link ? Accessible.Link : Accessible.StaticText
        Accessible.name: title
        Accessible.description: supporting
        Keys.onPressed: (event) => {
            if (link && (event.key === Qt.Key_Return || event.key === Qt.Key_Enter || event.key === Qt.Key_Space)) {
                row.clicked()
                event.accepted = true
            }
        }
        Rectangle {
            anchors.fill: parent
            anchors.margins: -4
            radius: win.smallRadius
            visible: row.link
            color: rowMouse.containsMouse ? win.surfaceHigh : "transparent"
            border.width: row.activeFocus ? 2 : 0
            border.color: theme.accent
        }
        MouseArea {
            id: rowMouse
            anchors.fill: parent
            enabled: row.link
            hoverEnabled: true
            cursorShape: row.link ? Qt.PointingHandCursor : Qt.ArrowCursor
            onClicked: row.clicked()
        }
        RowLayout {
            id: rowLayout
            anchors { left: parent.left; right: parent.right; verticalCenter: parent.verticalCenter }
            spacing: 12
            ColumnLayout {
                Layout.fillWidth: true
                spacing: 2
                Label { Layout.fillWidth: true; text: row.title; color: row.titleColor; font.pixelSize: 15; wrapMode: Text.Wrap }
                Label {
                    visible: row.supporting.length > 0
                    text: row.supporting
                    color: win.muted
                    font.pixelSize: 12
                    wrapMode: Text.WrapAtWordBoundaryOrAnywhere
                    Layout.fillWidth: true
                }
            }
            Label {
                visible: row.link
                text: "↗"
                color: win.muted
                font.pixelSize: 15
            }
            Row {
                id: trailingSlot
                visible: children.length > 0
                spacing: 4
                Layout.alignment: Qt.AlignVCenter
            }
        }
    }

    // A switch whose whole row toggles it on click; the switch takes Tab focus.
    component SwitchSetting: Item {
        id: sw
        property string title
        property string supporting
        property bool checked
        signal toggled(bool value)
        Layout.fillWidth: true
        implicitHeight: swLayout.implicitHeight + 8
        Rectangle {
            anchors.fill: parent
            anchors.margins: -4
            radius: win.smallRadius
            color: swMouse.containsMouse ? win.surfaceHigh : "transparent"
        }
        MouseArea {
            id: swMouse
            anchors.fill: parent
            hoverEnabled: true
            cursorShape: Qt.PointingHandCursor
            onClicked: sw.toggled(!sw.checked)
        }
        RowLayout {
            id: swLayout
            anchors { left: parent.left; right: parent.right; verticalCenter: parent.verticalCenter }
            spacing: 12
            ColumnLayout {
                Layout.fillWidth: true
                spacing: 2
                Label { Layout.fillWidth: true; text: sw.title; color: win.textColor; font.pixelSize: 15; wrapMode: Text.Wrap }
                Label {
                    visible: sw.supporting.length > 0
                    text: sw.supporting
                    color: win.muted
                    font.pixelSize: 12
                    wrapMode: Text.Wrap
                    Layout.fillWidth: true
                }
            }
            Switch {
                id: switchControl
                checked: sw.checked
                Accessible.name: sw.title
                // The setting decides: put the switch back in line with it after a click.
                onToggled: { const v = checked; checked = Qt.binding(() => sw.checked); sw.toggled(v) }
                FocusRing { target: switchControl }
            }
        }
    }

    // A title, a value badge and a slider (keyboard: arrows move it, Home/End jump).
    component SliderSetting: ColumnLayout {
        id: ss
        property string title
        property string supporting
        property string badge
        property real from: 0
        property real to: 1
        property real value: 0
        property bool snap: false
        readonly property bool pressed: slider.pressed
        readonly property real sliderValue: slider.value
        signal moved(real v)
        signal released(real v)
        Layout.fillWidth: true
        spacing: 2
        RowLayout {
            Layout.fillWidth: true
            spacing: 12
            ColumnLayout {
                Layout.fillWidth: true
                spacing: 2
                Label { Layout.fillWidth: true; text: ss.title; color: win.textColor; font.pixelSize: 15; wrapMode: Text.Wrap }
                Label {
                    visible: ss.supporting.length > 0
                    text: ss.supporting
                    color: win.muted
                    font.pixelSize: 12
                    wrapMode: Text.Wrap
                    Layout.fillWidth: true
                }
            }
            Label {
                text: ss.badge
                color: win.textColor
                font.weight: Font.DemiBold
                padding: 6
                leftPadding: 10
                rightPadding: 10
                background: Rectangle { color: win.surfaceHigh; radius: win.smallRadius }
            }
        }
        Slider {
            id: slider
            Layout.fillWidth: true
            from: ss.from
            to: ss.to
            stepSize: 1
            snapMode: ss.snap ? Slider.SnapAlways : Slider.NoSnap
            value: ss.value
            Accessible.name: ss.title
            onMoved: {
                ss.moved(value)
                // Keys move the handle with no press and release: apply at once.
                if (!pressed)
                    ss.released(value)
            }
            onPressedChanged: if (!pressed) ss.released(value)
            FocusRing { target: slider }
        }
    }

    // One choice from a short list, shown as chips under the title.
    component ChoiceSetting: ColumnLayout {
        id: choice
        property string title
        property string supporting
        property color supportingColor: win.muted
        property var options: []
        property var selected
        property var labelFor: (v) => String(v)
        signal select(var value)
        Layout.fillWidth: true
        spacing: 6
        Label { Layout.fillWidth: true; text: choice.title; color: win.textColor; font.pixelSize: 15; wrapMode: Text.Wrap }
        Label {
            visible: choice.supporting.length > 0
            text: choice.supporting
            color: choice.supportingColor
            font.pixelSize: 12
            wrapMode: Text.Wrap
            Layout.fillWidth: true
        }
        Flow {
            Layout.fillWidth: true
            Layout.topMargin: 2
            spacing: 8
            Repeater {
                model: choice.options
                delegate: Button {
                    id: chip
                    flat: true
                    checkable: true
                    checked: modelData === choice.selected
                    text: (checked ? "✓ " : "") + choice.labelFor(modelData)
                    // A fixed height: the check mark's fallback font is taller than the text.
                    implicitHeight: 36
                    topInset: 0
                    bottomInset: 0
                    leftPadding: 12
                    rightPadding: 12
                    Accessible.name: choice.labelFor(modelData)
                    Accessible.role: Accessible.RadioButton
                    onClicked: {
                        // The selection follows the setting, not the click.
                        checked = Qt.binding(() => modelData === choice.selected)
                        choice.select(modelData)
                    }
                    background: ChipBackground { control: chip }
                    FocusRing { target: chip }
                }
            }
        }
    }
}
