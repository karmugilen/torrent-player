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
    property string kindFilter: "all"
    property string sortMode: "recent"
    property bool searchOpen: false
    readonly property bool filtersShown: (library.count >= 4 || search.text !== "" || kindFilter !== "all" || sortMode !== "recent" || searchOpen) && (win.height >= 300 || kindFilter !== "all" || search.text !== "")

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
            return qsTr("Add a magnet link, a link to a .torrent file, or a .torrent file from your computer. You can also drop one here.")
        if (search.text !== "")
            return qsTr("No items match '%1'. Try another search term.").arg(search.text)
        return qsTr("There are no downloads matching this filter.")
    }

    Shortcut { sequence: "Space"; context: Qt.ApplicationShortcut; enabled: win.onLibrary && page.currentKey !== "" && !search.activeFocus; onActivated: win.play(page.currentKey) }
    Shortcut { sequences: ["Return", "Enter"]; context: Qt.ApplicationShortcut; enabled: win.onLibrary && page.currentKey !== "" && !search.activeFocus; onActivated: win.openTorrent(page.currentKey) }
    Shortcut { sequence: "P"; context: Qt.ApplicationShortcut; enabled: win.onLibrary && page.currentKey !== "" && !search.activeFocus; onActivated: library.togglePause(page.currentKey) }
    Shortcut { sequence: "Delete"; context: Qt.ApplicationShortcut; enabled: win.onLibrary && page.currentKey !== "" && !search.activeFocus; onActivated: win.confirmRemove(page.currentKey) }
    Shortcut { sequences: ["/", "Ctrl+F"]; context: Qt.ApplicationShortcut; enabled: win.onLibrary; onActivated: page.openSearch() }
    Shortcut { sequence: "Home"; context: Qt.ApplicationShortcut; enabled: win.onLibrary && grid.count > 0 && !search.activeFocus; onActivated: { grid.currentIndex = 0; grid.forceActiveFocus() } }
    Shortcut { sequence: "End"; context: Qt.ApplicationShortcut; enabled: win.onLibrary && grid.count > 0 && !search.activeFocus; onActivated: { grid.currentIndex = grid.count - 1; grid.forceActiveFocus() } }

    LibraryProxyModel {
        id: libraryProxy
        sourceModel: library
        nameFilter: search.text
        kindFilter: page.kindFilter
        sortMode: page.sortMode
    }

    // On a narrow window search hides behind an icon and opens as its own row.
    readonly property bool searchShown: library.count > 0 && (!win.compact || searchOpen || search.text !== "")

    ColumnLayout {
        anchors.fill: parent
        spacing: 0

        // Header: name, search, totals, and the ways in. Narrow, the search field and
        // the speeds move to rows of their own and the rarer actions to a menu.
        GridLayout {
            id: header
            readonly property bool narrow: win.compact
            Layout.fillWidth: true
            Layout.margins: win.height < 400 ? 8 : win.pageMargin
            Layout.bottomMargin: win.height < 400 ? 4 : (narrow ? 8 : 12)
            columns: narrow ? 5 : 7
            columnSpacing: narrow ? 4 : 16
            rowSpacing: 4

            Label {
                Layout.row: 0; Layout.column: 0
                Layout.fillWidth: true
                text: "Torrent Player"
                elide: Text.ElideRight
                font.pixelSize: win.height < 400 ? 16 : (header.narrow ? 20 : 24)
                font.weight: Font.DemiBold
                color: win.textColor
            }
            Label {
                Layout.row: header.narrow ? 2 : 0
                Layout.column: header.narrow ? 0 : 1
                Layout.columnSpan: header.narrow ? 4 : 1
                visible: library.downloadSpeed > 0 || library.uploadSpeed > 0
                text: "↓ " + fmt.speed(library.downloadSpeed) + "   ↑ " + fmt.speed(library.uploadSpeed)
                color: win.muted
                font.pixelSize: header.narrow ? 12 : 13
            }
            TextField {
                id: search
                Layout.row: header.narrow ? 1 : 0
                Layout.column: header.narrow ? 0 : 2
                Layout.columnSpan: header.narrow ? 4 : 1
                Layout.fillWidth: header.narrow
                Layout.preferredWidth: header.narrow ? -1 : 260
                Layout.minimumWidth: header.narrow ? 0 : 160
                visible: page.searchShown
                placeholderText: qsTr("Search downloads")
                Accessible.name: qsTr("Search downloads")
                Keys.onEscapePressed: { text = ""; page.searchOpen = false; grid.forceActiveFocus() }
                Keys.onDownPressed: grid.forceActiveFocus()
            }
            ToolButton {
                Layout.row: 0; Layout.column: header.narrow ? 1 : 3
                visible: header.narrow && library.count > 0
                text: "⌕"
                font.pixelSize: 22
                Accessible.name: qsTr("Search downloads")
                ToolTip.visible: hovered
                ToolTip.text: qsTr("Search downloads")
                onClicked: {
                    if (page.searchOpen) {
                        search.text = ""
                        page.searchOpen = false
                        grid.forceActiveFocus()
                    } else {
                        page.openSearch()
                    }
                }
            }
            Button {
                Layout.row: 0; Layout.column: 4
                visible: !header.narrow
                text: qsTr("Open file")
                flat: true
                onClicked: picker.open("torrent")
            }
            Button {
                Layout.row: 0; Layout.column: header.narrow ? 2 : 5
                text: header.narrow ? "+" : qsTr("Add")
                font.pixelSize: header.narrow ? 20 : 14
                highlighted: true
                Accessible.name: qsTr("Add")
                ToolTip.visible: header.narrow && hovered
                ToolTip.text: qsTr("Add")
                onClicked: win.openAdd("")
            }
            ToolButton {
                Layout.row: 0; Layout.column: header.narrow ? 3 : 6
                visible: header.narrow
                text: "⋮"
                font.pixelSize: 18
                ToolTip.visible: hovered
                ToolTip.text: qsTr("More")
                onClicked: moreMenu.popup()
                Menu {
                    id: moreMenu
                    Material.roundedScale: theme.radius
                    MenuItem { text: qsTr("Open file"); onTriggered: picker.open("torrent") }
                    MenuItem { text: qsTr("Pause all"); enabled: library.activeCount > 0; onTriggered: library.pauseAll() }
                    MenuItem { text: qsTr("Resume all"); onTriggered: library.resumeAll() }
                }
            }
            ToolButton {
                Layout.row: 0; Layout.column: header.narrow ? 4 : 6
                text: "⚙"
                font.pixelSize: 18
                Accessible.name: qsTr("Settings")
                ToolTip.visible: hovered
                ToolTip.text: qsTr("Settings")
                onClicked: win.openSettings()
            }
        }

        // Filter chips and sort, matching Android LibraryScreen (shown once the library has a few items).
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
                        delegate: Button {
                            required property var modelData
                            text: modelData.label + " " + libraryProxy.countFor(modelData.id)
                            flat: page.kindFilter !== modelData.id
                            highlighted: page.kindFilter === modelData.id
                            font.pixelSize: 12
                            implicitHeight: 28
                            topPadding: 4
                            bottomPadding: 4
                            leftPadding: 10
                            rightPadding: 10
                            onClicked: page.kindFilter = modelData.id
                        }
                    }
                }
            }

            Button {
                id: sortButton
                flat: true
                text: qsTr("Sort: %1").arg(page.sortLabel(page.sortMode))
                font.pixelSize: 12
                implicitHeight: 28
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

            ToolButton {
                visible: !header.narrow && library.count > 0
                text: "❚❚"
                font.pixelSize: 12
                implicitWidth: 32
                implicitHeight: 28
                enabled: library.activeCount > 0
                Accessible.name: qsTr("Pause all")
                ToolTip.visible: hovered
                ToolTip.text: qsTr("Pause all")
                onClicked: library.pauseAll()
            }
            ToolButton {
                visible: !header.narrow && library.count > 0
                text: "▶"
                font.pixelSize: 12
                implicitWidth: 32
                implicitHeight: 28
                Accessible.name: qsTr("Resume all")
                ToolTip.visible: hovered
                ToolTip.text: qsTr("Resume all")
                onClicked: library.resumeAll()
            }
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
            readonly property int columns: Math.max(1, Math.floor(width / (win.compact ? 300 : 260)))
            cellWidth: Math.floor(width / columns)
            // Short windows drop the poster (pictureHeight 0) so the name stays visible.
            readonly property bool useRow: win.height < 360 || height < 160
            readonly property int pictureHeight: {
                if (useRow)
                    return 0
                const minPic = win.height < 400 ? 48 : 72
                const chrome = win.height < 400 ? 80 : 106
                return Math.max(minPic, Math.min(Math.round((cellWidth - 18) * 9 / 16), Math.max(minPic, height - chrome)))
            }
            cellHeight: useRow ? 64 : (pictureHeight + (win.height < 400 ? 80 : 106))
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
                width: grid.cellWidth
                height: grid.cellHeight
                current: GridView.isCurrentItem && grid.activeFocus
                onClicked: { grid.currentIndex = index; grid.forceActiveFocus() }
            }
            Component.onCompleted: forceActiveFocus()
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
            spacing: 12
            Label {
                Layout.fillWidth: true
                horizontalAlignment: Text.AlignHCenter
                wrapMode: Text.Wrap
                text: page.emptyTitle()
                font.pixelSize: 20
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
                Layout.topMargin: 8
                visible: library.count === 0
                spacing: 12
                Button { text: qsTr("Paste a link"); highlighted: true; onClicked: win.openAdd(library.clipboardText()) }
                Button { text: qsTr("Open torrent file"); flat: true; onClicked: picker.open("torrent") }
            }
            Button {
                Layout.alignment: Qt.AlignHCenter
                Layout.topMargin: 4
                visible: library.count > 0 && page.kindFilter !== "all"
                text: qsTr("Show all")
                flat: true
                onClicked: page.kindFilter = "all"
            }
            Label {
                Layout.alignment: Qt.AlignHCenter
                Layout.topMargin: 8
                visible: library.count === 0
                text: qsTr("Press ? for keyboard shortcuts")
                color: win.muted
                font.pixelSize: 12
            }
        }
    }
}
