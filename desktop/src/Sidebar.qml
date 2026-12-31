import QtQuick
import QtQuick.Controls
import QtQuick.Controls.Material
import QtQuick.Layouts

// The app's frame on a wide window: name, Add, library filters, Settings and the live
// totals. `expanded` false is the icon-only rail.
Rectangle {
    id: sidebar
    property bool expanded: true
    property bool showStats: true
    property var counts: ({})
    // What is on screen: a filter id, "settings", or "" for none.
    property string currentItem: "all"
    signal filterChosen(string filter)

    color: win.surface

    property double freeBytes: -1
    function refreshFree() { freeBytes = library.freeBytes() }
    Timer {
        interval: 5000
        repeat: true
        triggeredOnStart: true
        running: sidebar.visible && sidebar.showStats && sidebar.Window.visibility !== Window.Hidden && sidebar.Window.visibility !== Window.Minimized
        onTriggered: sidebar.refreshFree()
    }
    Connections {
        target: library
        function onSaveDirectoryChanged() { sidebar.refreshFree() }
    }

    Flickable {
        id: flick
        anchors { left: parent.left; right: parent.right; top: parent.top; bottom: stats.visible ? stats.top : parent.bottom }
        contentWidth: width
        contentHeight: nav.implicitHeight + 24
        clip: true
        boundsBehavior: Flickable.StopAtBounds
        interactive: contentHeight > height
        WheelScroll { flickable: flick }

        ColumnLayout {
            id: nav
            x: 12
            y: 12
            width: flick.width - 24
            spacing: 4

            RowLayout {
                Layout.fillWidth: true
                Layout.preferredHeight: 40
                Layout.bottomMargin: 8
                spacing: 12
                Image {
                    Layout.alignment: sidebar.expanded ? Qt.AlignVCenter : Qt.AlignCenter
                    Layout.leftMargin: sidebar.expanded ? 8 : 0
                    Layout.preferredWidth: 28
                    Layout.preferredHeight: 28
                    source: "qrc:/icons/torrentplayer.png"
                    sourceSize: Qt.size(56, 56)
                    fillMode: Image.PreserveAspectFit
                    smooth: true
                    mipmap: true
                }
                Label {
                    Layout.fillWidth: true
                    visible: sidebar.expanded
                    text: "Torrent Player"
                    horizontalAlignment: Text.AlignLeft
                    elide: Text.ElideRight
                    font.pixelSize: 15
                    font.weight: Font.DemiBold
                    color: win.textColor
                }
            }
            AccentButton {
                id: addButton
                Layout.fillWidth: true
                Layout.preferredHeight: sidebar.expanded ? implicitHeight : 48
                Layout.bottomMargin: 8
                leftPadding: 0
                rightPadding: 0
                text: qsTr("Add")
                focusPolicy: Qt.TabFocus
                Accessible.name: qsTr("Add")
                ToolTip.text: qsTr("Add a magnet link or torrent URL")
                ToolTip.visible: hovered
                ToolTip.delay: 500
                Keys.onShortcutOverride: (event) => { event.accepted = event.key === Qt.Key_Space || event.key === Qt.Key_Return }
                Keys.onReturnPressed: click()
                contentItem: Item {
                    Row {
                        anchors.centerIn: parent
                        spacing: 8
                        AppIcon { anchors.verticalCenter: parent.verticalCenter; name: "add"; size: 20; color: theme.accentForeground; width: size; height: size }
                        Label {
                            anchors.verticalCenter: parent.verticalCenter
                            visible: sidebar.expanded
                            text: addButton.text
                            font: addButton.font
                            color: theme.accentForeground
                        }
                    }
                }
                onClicked: win.openAdd("")
            }

            Repeater {
                model: [
                    { id: "all", label: qsTr("All"), icon: "library" },
                    { id: "active", label: qsTr("Active"), icon: "download" },
                    { id: "ready", label: qsTr("Ready"), icon: "ready" },
                    { id: "attention", label: qsTr("Attention"), icon: "attention" }
                ]
                delegate: SidebarItem {
                    required property var modelData
                    Layout.fillWidth: true
                    expanded: sidebar.expanded
                    text: modelData.label
                    iconName: modelData.icon
                    count: sidebar.counts[modelData.id] || 0
                    alert: modelData.id === "attention" && count > 0
                    selected: sidebar.currentItem === modelData.id
                    onClicked: sidebar.filterChosen(modelData.id)
                }
            }

            Rectangle {
                Layout.fillWidth: true
                Layout.topMargin: 8
                Layout.bottomMargin: 8
                Layout.preferredHeight: 1
                color: win.line
            }
            SidebarItem {
                Layout.fillWidth: true
                expanded: sidebar.expanded
                text: qsTr("Settings")
                iconName: "settings"
                selected: sidebar.currentItem === "settings"
                onClicked: win.openSettings()
            }
        }
    }

    ColumnLayout {
        id: stats
        anchors { left: parent.left; right: parent.right; bottom: parent.bottom; margins: 24; bottomMargin: 20 }
        visible: sidebar.expanded && sidebar.showStats
        spacing: 8
        Repeater {
            model: [
                { icon: "down", label: qsTr("Download speed"), text: fmt.speed(library.downloadSpeed), on: library.downloadSpeed > 0 },
                { icon: "up", label: qsTr("Upload speed"), text: fmt.speed(library.uploadSpeed), on: library.uploadSpeed > 0 },
                { icon: "disk", label: qsTr("Free space"), text: sidebar.freeBytes < 0 ? "" : qsTr("%1 free").arg(fmt.bytes(sidebar.freeBytes)), on: false }
            ]
            delegate: RowLayout {
                id: stat
                required property var modelData
                Layout.fillWidth: true
                visible: modelData.text !== ""
                spacing: 12
                AppIcon { name: stat.modelData.icon; size: 16; color: stat.modelData.on ? theme.accent : win.muted; Layout.preferredWidth: size; Layout.preferredHeight: size }
                Label {
                    Layout.fillWidth: true
                    text: stat.modelData.text
                    horizontalAlignment: Text.AlignLeft
                    elide: Text.ElideRight
                    font.pixelSize: 12
                    color: stat.modelData.on ? win.textColor : win.muted
                    Accessible.name: stat.modelData.label + " " + stat.modelData.text
                }
            }
        }
    }
}
