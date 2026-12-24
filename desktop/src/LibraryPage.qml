import QtQuick
import QtQuick.Controls
import QtQuick.Controls.Material
import QtQuick.Layouts
import TorrentPlayer 1.0

Page {
    id: page
    readonly property string pageTitle: ""
    background: Rectangle { color: "#0e0e10" }

    // Keyboard actions on the selected card.
    readonly property string currentKey: grid.currentItem ? grid.currentItem.cardKey : ""
    readonly property string kindFilter: win.libraryFilter
    readonly property var counts: libraryProxy.counts
    property string sortMode: "recent"
    property bool searchOpen: false
    readonly property bool filtersShown: (library.count >= 4 || search.text !== "" || kindFilter !== "all" || sortMode !== "recent" || searchOpen) && !win.sidebarShown && (win.height >= 300 || kindFilter !== "all" || search.text !== "")

    // The grid is a focus scope: without letting go of the row, focus would go back to it.
    function focusGrid() {
        if (grid.headerItem)
            grid.headerItem.row.focus = false
        grid.forceActiveFocus()
    }
    function openSearch() {
        searchOpen = true
        search.forceActiveFocus()
    }
    function sortLabel(mode) {
        switch (mode) {
        case "name": return qsTr("Name")
        case "progress": return qsTr("Progress")
        case "status": return qsTr("Status")
        default: return qsTr("Recent")
        }
    }
    function libraryTitle() {
        if (!win.sidebarShown)
            return "Torrent Player"
        switch (kindFilter) {
        case "active": return qsTr("Active")
        case "ready": return qsTr("Ready")
        case "attention": return qsTr("Attention")
        default: return qsTr("Library")
        }
    }
    function emptyTitle() {
        if (library.count === 0)
            return qsTr("No downloads yet")
        if (search.text !== "")
            return qsTr("No matching downloads")
        switch (kindFilter) {
        case "active": return qsTr("No active downloads")
        case "ready": return qsTr("No ready downloads")
        case "attention": return qsTr("Nothing needs attention")
        default: return qsTr("No matching downloads")
        }
    }
    function emptyBody() {
        if (library.count === 0)
            return qsTr("Add a magnet link or a .torrent file, and watch while it downloads.")
        if (search.text !== "")
            return qsTr("No items match '%1'. Try another search term.").arg(search.text)
        return qsTr("There are no downloads matching this filter.")
    }

    Shortcut { sequence: "Space"; context: Qt.ApplicationShortcut; enabled: win.onLibrary && page.currentKey !== "" && !search.activeFocus; onActivated: win.play(page.currentKey) }
    Shortcut { sequences: ["Return", "Enter"]; context: Qt.ApplicationShortcut; enabled: win.onLibrary && page.currentKey !== "" && !search.activeFocus; onActivated: win.openTorrent(page.currentKey) }
    Shortcut { sequence: "P"; context: Qt.ApplicationShortcut; enabled: win.onLibrary && page.currentKey !== "" && !search.activeFocus; onActivated: library.togglePause(page.currentKey) }
    Shortcut { sequence: "Delete"; context: Qt.ApplicationShortcut; enabled: win.onLibrary && page.currentKey !== "" && !search.activeFocus; onActivated: win.confirmRemove(page.currentKey) }
    Shortcut { sequences: ["/", "Ctrl+F"]; context: Qt.ApplicationShortcut; enabled: win.onLibrary; onActivated: page.openSearch() }
    Shortcut { sequence: "Home"; context: Qt.ApplicationShortcut; enabled: win.onLibrary && grid.count > 0 && !search.activeFocus; onActivated: { grid.currentIndex = 0; page.focusGrid(); gridScroller.scrollToTop() } }
    Shortcut { sequence: "End"; context: Qt.ApplicationShortcut; enabled: win.onLibrary && grid.count > 0 && !search.activeFocus; onActivated: { grid.currentIndex = grid.count - 1; page.focusGrid(); gridScroller.scrollToEnd() } }

    LibraryProxyModel {
        id: libraryProxy
        sourceModel: library
        nameFilter: search.text
        kindFilter: page.kindFilter
        sortMode: page.sortMode
    }

    component SortButton: Button {
        id: sortButton
        property bool iconOnly: false
        flat: true
        implicitHeight: 40
        leftPadding: 12
        rightPadding: 12
        font.pixelSize: 12
        text: qsTr("Sort: %1").arg(page.sortLabel(page.sortMode))
        Accessible.name: text
        ToolTip.text: text
        ToolTip.visible: hovered && iconOnly
        ToolTip.delay: 500
        contentItem: Row {
            spacing: 8
            AppIcon { anchors.verticalCenter: parent.verticalCenter; name: "sort"; size: sortButton.iconOnly ? 22 : 18; color: win.textColor; width: size; height: size }
            Label {
                anchors.verticalCenter: parent.verticalCenter
                visible: !sortButton.iconOnly
                text: sortButton.text
                font: sortButton.font
                color: win.textColor
            }
        }
        onClicked: sortMenu.popup(sortButton, 0, sortButton.height)
        Menu {
            id: sortMenu
            Material.roundedScale: theme.radius
            Repeater {
                model: [
                    { id: "recent", label: qsTr("Recent") },
                    { id: "name", label: qsTr("Name") },
                    { id: "progress", label: qsTr("Progress") },
                    { id: "status", label: qsTr("Status") }
                ]
                delegate: MenuItem {
                    required property var modelData
                    text: modelData.label
                    checkable: true
                    checked: page.sortMode === modelData.id
                    onTriggered: page.sortMode = modelData.id
                }
            }
        }
    }

    FontMetrics { id: nameFont; font.pixelSize: 14; font.weight: Font.Medium }
    FontMetrics { id: smallFont; font.pixelSize: 12 }

    // On a narrow window search hides behind an icon and opens as its own row.
    readonly property bool searchShown: library.count > 0 && (!win.compact || searchOpen || search.text !== "")

    ColumnLayout {
        anchors.fill: parent
        spacing: 0

        // One row: name, search, sort and the rest. Without the sidebar it also has its
        // Add and Settings; narrow, the search field and the speeds get rows of their own.
        GridLayout {
            id: header
            readonly property bool narrow: win.compact
            Layout.fillWidth: true
            Layout.margins: win.height < 400 ? 8 : (narrow ? 12 : 16)
            Layout.leftMargin: win.pageMargin
            Layout.rightMargin: narrow ? 8 : win.pageMargin
            Layout.bottomMargin: win.height < 400 ? 4 : (narrow ? 8 : 12)
            columns: narrow ? 6 : 8
            columnSpacing: narrow ? 4 : 8
            rowSpacing: 4

            Label {
                Layout.row: 0; Layout.column: 0
                Layout.fillWidth: true
                Layout.minimumHeight: win.height < 400 ? 32 : 40
                verticalAlignment: Text.AlignVCenter
                text: page.libraryTitle()
                horizontalAlignment: Text.AlignLeft
                elide: Text.ElideRight
                font.pixelSize: win.height < 400 ? 16 : (header.narrow ? 20 : 22)
                font.weight: Font.DemiBold
                color: win.textColor
            }
            // The sidebar has the speeds when it is open.
            RowLayout {
                Layout.row: header.narrow ? 2 : 0
                Layout.column: header.narrow ? 0 : 1
                Layout.columnSpan: header.narrow ? 6 : 1
                Layout.rightMargin: 8
                visible: !win.sidebarStats && (library.downloadSpeed > 0 || library.uploadSpeed > 0)
                spacing: 4
                AppIcon { name: "down"; size: 14; color: win.muted; Layout.preferredWidth: size; Layout.preferredHeight: size }
                Label { text: fmt.speed(library.downloadSpeed); color: win.muted; font.pixelSize: 12; Layout.rightMargin: 8 }
                AppIcon { name: "up"; size: 14; color: win.muted; Layout.preferredWidth: size; Layout.preferredHeight: size }
                Label { text: fmt.speed(library.uploadSpeed); color: win.muted; font.pixelSize: 12 }
            }
            TextField {
                id: search
                Layout.row: header.narrow ? 1 : 0
                Layout.column: header.narrow ? 0 : 2
                Layout.columnSpan: header.narrow ? 6 : 1
                Layout.fillWidth: header.narrow
                Layout.rightMargin: header.narrow ? 4 : 0
                Layout.preferredWidth: header.narrow ? -1 : 280
                Layout.preferredHeight: 40
                Layout.minimumWidth: header.narrow ? 0 : 160
                visible: page.searchShown
                topPadding: 0
                bottomPadding: 0
                verticalAlignment: TextInput.AlignVCenter
                leftPadding: win.rtl ? 40 : 44
                rightPadding: win.rtl ? 44 : 40
                font.pixelSize: 14
                // Material floats the placeholder onto an outline this field does not have.
                placeholderText: ""
                Accessible.name: qsTr("Search downloads")
                background: Rectangle {
                    radius: win.radius
                    color: search.hovered || search.activeFocus ? win.surfaceHigh : win.surface
                    border.width: search.activeFocus ? 2 : 0
                    border.color: theme.accent
                    AppIcon {
                        anchors { left: parent.left; leftMargin: 14; verticalCenter: parent.verticalCenter }
                        name: "search"
                        size: 18
                        width: size
                        height: size
                        color: win.muted
                    }
                    Label {
                        anchors { left: parent.left; right: parent.right; leftMargin: 44; rightMargin: 12; verticalCenter: parent.verticalCenter }
                        visible: search.length === 0 && search.preeditText === ""
                        text: qsTr("Search downloads")
                        horizontalAlignment: Text.AlignLeft
                        elide: Text.ElideRight
                        font.pixelSize: 14
                        color: win.muted
                    }
                }
                IconToolButton {
                    anchors { right: parent.right; rightMargin: 4; verticalCenter: parent.verticalCenter }
                    width: 32
                    height: 32
                    visible: search.length > 0
                    focusPolicy: Qt.NoFocus
                    iconName: "close"
                    iconSize: 16
                    tip: qsTr("Clear search")
                    onClicked: search.clear()
                }
                Keys.onEscapePressed: { text = ""; page.searchOpen = false; page.focusGrid() }
                Keys.onDownPressed: page.focusGrid()
            }
            IconToolButton {
                Layout.row: 0; Layout.column: header.narrow ? 1 : 3
                visible: header.narrow && library.count > 0
                iconName: "search"
                tip: qsTr("Search downloads")
                onClicked: {
                    if (page.searchOpen) {
                        search.text = ""
                        page.searchOpen = false
                        page.focusGrid()
                    } else {
                        page.openSearch()
                    }
                }
            }
            SortButton {
                Layout.row: 0; Layout.column: header.narrow ? 2 : 4
                visible: win.sidebarShown && library.count > 1
                iconOnly: header.narrow
            }
            AccentButton {
                id: addButton
                Layout.row: 0; Layout.column: header.narrow ? 3 : 5
                visible: !win.sidebarShown
                text: header.narrow ? "" : qsTr("Add")
                Accessible.name: qsTr("Add")
                ToolTip.visible: header.narrow && hovered
                ToolTip.text: qsTr("Add")
                onClicked: win.openAdd("")
                AppIcon { anchors.centerIn: parent; visible: header.narrow; name: "add"; size: 20; color: theme.accentForeground; width: size; height: size }
            }
            IconToolButton {
                Layout.row: 0; Layout.column: header.narrow ? 4 : 6
                iconName: "more"
                tip: qsTr("More")
                onClicked: moreMenu.popup()
                Menu {
                    id: moreMenu
                    Material.roundedScale: theme.radius
                    MenuItem { text: qsTr("Open file"); onTriggered: picker.open("torrent") }
                    MenuItem { text: qsTr("Pause all"); enabled: library.activeCount > 0; onTriggered: library.pauseAll() }
                    MenuItem { text: qsTr("Resume all"); enabled: library.count > 0; onTriggered: library.resumeAll() }
                }
            }
            IconToolButton {
                Layout.row: 0; Layout.column: header.narrow ? 5 : 7
                visible: !win.sidebarShown
                iconName: "settings"
                tip: qsTr("Settings")
                onClicked: win.openSettings()
            }
        }

        // Filter chips and sort where there is no sidebar, matching Android LibraryScreen
        // (shown once the library has a few items).
        RowLayout {
            id: filterBar
            Layout.fillWidth: true
            Layout.leftMargin: win.pageMargin
            Layout.rightMargin: win.pageMargin
            Layout.bottomMargin: 8
            visible: page.filtersShown
            spacing: 8

            Flickable {
                id: chipFlick
                Layout.fillWidth: true
                Layout.preferredHeight: chipRow.implicitHeight
                contentWidth: chipRow.implicitWidth
                contentHeight: height
                clip: true
                boundsBehavior: Flickable.StopAtBounds
                flickableDirection: Flickable.HorizontalFlick
                Row {
                    id: chipRow
                    spacing: 6
                    Repeater {
                        model: [
                            { id: "all", label: qsTr("All") },
                            { id: "active", label: qsTr("Active") },
                            { id: "ready", label: qsTr("Ready") },
                            { id: "attention", label: qsTr("Attention") }
                        ]
                        delegate: AccentButton {
                            required property var modelData
                            text: modelData.label + " " + (page.counts[modelData.id] || 0)
                            flat: page.kindFilter !== modelData.id
                            highlighted: page.kindFilter === modelData.id
                            font.pixelSize: 12
                            implicitHeight: 32
                            topPadding: 4
                            bottomPadding: 4
                            leftPadding: 10
                            rightPadding: 10
                            onClicked: win.libraryFilter = modelData.id
                        }
                    }
                }
            }

            SortButton { iconOnly: win.compact }
        }

        GridView {
            id: grid
            Layout.fillWidth: true
            Layout.fillHeight: true
            Layout.leftMargin: win.pageMargin - 8
            Layout.rightMargin: win.pageMargin - 8
            clip: true
            focus: true
            model: libraryProxy
            keyNavigationEnabled: true
            // One column on a narrow window; tablet-wide windows get more columns like Android.
            readonly property int columns: Math.max(1, Math.floor(width / 268))
            cellWidth: Math.floor(width / columns)
            // Short windows drop the poster (pictureHeight 0) so the name stays visible.
            readonly property bool useRow: win.height < 360 || height < 160
            readonly property int pictureHeight: {
                if (useRow)
                    return 0
                const minPic = win.height < 400 ? 48 : 72
                return Math.max(minPic, Math.min(Math.round((cellWidth - 16) * 9 / 16), Math.max(minPic, height - textHeight - 16)))
            }
            // Under the picture: the name on two lines (one when short), state, details.
            readonly property bool shortText: win.height < 400
            readonly property int textHeight: 24 + Math.ceil(nameFont.lineSpacing) * (shortText ? 1 : 2) + 12 + 18
                                              + (shortText ? 0 : 4 + Math.ceil(smallFont.height))
            cellHeight: useRow ? 64 : pictureHeight + textHeight + 16
            // Arrow keys show the selected card's buttons, as the pointer does.
            property bool keysUsed: false
            Keys.onPressed: (event) => { keysUsed = true; event.accepted = false }

            // Continue watching scrolls away with the grid.
            readonly property bool continueShown: library.continueWatching.length > 0 && page.kindFilter === "all"
                                                  && search.text === "" && win.height >= 480
            header: Item {
                readonly property alias row: continueRow
                width: grid.width
                height: grid.continueShown ? continueRow.implicitHeight + 16 + 32 : 0
                visible: grid.continueShown
                ContinueWatching {
                    id: continueRow
                    width: parent.width
                    cardWidth: win.height < 700 ? 192 : 224
                    items: library.continueWatching
                    onLeave: page.focusGrid()
                }
                Label {
                    anchors { left: parent.left; right: parent.right; bottom: parent.bottom; leftMargin: 8; rightMargin: 8; bottomMargin: 4 }
                    height: 24
                    verticalAlignment: Text.AlignVCenter
                    text: qsTr("Downloads")
                    horizontalAlignment: Text.AlignLeft
                    elide: Text.ElideRight
                    font.pixelSize: 15
                    font.weight: Font.DemiBold
                    color: win.textColor
                }
            }
            // A view that was at the top stays there when the row comes, goes or grows.
            property bool atTop: true
            onContentYChanged: if (moving || gridScroller.active) atTop = contentY <= originY + 1
            onOriginYChanged: if (atTop) Qt.callLater(positionViewAtBeginning)
            ScrollBar.vertical: ScrollBar {}
            WheelScroll {
                id: gridScroller
                flickable: grid
                lineHeight: Math.max(40, Math.round(grid.cellHeight / 3))
            }
            // Page keys scroll the grid; arrows still move the current card.
            Shortcut { sequence: "PgDown"; context: Qt.ApplicationShortcut; enabled: win.onLibrary && !search.activeFocus; onActivated: gridScroller.scrollPage(1) }
            Shortcut { sequence: "PgUp"; context: Qt.ApplicationShortcut; enabled: win.onLibrary && !search.activeFocus; onActivated: gridScroller.scrollPage(-1) }
            Shortcut { sequence: "Home"; context: Qt.ApplicationShortcut; enabled: win.onLibrary && !search.activeFocus; onActivated: gridScroller.scrollToTop() }
            Shortcut { sequence: "End"; context: Qt.ApplicationShortcut; enabled: win.onLibrary && !search.activeFocus; onActivated: gridScroller.scrollToEnd() }
            delegate: TorrentCard {
                pictureHeight: grid.pictureHeight
                shortText: grid.shortText
                showActions: current && grid.keysUsed
                width: grid.cellWidth
                height: grid.cellHeight
                current: GridView.isCurrentItem && grid.activeFocus && !(grid.headerItem && grid.headerItem.row.activeFocus)
                onClicked: { grid.currentIndex = index; page.focusGrid() }
            }
            Component.onCompleted: page.focusGrid()
        }
    }

    // Nothing yet, or nothing that matches: centred under the header, scrolling when short.
    Flickable {
        id: emptyFlick
        x: grid.x
        y: grid.y
        width: grid.width
        height: grid.height
        visible: grid.count === 0
        contentWidth: width
        contentHeight: Math.max(height, empty.implicitHeight + 32)
        clip: true
        boundsBehavior: Flickable.StopAtBounds
        ScrollBar.vertical: ScrollBar {}
        WheelScroll { flickable: emptyFlick }
        ColumnLayout {
            id: empty
            width: Math.min(440, emptyFlick.width - 32)
            x: (emptyFlick.width - width) / 2
            y: Math.max(16, (emptyFlick.contentHeight - implicitHeight) / 2)
            spacing: 8
            Rectangle {
                Layout.alignment: Qt.AlignHCenter
                Layout.preferredWidth: 88
                Layout.preferredHeight: 88
                Layout.bottomMargin: 8
                visible: emptyFlick.height >= 320
                radius: theme.radius > 0 ? 44 : 0
                color: win.surface
                AppIcon {
                    anchors.centerIn: parent
                    name: library.count === 0 ? "movie" : search.text !== "" ? "search" : page.kindFilter === "attention" ? "ready" : "library"
                    size: 40
                    width: size
                    height: size
                    color: library.count === 0 ? theme.accent : win.muted
                }
            }
            Label {
                Layout.fillWidth: true
                horizontalAlignment: Text.AlignHCenter
                wrapMode: Text.Wrap
                text: page.emptyTitle()
                font.pixelSize: 22
                font.weight: Font.DemiBold
                color: win.textColor
            }
            Label {
                Layout.fillWidth: true
                horizontalAlignment: Text.AlignHCenter
                wrapMode: Text.Wrap
                color: win.muted
                text: page.emptyBody()
            }
            Flow {
                Layout.alignment: Qt.AlignHCenter
                Layout.maximumWidth: empty.width
                Layout.topMargin: 12
                visible: library.count === 0
                spacing: 12
                AccentButton { text: qsTr("Paste a link"); onClicked: win.openAdd(library.clipboardText()) }
                Button { text: qsTr("Open torrent file"); flat: true; onClicked: picker.open("torrent") }
            }
            Button {
                Layout.alignment: Qt.AlignHCenter
                Layout.topMargin: 4
                visible: library.count > 0 && page.kindFilter !== "all"
                text: qsTr("Show all")
                flat: true
                onClicked: win.libraryFilter = "all"
            }
            Label {
                Layout.alignment: Qt.AlignHCenter
                Layout.topMargin: 12
                Layout.maximumWidth: empty.width
                horizontalAlignment: Text.AlignHCenter
                wrapMode: Text.Wrap
                visible: library.count === 0
                text: qsTr("Or drop a link or a file anywhere in this window. Press ? for keyboard shortcuts.")
                color: win.muted
                font.pixelSize: 12
            }
        }
    }
}
