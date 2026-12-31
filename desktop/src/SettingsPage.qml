import QtQuick
import QtQuick.Controls
import QtQuick.Controls.Material
import QtQuick.Layouts

// Settings, in the pages and order of Android's SettingsScreen.kt. The ordinary rows are
// drawn from the shared catalog (settings.catalog, from shared/policy.json), so a new
// Android setting shows up here by itself. The rows in handMadeRows need desktop code.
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
    Timer {
        interval: 5000
        repeat: true
        running: page.visible && page.Window.visibility !== Window.Hidden && page.Window.visibility !== Window.Minimized
        onTriggered: page.diskTick++
    }
    Connections {
        target: library
        function onSaveDirectoryChanged() { page.diskTick++ }
        function onCountChanged() { page.diskTick++ }
    }

    // Two panes on a wide window, drill-in on a narrow one. Search results take the
    // place of the open page.
    property string category: ""
    readonly property string query: search.text.trim().toLowerCase()
    readonly property bool searching: query !== ""
    readonly property bool twoPane: width >= 840
    readonly property bool showingHub: twoPane || (category === "" && !searching)
    readonly property bool showingDetail: twoPane || category !== "" || searching

    readonly property var categoryIcons: ({
        playback: "playCircle", appearance: "palette", storage: "folder", connections: "globe",
        seeding: "upload", maintenance: "build", experimental: "flask", about: "info"
    })
    // [{title, items: [category]}], in the catalog's order.
    readonly property var hubSections: {
        const out = []
        for (const c of settings.categories) {
            let section = out.find((s) => s.title === c.section)
            if (!section)
                out.push(section = { title: c.section, items: [] })
            section.items.push(c)
        }
        return out
    }
    function categoryTitle(id) {
        const found = settings.categories.find((c) => c.id === id)
        return found ? qsTr(found.title) : qsTr("Settings")
    }

    // ---- The rows ----
    // Rows the desktop draws itself. Same shape as a catalog row plus `component`; one with
    // the key of a catalog setting replaces that row. Cards with the same name are one card.
    readonly property var handMadeRows: [
        { key: "builtInPlayer", component: playerRow, category: "playback", card: "Player", order: 10,
          title: qsTr("Video player"), summary: qsTr("Built-in player or mpv window") },
        { key: "colors", component: colorsRow, category: "appearance", card: "Theme", order: 5,
          title: qsTr("Colors"), summary: qsTr("Accent, theme and corners") },
        { key: "saveFolder", component: saveFolderRow, category: "storage", card: "Downloads", order: 5,
          title: qsTr("Save folder"), summary: qsTr("Storage used by downloads") },
        { key: "incomingPort", component: portRow, category: "connections", card: "Network", order: 1100,
          title: qsTr("Incoming port"), summary: qsTr("Router port forwarding") },
        { key: "autostart", component: autostartRow, category: "maintenance", card: "Startup", order: 10,
          title: qsTr("Start at login"), summary: qsTr("Opens in the tray with downloads running in the background.") },
        { key: "closing", component: closingRow, category: "maintenance", card: "Startup", order: 20,
          title: qsTr("Closing the window"), summary: qsTr("Tray and background") },
        { key: "cache", component: cacheRow, category: "maintenance", card: "Routine", order: 30,
          title: qsTr("Clear cache"), summary: qsTr("Previews and engine caches") },
        { key: "stopAll", component: stopAllRow, category: "maintenance", card: "Routine", order: 40,
          title: qsTr("Stop all transfers"), summary: qsTr("Disconnects peers. Saved files are kept.") },
        { key: "shutDown", component: shutDownRow, category: "maintenance", card: "Routine", order: 50,
          title: qsTr("Shut down"), summary: qsTr("Stops transfers and closes the app.") },
        { key: "deleteFiles", component: deleteFilesRow, category: "maintenance", card: "Danger", order: 60,
          title: qsTr("Delete downloaded files"), summary: qsTr("Erases every saved download. The library list stays.") },
        { key: "version", component: versionRow, category: "about", card: "Version", order: 10,
          title: qsTr("Version"), summary: "" },
        { key: "updates", component: updateRow, category: "about", card: "Version", order: 20,
          title: qsTr("Check for updates"), summary: qsTr("Asks GitHub for the newest version. The app never checks by itself.") },
        { key: "privacy", component: privacyRow, category: "about", card: "About", order: 30,
          title: qsTr("Privacy policy"), summary: qsTr("Nothing is collected. Lists every connection the app makes.") },
        { key: "source", component: sourceRow, category: "about", card: "About", order: 40,
          title: qsTr("Source code"), summary: qsTr("Free and open source.") },
        { key: "licenses", component: licensesRow, category: "about", card: "About", order: 50,
          title: qsTr("Open source licenses"), summary: qsTr("Licenses of the libraries the app is built with.") }
    ]
    readonly property var allRows: {
        const pages = settings.categories.map((c) => c.id)
        const own = handMadeRows.map((r) => r.key)
        const rows = settings.catalog.filter((r) => !own.includes(r.key)).concat(handMadeRows)
        return rows.sort((a, b) => pages.indexOf(a.category) - pages.indexOf(b.category) || a.order - b.order)
    }
    // Every word of the query, somewhere in what the row says.
    function matches(row, words) {
        const text = [row.title, row.summary, row.card].concat(row.optionSummaries || [], row.optionLabels || [])
                     .map((s) => s ? qsTr(s) : "").concat(categoryTitle(row.category)).join(" ").toLowerCase()
        return words.every((w) => text.includes(w))
    }
    // [{title, rows}]: the open page's cards, or the matches of the search. Only the query
    // and the page change it, never a setting, so a control keeps its focus while used.
    readonly property var cards: {
        const words = query.split(/\s+/)
        const rows = searching ? allRows.filter((r) => matches(r, words)) : allRows.filter((r) => r.category === category)
        const out = []
        for (const r of rows) {
            const id = r.category + "/" + r.card
            let card = out.find((c) => c.id === id)
            if (!card) {
                const pageName = categoryTitle(r.category)
                const name = r.card ? qsTr(r.card) : pageName
                card = { id: id, title: searching && name !== pageName ? pageName + " · " + name : name, rows: [] }
                out.push(card)
            }
            card.rows.push(r)
        }
        return out
    }
    // A row may depend on a switch (showWhen): hidden while that is off, or, among search
    // results, shown but locked.
    function unlocked(row) { return !row.showWhen || settings.values[row.showWhen] === true }
    function shown(row) { return searching || unlocked(row) }

    // ---- What the catalog rows say ----
    function optionLabel(row, value) {
        const i = row.options.indexOf(value)
        return i >= 0 && i < row.optionLabels.length ? qsTr(row.optionLabels[i]) : withUnit(row, value)
    }
    function withUnit(row, value) { return row.unit ? value + " " + qsTr(row.unit) : String(value) }
    function supporting(row) {
        if (!unlocked(row)) {
            const parent = settings.catalog.find((r) => r.key === row.showWhen)
            return qsTr("Turn on “%1” first.").arg(parent ? qsTr(parent.title) : row.showWhen)
        }
        const live = liveText(row.key)
        if (live !== "")
            return live
        const summary = row.optionSummaries[row.options.indexOf(settings.values[row.key])] || row.summary
        return summary ? qsTr(summary) : ""
    }
    // What is going on right now, for the few settings where the desktop knows; else empty.
    function liveText(key) {
        switch (key) {
        case "networkPolicy":
            return networkReason
        case "pauseOnLowBattery":
            return deviceStatus.batteryPaused ? qsTr("Paused now: the battery is low and the computer is not charging.") : ""
        case "antiDpiEnabled":
            return !settings.antiDpiEnabled ? ""
                 : settings.bypassError !== "" ? qsTr("Not running: %1.").arg(settings.bypassError)
                 : settings.bypassActive ? qsTr("On for new TCP peer connections. It does not hide your address.")
                 : qsTr("Turning on…")
        }
        return ""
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

    // ---- Moving around ----
    function openCategory(id) {
        search.text = ""
        category = id
        settingsFlick.contentY = 0
    }
    function openSearch() {
        if (!twoPane)
            category = ""
        search.forceActiveFocus()
        search.selectAll()
    }
    // One step back inside the page; false when Back should leave it.
    function goBack() {
        if (searching) {
            search.text = ""
            return true
        }
        if (!twoPane && category !== "") {
            category = ""
            return true
        }
        return false
    }
    onQueryChanged: settingsFlick.contentY = 0
    onTwoPaneChanged: if (twoPane && category === "") category = "playback"
    Component.onCompleted: if (twoPane) category = "playback"

    Shortcut {
        sequences: ["/", "Ctrl+F"]
        context: Qt.ApplicationShortcut
        enabled: page.StackView.status === StackView.Active && !win.dialogOpen && !clearDialog.visible
        onActivated: page.openSearch()
    }

    // Keeps the focused control in view while tabbing through the page.
    function ensureVisible(item) {
        if (!item)
            return
        for (const pair of [[column, settingsFlick], [hubColumn, hubFlick]]) {
            let p = item
            while (p && p !== pair[0])
                p = p.parent
            if (!p)
                continue
            const flick = pair[1]
            const top = item.mapToItem(pair[0], 0, 0).y + pair[0].y
            const bottom = top + item.height
            const margin = 24
            if (top - margin < flick.contentY)
                flick.contentY = Math.max(0, top - margin)
            else if (bottom + margin > flick.contentY + flick.height)
                flick.contentY = Math.max(0, Math.min(flick.contentHeight - flick.height, bottom + margin - flick.height))
        }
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
        implicitHeight: headerRow.implicitHeight + (win.compact || win.height < 400 ? 8 : 16)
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
                SettingsFocusRing { target: backButton }
            }
            Label {
                text: page.twoPane || page.category === "" || page.searching ? qsTr("Settings") : page.categoryTitle(page.category)
                font.pixelSize: win.compact ? 19 : 22
                font.weight: Font.DemiBold
                color: win.textColor
                elide: Text.ElideRight
                Layout.fillWidth: true
            }
            // The whole app's speeds, handy while changing the limits below.
            RowLayout {
                visible: library.downloadSpeed > 0 || library.uploadSpeed > 0
                spacing: 4
                Accessible.role: Accessible.StaticText
                Accessible.name: qsTr("Download %1, upload %2").arg(fmt.speed(library.downloadSpeed)).arg(fmt.speed(library.uploadSpeed))
                AppIcon { name: "arrowDown"; size: 14; Layout.preferredWidth: 14; Layout.preferredHeight: 14; color: win.muted }
                Label { text: fmt.speed(library.downloadSpeed); color: win.muted; font.pixelSize: 12; Accessible.ignored: true }
                Item { implicitWidth: 4 }
                AppIcon { name: "arrowUp"; size: 14; Layout.preferredWidth: 14; Layout.preferredHeight: 14; color: win.muted }
                Label { text: fmt.speed(library.uploadSpeed); color: win.muted; font.pixelSize: 12; Accessible.ignored: true }
            }
        }
    }

    GridLayout {
        anchors.fill: parent
        columns: page.twoPane ? 2 : 1
        columnSpacing: 0
        rowSpacing: 0

        // Search and the list of pages.
        ColumnLayout {
            visible: page.showingHub || page.searching || page.category === ""
            Layout.fillWidth: !page.twoPane
            Layout.preferredWidth: page.twoPane ? Math.max(280, Math.min(340, page.width * 0.32)) : page.width
            Layout.fillHeight: page.showingHub
            spacing: 0

            TextField {
                id: search
                objectName: "settingsSearch"
                Layout.fillWidth: true
                Layout.leftMargin: win.pageMargin
                Layout.rightMargin: page.twoPane ? 0 : win.pageMargin
                Layout.topMargin: 4
                Layout.bottomMargin: 8
                implicitHeight: 40
                topPadding: 0
                bottomPadding: 0
                leftPadding: 40
                rightPadding: 40
                verticalAlignment: TextInput.AlignVCenter
                font.pixelSize: 14
                color: win.textColor
                selectByMouse: true
                Accessible.name: qsTr("Search settings")
                Keys.onEscapePressed: {
                    if (text !== "") text = ""
                    else page.forceActiveFocus()
                }
                Keys.onDownPressed: nextItemInFocusChain(true).forceActiveFocus(Qt.TabFocusReason)
                background: Rectangle {
                    radius: win.radius
                    color: search.hovered || search.activeFocus ? win.surfaceHigh : win.surface
                    border.width: search.activeFocus ? 2 : 0
                    border.color: theme.accent
                }
                AppIcon {
                    anchors { left: parent.left; leftMargin: 12; verticalCenter: parent.verticalCenter }
                    name: "search"
                    size: 18
                    color: win.muted
                }
                // Material floats its own placeholder above the field; this one stays inside.
                Label {
                    anchors { left: parent.left; right: parent.right; leftMargin: 40; rightMargin: 12; verticalCenter: parent.verticalCenter }
                    visible: search.text === "" && search.preeditText === ""
                    text: qsTr("Search settings")
                    color: win.muted
                    font.pixelSize: 14
                    elide: Text.ElideRight
                    Accessible.ignored: true
                }
                IconToolButton {
                    anchors { right: parent.right; rightMargin: 4; verticalCenter: parent.verticalCenter }
                    visible: search.text !== ""
                    width: 32
                    height: 32
                    padding: 0
                    iconName: "close"
                    iconSize: 18
                    tip: qsTr("Clear search")
                    onClicked: { search.text = ""; search.forceActiveFocus() }
                }
            }

            Flickable {
                id: hubFlick
                objectName: "settingsHub"
                visible: page.showingHub
                Layout.fillWidth: true
                Layout.fillHeight: true
                contentWidth: width
                contentHeight: hubColumn.height + 32
                clip: true
                boundsBehavior: Flickable.StopAtBounds
                ScrollBar.vertical: ScrollBar { policy: hubFlick.contentHeight > hubFlick.height ? ScrollBar.AsNeeded : ScrollBar.AlwaysOff }
                WheelScroll {
                    flickable: hubFlick
                    lineHeight: 48
                }

                ColumnLayout {
                    id: hubColumn
                    anchors { left: parent.left; right: parent.right
                              leftMargin: win.pageMargin; rightMargin: page.twoPane ? 0 : win.pageMargin }
                    y: 8
                    spacing: 16

                    Repeater {
                        model: page.hubSections
                        delegate: ColumnLayout {
                            id: hubSection
                            required property var modelData
                            Layout.fillWidth: true
                            spacing: 4
                            Label {
                                text: qsTr(hubSection.modelData.title)
                                color: win.muted
                                font.pixelSize: 12
                                font.weight: Font.DemiBold
                                leftPadding: 12
                                bottomPadding: 4
                                Layout.fillWidth: true
                                elide: Text.ElideRight
                                Accessible.role: Accessible.Heading
                            }
                            Repeater {
                                model: hubSection.modelData.items
                                delegate: HubItem {
                                    required property var modelData
                                    title: qsTr(modelData.title)
                                    summary: modelData.summary ? qsTr(modelData.summary) : ""
                                    iconName: page.categoryIcons[modelData.id] || "settings"
                                    selected: page.twoPane && !page.searching && page.category === modelData.id
                                    onClicked: page.openCategory(modelData.id)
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
            contentWidth: width
            contentHeight: column.height + 32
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
                width: Math.min(860, settingsFlick.width - 2 * win.pageMargin)
                anchors { left: parent.left; leftMargin: win.pageMargin }
                y: 4
                spacing: win.compact ? 16 : 24

                Connections {
                    target: page
                    function onCategoryChanged() { if (!settings.reducedEffects) pageFade.restart() }
                }
                NumberAnimation { id: pageFade; target: column; property: "opacity"; from: 0; to: 1; duration: 150; easing.type: Easing.OutCubic }

                Label {
                    visible: page.searching && page.cards.length === 0
                    Layout.fillWidth: true
                    Layout.topMargin: 48
                    horizontalAlignment: Text.AlignHCenter
                    wrapMode: Text.Wrap
                    color: win.muted
                    font.pixelSize: 14
                    text: qsTr("No setting matches “%1”.").arg(search.text.trim())
                }

                Repeater {
                    model: page.cards
                    delegate: ColumnLayout {
                        id: card
                        required property var modelData
                        visible: modelData.rows.some((r) => page.shown(r))
                        Layout.fillWidth: true
                        spacing: 8
                        Label {
                            text: card.modelData.title
                            color: win.textColor
                            font.pixelSize: 15
                            font.weight: Font.DemiBold
                            leftPadding: 4
                            Layout.fillWidth: true
                            wrapMode: Text.Wrap
                            Accessible.role: Accessible.Heading
                        }
                        Rectangle {
                            Layout.fillWidth: true
                            implicitHeight: rows.implicitHeight
                            color: win.surface
                            radius: win.radius
                            Column {
                                id: rows
                                width: parent.width
                                Repeater {
                                    model: card.modelData.rows
                                    delegate: Column {
                                        id: slot
                                        required property var modelData
                                        required property int index
                                        visible: page.shown(modelData)
                                        width: rows.width
                                        Rectangle {
                                            visible: card.modelData.rows.slice(0, slot.index).some((r) => page.shown(r))
                                            x: win.compact ? 12 : 16
                                            width: parent.width - 2 * x
                                            height: 1
                                            color: win.line
                                        }
                                        Loader {
                                            id: loader
                                            width: parent.width
                                            enabled: page.unlocked(slot.modelData)
                                            readonly property var row: slot.modelData
                                            readonly property var value: settings.values[row.key]
                                            sourceComponent: row.component ? row.component
                                                           : row.kind === "switch" ? switchRow
                                                           : row.kind === "slider" ? sliderRow : choiceRow

                                            Component {
                                                id: switchRow
                                                SettingsSwitch {
                                                    title: qsTr(loader.row.title)
                                                    supporting: page.supporting(loader.row)
                                                    checked: loader.value === true
                                                    onToggled: (v) => settings.set(loader.row.key, v)
                                                }
                                            }
                                            Component {
                                                id: choiceRow
                                                SettingsChoice {
                                                    title: qsTr(loader.row.title)
                                                    supporting: page.supporting(loader.row)
                                                    supportingColor: loader.row.key === "networkPolicy" && page.networkReason !== "" ? win.danger : win.muted
                                                    options: loader.row.options
                                                    selected: loader.value
                                                    labelFor: (v) => page.optionLabel(loader.row, v)
                                                    onPicked: (v) => settings.set(loader.row.key, v)
                                                }
                                            }
                                            Component {
                                                id: sliderRow
                                                SettingsSlider {
                                                    title: qsTr(loader.row.title)
                                                    supporting: page.supporting(loader.row)
                                                    from: loader.row.min
                                                    to: loader.row.max
                                                    stepSize: loader.row.step
                                                    steps: loader.row.steps
                                                    value: loader.value
                                                    labelFor: (v) => page.withUnit(loader.row, v)
                                                    onPicked: (v) => settings.set(loader.row.key, v)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // ---- The desktop's own rows (handMadeRows) ----

    Component {
        id: playerRow
        SettingsChoice {
            title: qsTr("Video player")
            supporting: settings.builtInPlayer
                        ? qsTr("Built-in: plays inside this app and fetches the spot you seek to first.")
                        : qsTr("mpv window: opens the stream in mpv in its own window.")
            options: settings.options("builtInPlayer")
            selected: settings.builtInPlayer
            labelFor: (v) => v ? qsTr("Built-in player") : qsTr("mpv window")
            onPicked: (v) => { settings.builtInPlayer = v }
        }
    }
    Component {
        id: colorsRow
        SettingsRow {
            title: qsTr("Colors")
            supporting: qsTr("Follows your Omarchy theme: the accent and corners change with it. Without Omarchy the app uses yellow.")
            Rectangle {
                implicitWidth: 28
                implicitHeight: 28
                radius: Math.min(14, theme.radius)
                color: theme.accent
                Accessible.role: Accessible.Graphic
                Accessible.name: qsTr("Accent color %1").arg(theme.accent)
            }
        }
    }
    Component {
        id: saveFolderRow
        Column {
            SettingsRow {
                width: parent.width
                title: qsTr("Save folder")
                supporting: library.saveDirectory
                ActionButton { text: qsTr("Change"); description: qsTr("Save folder"); onClicked: picker.open("directory") }
            }
            ColumnLayout {
                x: win.compact ? 12 : 16
                width: parent.width - 2 * x
                spacing: 8
                Rectangle {
                    id: usage
                    Layout.fillWidth: true
                    visible: page.freeBytes >= 0
                    implicitHeight: 4
                    radius: Math.min(2, win.radius)
                    color: win.line
                    Accessible.role: Accessible.ProgressBar
                    Accessible.name: qsTr("Storage used by downloads")
                    Rectangle {
                        anchors.left: parent.left
                        height: parent.height
                        radius: parent.radius
                        width: parent.width * Math.min(1, page.managedBytes / Math.max(1, page.managedBytes + page.freeBytes))
                        color: theme.accent
                    }
                }
                Label {
                    Layout.fillWidth: true
                    Layout.bottomMargin: defaultFolder.visible ? 0 : 12
                    color: win.muted
                    font.pixelSize: 12
                    wrapMode: Text.Wrap
                    text: page.freeBytes >= 0
                          ? qsTr("%1 used by downloads · %2 free").arg(fmt.bytes(page.managedBytes)).arg(fmt.bytes(page.freeBytes))
                          : qsTr("Free space unavailable")
                }
                ActionButton {
                    id: defaultFolder
                    visible: settings.downloadFolder !== "" && settings.downloadFolder !== settings.defaultDownloadFolder
                    text: qsTr("Use Downloads/Torrent Player again")
                    Layout.maximumWidth: parent.width
                    Layout.bottomMargin: 12
                    onClicked: {
                        library.setSaveDirectory(settings.defaultDownloadFolder)
                        settings.downloadFolder = ""
                    }
                }
            }
        }
    }
    Component {
        id: portRow
        SettingsRow {
            title: qsTr("Incoming port")
            supporting: deviceStatus.listenPort > 0
                        ? qsTr("%1, forwarded by the router when it allows it.").arg(deviceStatus.listenPort)
                        : qsTr("Not ready yet.")
        }
    }
    Component {
        id: autostartRow
        SettingsSwitch {
            title: qsTr("Start at login")
            supporting: qsTr("Opens in the tray with downloads running in the background.")
            checked: autostart.enabled
            onToggled: (v) => { autostart.enabled = v }
        }
    }
    Component {
        id: closingRow
        SettingsRow {
            title: qsTr("Closing the window")
            supporting: tray.available
                        ? qsTr("Keeps Torrent Player running in the tray. Quit from the tray menu or with Ctrl+Q.")
                        : qsTr("Quits Torrent Player: no tray was found on this desktop.")
        }
    }
    Component {
        id: cacheRow
        SettingsRow {
            title: qsTr("Cache")
            supporting: qsTr("%1 of previews and engine caches for torrents no longer in the library. Saved downloads are kept.").arg(fmt.bytes(page.cacheBytes))
            ActionButton {
                text: qsTr("Clear")
                description: qsTr("Cache")
                enabled: page.cacheBytes > 0
                onClicked: {
                    const n = library.clearOrphanBoundaryCache()
                    page.diskTick++
                    win.toast(n > 0 ? qsTr("Cache cleared: %1 reclaimed.").arg(fmt.bytes(n))
                                    : qsTr("Temporary files were removed."))
                }
            }
        }
    }
    Component {
        id: stopAllRow
        SettingsRow {
            title: qsTr("Stop all transfers")
            supporting: qsTr("Disconnects peers. Saved files are kept.")
            ActionButton {
                text: qsTr("Stop")
                description: qsTr("Stop all transfers")
                enabled: library.count > 0
                onClicked: {
                    library.pauseAll()
                    win.toast(qsTr("All transfers paused"))
                }
            }
        }
    }
    Component {
        id: shutDownRow
        SettingsRow {
            title: qsTr("Shut down")
            supporting: qsTr("Stops transfers and closes the app.")
            ActionButton { text: qsTr("Exit"); description: qsTr("Shut down"); onClicked: win.requestQuit() }
        }
    }
    Component {
        id: deleteFilesRow
        SettingsRow {
            title: qsTr("Delete downloaded files")
            titleColor: win.danger
            supporting: qsTr("Erases every saved download. The library list stays.")
            ActionButton { text: qsTr("Delete"); description: qsTr("Delete downloaded files"); textColor: win.danger; onClicked: clearDialog.open() }
        }
    }
    Component {
        id: versionRow
        SettingsRow {
            title: qsTr("Version")
            supporting: Qt.application.version
        }
    }
    Component {
        id: updateRow
        SettingsRow {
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
            AppIcon { name: "retry"; size: 18; Layout.preferredWidth: 18; Layout.preferredHeight: 18; color: win.muted }
        }
    }
    Component {
        id: privacyRow
        SettingsRow {
            title: qsTr("Privacy policy")
            supporting: qsTr("Nothing is collected. Lists every connection the app makes.")
            link: true
            external: true
            onClicked: Qt.openUrlExternally("https://github.com/karmugilen/torrent-player/blob/v2.4.0/PRIVACY.md")
        }
    }
    Component {
        id: sourceRow
        SettingsRow {
            title: qsTr("Source code")
            supporting: qsTr("Free and open source.")
            link: true
            external: true
            onClicked: Qt.openUrlExternally("https://github.com/karmugilen/torrent-player")
        }
    }
    Component {
        id: licensesRow
        SettingsRow {
            title: qsTr("Open source licenses")
            supporting: qsTr("Licenses of the libraries the app is built with.")
            link: true
            external: true
            onClicked: Qt.openUrlExternally("https://github.com/karmugilen/torrent-player/blob/v2.4.4/NOTICE.md")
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
        height: Math.min(implicitHeight, win.height - 32)
        padding: win.compact ? 16 : 24
        Material.roundedScale: theme.radius
        background: Rectangle { color: win.surface; radius: win.radius; border.color: win.line }
        // As the content item it takes the dialog's width, so its wrapped height
        // doesn't feed back into the dialog's size.
        contentItem: Item {
            implicitHeight: clearText.implicitHeight
            Label {
                id: clearText
                width: clearDialog.availableWidth
                wrapMode: Text.Wrap
                color: win.muted
                text: qsTr("Erases every saved download from disk. The library list stays.")
            }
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

    // A quiet button at the end of a row.
    component ActionButton: AbstractButton {
        id: action
        property color textColor: win.textColor
        // What it acts on, for screen readers ("Change", "Save folder").
        property string description
        implicitWidth: Math.max(72, actionLabel.implicitWidth + 24)
        implicitHeight: Math.max(36, actionLabel.implicitHeight + 12)
        hoverEnabled: true
        focusPolicy: Qt.StrongFocus
        Accessible.role: Accessible.Button
        Accessible.name: text
        Accessible.description: description
        HoverHandler { cursorShape: Qt.PointingHandCursor }
        contentItem: Label {
            id: actionLabel
            text: action.text
            color: action.enabled ? action.textColor : win.muted
            opacity: action.enabled ? 1 : 0.6
            font.pixelSize: 13
            font.weight: Font.DemiBold
            horizontalAlignment: Text.AlignHCenter
            verticalAlignment: Text.AlignVCenter
            elide: Text.ElideRight
        }
        background: Rectangle {
            radius: win.smallRadius
            color: action.enabled && (action.hovered || action.down) ? Qt.lighter(win.surfaceHigh, 1.35) : win.surfaceHigh
        }
        Keys.onReturnPressed: click()
        Keys.onEnterPressed: click()
        SettingsFocusRing { target: action }
    }

    // One page in the list on the left.
    component HubItem: AbstractButton {
        id: hub
        property string title
        property string summary
        property string iconName
        property bool selected
        Layout.fillWidth: true
        implicitHeight: hubRow.implicitHeight + 20
        hoverEnabled: true
        focusPolicy: Qt.StrongFocus
        Accessible.role: Accessible.Button
        Accessible.name: title
        Accessible.description: summary
        Keys.onReturnPressed: click()
        Keys.onEnterPressed: click()
        HoverHandler { cursorShape: Qt.PointingHandCursor }
        background: Rectangle {
            radius: win.radius
            color: hub.selected ? Qt.alpha(theme.accent, 0.14)
                 : hub.hovered ? win.surfaceHigh : page.twoPane ? "transparent" : win.surface
            Behavior on color { enabled: !settings.reducedEffects; ColorAnimation { duration: 120 } }
        }
        contentItem: Item {
            RowLayout {
                id: hubRow
                anchors { left: parent.left; right: parent.right; verticalCenter: parent.verticalCenter; leftMargin: 12; rightMargin: 12 }
                spacing: 12
                AppIcon { name: hub.iconName; size: 22; Layout.preferredWidth: 22; Layout.preferredHeight: 22; color: hub.selected ? theme.accent : win.muted }
                ColumnLayout {
                    Layout.fillWidth: true
                    spacing: 2
                    Label {
                        Layout.fillWidth: true
                        text: hub.title
                        color: hub.selected ? theme.accent : win.textColor
                        font.pixelSize: 14
                        font.weight: hub.selected ? Font.DemiBold : Font.Normal
                        elide: Text.ElideRight
                    }
                    Label {
                        Layout.fillWidth: true
                        visible: text !== ""
                        text: hub.summary
                        color: win.muted
                        font.pixelSize: 12
                        elide: Text.ElideRight
                    }
                }
                AppIcon {
                    visible: !page.twoPane
                    name: "chevron"
                    size: 20
                    Layout.preferredWidth: 20
                    Layout.preferredHeight: 20
                    color: win.muted
                    rotation: Qt.application.layoutDirection === Qt.RightToLeft ? 180 : 0
                }
            }
        }
        SettingsFocusRing { target: hub }
    }
}
