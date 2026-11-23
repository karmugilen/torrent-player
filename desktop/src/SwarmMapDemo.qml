import QtQuick
import QtQuick.Controls
import QtQuick.Layouts

// Harness-only page that hosts SwarmMapSection so screenshots can prove the card
// without waiting for TorrentPage wiring (another agent owns that file).
Page {
    id: page
    property string torrentKey
    readonly property var info: library.revision >= 0 ? library.details(torrentKey) : ({})
    readonly property string engineId: (info && info.engineId) ? info.engineId : ""
    readonly property string pageTitle: info.name ? qsTr("Swarm map · %1").arg(info.name) : qsTr("Swarm map")
    background: Rectangle { color: "#0e0e10" }

    Flickable {
        id: flick
        anchors.fill: parent
        contentWidth: width
        contentHeight: body.implicitHeight
        clip: true
        boundsBehavior: Flickable.StopAtBounds

        ColumnLayout {
            id: body
            width: flick.width
            spacing: 12

            RowLayout {
                Layout.fillWidth: true
                Layout.leftMargin: win.pageMargin
                Layout.rightMargin: win.pageMargin
                Layout.topMargin: win.compact ? 8 : 16
                spacing: 8
                ToolButton {
                    text: "←"
                    font.pixelSize: 20
                    ToolTip.text: qsTr("Back")
                    ToolTip.visible: hovered
                    onClicked: page.StackView.view.pop()
                }
                Label {
                    Layout.fillWidth: true
                    text: page.pageTitle
                    elide: Text.ElideMiddle
                    font.pixelSize: win.compact ? 17 : 20
                    font.weight: Font.DemiBold
                    color: win.textColor
                }
            }

            SwarmMapSection {
                id: section
                Layout.fillWidth: true
                Layout.leftMargin: win.pageMargin
                Layout.rightMargin: win.pageMargin
                Layout.bottomMargin: 16
                // Cap the card width so 1600 px windows still look like the torrent page column.
                Layout.maximumWidth: 1400
                Layout.alignment: Qt.AlignHCenter
                torrentKey: page.torrentKey
                engineId: page.engineId
                active: page.StackView.status === StackView.Active && page.visible
                onOpenPeers: win.openPeers(page.torrentKey)
            }
        }
    }
}
