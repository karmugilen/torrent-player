import QtQuick
import QtQuick.Controls
import QtQuick.Controls.Material
import QtQuick.Layouts
import Webtor 1.0

// Swarm map card (Android ConnectionMapSection): where the peers are, or a short list
// of the connections, and the way to the full Peers page.
Item {
    id: root
    objectName: "swarmMapSection"
    property string torrentKey
    property string engineId
    property bool active: true
    signal openPeers()

    readonly property var info: library && library.revision >= 0 ? library.details(torrentKey) : ({})
    // Explicit override wins; otherwise use the id library.details exposes after attach.
    readonly property string resolvedEngineId: engineId || (info && info.engineId) || ""
    readonly property int cardPad: win.compact ? 12 : 16
    property bool worldView: true
    // The inline list keeps to a few; "See all peers" opens the rest.
    readonly property int shownPeers: 6

    // Stick to the page column; do not let WorldMap's painted size widen the ListView.
    clip: true
    implicitWidth: width
    implicitHeight: card.implicitHeight

    // Capture context objects under other names. A child binding like
    // `engine: engine` resolves to the child's own null engine property.
    readonly property var ctxEngine: engine
    readonly property var ctxLibrary: library

    TorrentConnections {
        id: swarm
        objectName: "swarmConnections"
        engine: root.ctxEngine
        library: root.ctxLibrary
        torrentKey: root.torrentKey
        engineId: root.resolvedEngineId
        active: root.active && root.visible
        // Mirror into section properties so Labels track snapshotChanged reliably.
        onSnapshotChanged: {
            root.connectionsStatus = status
            root.connectionsPeerCount = peerCount
        }
        onTorrentKeyChanged: root.connectionsStatus = status
        onEngineIdChanged: root.connectionsStatus = status
        Component.onCompleted: {
            root.connectionsStatus = status
            root.connectionsPeerCount = peerCount
        }
    }

    // The whole summary, protocol versions included: the page's Details show it.
    property string connectionsStatus: qsTr("Finding connections…")
    property int connectionsPeerCount: 0
    readonly property bool connected: connectionsPeerCount > 0
    // "TCP 40 · uTP 12"
    readonly property string transportsText: (swarm.transports || []).map(t => t.name + " " + t.count).join(" · ")

    function activityLabel(activity) {
        if (activity === "receiving")
            return qsTr("Receiving")
        if (activity === "sending")
            return qsTr("Sending")
        return qsTr("Idle")
    }

    Rectangle {
        id: card
        anchors { left: parent.left; right: parent.right; top: parent.top }
        radius: win.radius
        color: win.surface
        implicitHeight: body.implicitHeight + root.cardPad * 2

        ColumnLayout {
            id: body
            anchors { left: parent.left; right: parent.right; top: parent.top; margins: root.cardPad }
            spacing: 16

            GridLayout {
                Layout.fillWidth: true
                columns: root.width < 520 ? 1 : 2
                columnSpacing: 16
                rowSpacing: 12
                ColumnLayout {
                    Layout.fillWidth: true
                    spacing: 4
                    Label {
                        horizontalAlignment: Text.AlignLeft
                        Layout.fillWidth: true
                        text: qsTr("Swarm map")
                        color: win.textColor
                        font.pixelSize: 15
                        font.weight: Font.DemiBold
                        elide: Text.ElideRight
                    }
                    Label {
                        horizontalAlignment: Text.AlignLeft
                        Layout.fillWidth: true
                        text: root.connected ? qsTr("%n peers", "", root.connectionsPeerCount) : root.connectionsStatus
                        color: win.muted
                        font.pixelSize: 12
                        wrapMode: Text.Wrap
                    }
                }
                SegmentedControl {
                    color: win.color
                    options: [[true, qsTr("World map")], [false, qsTr("Connections")]]
                    current: root.worldView
                    onChosen: (value) => root.worldView = value
                }
            }

            PeerMapPanel {
                Layout.fillWidth: true
                visible: root.worldView
                countries: swarm.countries
            }

            ColumnLayout {
                Layout.fillWidth: true
                spacing: 8
                visible: !root.worldView

                Label {
                    horizontalAlignment: Text.AlignLeft
                    Layout.fillWidth: true
                    text: [qsTr("Download") + " " + fmt.speed(root.info.downloadSpeed || 0),
                           qsTr("Upload") + " " + fmt.speed(root.info.uploadSpeed || 0),
                           root.transportsText].filter(t => t !== "").join(" · ")
                    color: win.textColor
                    font.pixelSize: 13
                    font.features: { "tnum": 1 }
                    wrapMode: Text.Wrap
                }
                Label {
                    Layout.fillWidth: true
                    Layout.topMargin: 8
                    Layout.bottomMargin: 8
                    visible: !root.connected
                    horizontalAlignment: Text.AlignHCenter
                    text: root.connectionsStatus === qsTr("Finding connections…")
                          ? qsTr("Searching for swarm connections…")
                          : qsTr("No peers connected yet")
                    color: win.muted
                    font.pixelSize: 14
                    wrapMode: Text.Wrap
                }

                ListView {
                    id: peerList
                    Layout.fillWidth: true
                    Layout.preferredHeight: 56 * Math.min(root.shownPeers, root.connectionsPeerCount)
                    visible: root.connected
                    interactive: false
                    clip: true
                    model: root.worldView ? null : swarm.peers
                    delegate: Item {
                        id: peer
                        width: peerList.width
                        height: 56
                        readonly property bool busy: model.activity === "receiving" || model.activity === "sending"
                        Rectangle { width: parent.width; height: 1; color: win.line }
                        RowLayout {
                            anchors.fill: parent
                            spacing: 12
                            ColumnLayout {
                                Layout.fillWidth: true
                                spacing: 4
                                Label {
                                    horizontalAlignment: Text.AlignLeft
                                    Layout.fillWidth: true
                                    text: model.client
                                    color: win.textColor
                                    font.pixelSize: 14
                                    elide: Text.ElideRight
                                }
                                Label {
                                    horizontalAlignment: Text.AlignLeft
                                    Layout.fillWidth: true
                                    text: [(model.country || "").toUpperCase(), model.displayAddress, model.transport,
                                           model.holePunched ? qsTr("Hole-punched") : ""].filter(t => t !== "").join(" · ")
                                    color: win.muted
                                    font.pixelSize: 12
                                    elide: Text.ElideRight
                                }
                            }
                            ColumnLayout {
                                spacing: 4
                                Label {
                                    Layout.alignment: Qt.AlignRight
                                    text: root.activityLabel(model.activity)
                                    color: peer.busy ? win.textColor : win.muted
                                    font.pixelSize: 12
                                }
                                Label {
                                    Layout.alignment: Qt.AlignRight
                                    text: qsTr("%1 in · %2 out").arg(fmt.bytes(model.downloaded)).arg(fmt.bytes(model.uploaded))
                                    color: win.muted
                                    font.pixelSize: 12
                                    font.features: { "tnum": 1 }
                                }
                            }
                        }
                    }
                }
            }

            IconTextButton {
                iconName: "peers"
                text: qsTr("See all peers")
                fill: win.surfaceHigh
                onClicked: root.openPeers()
            }
        }
    }
}
