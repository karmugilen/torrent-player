import QtQuick
import QtQuick.Controls
import QtQuick.Controls.Material
import QtQuick.Layouts
import Webtor 1.0

// Inline swarm map card (Android ConnectionMapSection): status, world/list toggle,
// peer map, and a button to open the full Peers page.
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
    readonly property color accentColor: theme.accent
    readonly property int cardPad: 16
    // Cap width so height = width/2 never needs a separate clamp. A wide map with height
    // stuck at 420 broke the 2:1 projection and looked like a stretched/stitched atlas.
    readonly property int mapWidth: Math.max(1, Math.min(840, Math.round(width - cardPad * 2)))
    readonly property int mapHeight: Math.max(120, Math.round(mapWidth / 2))
    property bool worldView: true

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

    property string connectionsStatus: qsTr("Finding connections…")
    property int connectionsPeerCount: 0
    readonly property bool connected: connectionsPeerCount > 0

    function protocolColor(name) {
        if (name === "TCP")
            return root.accentColor
        if (name === "uTP")
            return Qt.lighter(root.accentColor, 1.35)
        if (name === "WebRTC")
            return "#7aa2ff"
        return win.muted
    }

    function activityLabel(activity) {
        if (activity === "receiving")
            return qsTr("Receiving")
        if (activity === "sending")
            return qsTr("Sending")
        return qsTr("Idle")
    }

    Rectangle {
        id: card
        anchors.left: parent.left
        anchors.right: parent.right
        anchors.top: parent.top
        radius: win.radius
        color: win.surface
        border.color: Qt.rgba(root.accentColor.r, root.accentColor.g, root.accentColor.b, 0.18)
        implicitHeight: body.implicitHeight + cardPad * 2

        ColumnLayout {
            id: body
            anchors.left: parent.left
            anchors.right: parent.right
            anchors.top: parent.top
            anchors.margins: cardPad
            spacing: 14

            RowLayout {
                Layout.fillWidth: true
                spacing: 8
                ColumnLayout {
                    Layout.fillWidth: true
                    spacing: 3
                    Label {
                        Layout.fillWidth: true
                        text: qsTr("Swarm map")
                        color: win.textColor
                        font.pixelSize: win.compact ? 15 : 16
                        font.weight: Font.DemiBold
                        elide: Text.ElideRight
                    }
                    Label {
                        Layout.fillWidth: true
                        text: root.connectionsStatus
                        color: win.muted
                        font.pixelSize: 12
                        wrapMode: Text.Wrap
                    }
                }
                Rectangle {
                    radius: win.smallRadius
                    color: root.connected
                           ? Qt.rgba(root.accentColor.r, root.accentColor.g, root.accentColor.b, 0.12)
                           : Qt.rgba(root.accentColor.r, root.accentColor.g, root.accentColor.b, 0.04)
                    implicitWidth: liveLabel.implicitWidth + 16
                    implicitHeight: liveLabel.implicitHeight + 10
                    Label {
                        id: liveLabel
                        anchors.centerIn: parent
                        text: root.connected ? qsTr("LIVE") : qsTr("IDLE")
                        color: root.connected ? root.accentColor : win.muted
                        font.family: "monospace"
                        font.pixelSize: 10
                        font.letterSpacing: 1
                    }
                }
            }

            RowLayout {
                Layout.fillWidth: true
                spacing: 4
                readonly property int tabH: 40

                Rectangle {
                    Layout.fillWidth: true
                    Layout.preferredHeight: parent.tabH
                    radius: win.smallRadius + 2
                    color: "#0e0e10"
                    RowLayout {
                        anchors.fill: parent
                        anchors.margins: 4
                        spacing: 4
                        AbstractButton {
                            Layout.fillWidth: true
                            Layout.fillHeight: true
                            onClicked: root.worldView = true
                            contentItem: Rectangle {
                                radius: win.smallRadius
                                color: root.worldView
                                       ? Qt.rgba(root.accentColor.r, root.accentColor.g, root.accentColor.b, 0.13)
                                       : "transparent"
                                Label {
                                    anchors.centerIn: parent
                                    text: qsTr("World map")
                                    color: root.worldView ? root.accentColor : win.muted
                                    font.pixelSize: 12
                                }
                            }
                        }
                        AbstractButton {
                            Layout.fillWidth: true
                            Layout.fillHeight: true
                            onClicked: root.worldView = false
                            contentItem: Rectangle {
                                radius: win.smallRadius
                                color: !root.worldView
                                       ? Qt.rgba(root.accentColor.r, root.accentColor.g, root.accentColor.b, 0.13)
                                       : "transparent"
                                Label {
                                    anchors.centerIn: parent
                                    text: qsTr("Connections")
                                    color: !root.worldView ? root.accentColor : win.muted
                                    font.pixelSize: 12
                                }
                            }
                        }
                    }
                }
            }

            ColumnLayout {
                Layout.fillWidth: true
                spacing: 8
                visible: root.worldView

                WorldMap {
                    id: map
                    Layout.alignment: Qt.AlignHCenter
                    Layout.preferredWidth: root.mapWidth
                    Layout.maximumWidth: root.mapWidth
                    Layout.preferredHeight: root.mapHeight
                    Layout.maximumHeight: root.mapHeight
                    // Keep the painted item from reporting a huge implicit width upward.
                    implicitWidth: root.mapWidth
                    implicitHeight: root.mapHeight
                    countries: swarm.countries
                    accent: root.accentColor
                    land: "#2a2a2f"
                    background: "#111114"
                    grid: "#3a3a42"
                }
                Label {
                    Layout.fillWidth: true
                    text: map.summary
                    color: win.muted
                    font.pixelSize: 12
                    wrapMode: Text.Wrap
                }
                Label {
                    Layout.fillWidth: true
                    text: qsTr("Country estimates · tap a marker")
                    color: win.muted
                    font.pixelSize: 11
                    wrapMode: Text.Wrap
                }
                Label {
                    Layout.fillWidth: true
                    text: qsTr("IP Geolocation by DB-IP · offline data, Oct 2026")
                    color: root.accentColor
                    font.pixelSize: 11
                    wrapMode: Text.Wrap
                }
            }

            ColumnLayout {
                Layout.fillWidth: true
                spacing: 8
                visible: !root.worldView

                Rectangle {
                    Layout.fillWidth: true
                    radius: win.smallRadius + 2
                    color: win.surfaceHigh
                    border.color: Qt.rgba(root.accentColor.r, root.accentColor.g, root.accentColor.b, 0.35)
                    border.width: 1
                    implicitHeight: deviceCol.implicitHeight + 24
                    ColumnLayout {
                        id: deviceCol
                        anchors.left: parent.left
                        anchors.right: parent.right
                        anchors.top: parent.top
                        anchors.margins: 12
                        spacing: 8
                        Label {
                            Layout.fillWidth: true
                            text: qsTr("This device · %n connected peers", "", root.connectionsPeerCount)
                            color: win.textColor
                            font.pixelSize: 13
                            font.weight: Font.DemiBold
                            elide: Text.ElideRight
                        }
                        RowLayout {
                            Layout.fillWidth: true
                            spacing: 24
                            ColumnLayout {
                                spacing: 1
                                Label {
                                    text: qsTr("Download")
                                    color: win.muted
                                    font.pixelSize: 10
                                    font.family: "monospace"
                                    font.letterSpacing: 1
                                }
                                Label {
                                    text: fmt.speed(root.info.downloadSpeed || 0)
                                    color: root.accentColor
                                    font.pixelSize: 13
                                    font.family: "monospace"
                                    font.weight: Font.Bold
                                }
                            }
                            ColumnLayout {
                                spacing: 1
                                Label {
                                    text: qsTr("Upload")
                                    color: win.muted
                                    font.pixelSize: 10
                                    font.family: "monospace"
                                    font.letterSpacing: 1
                                }
                                Label {
                                    text: fmt.speed(root.info.uploadSpeed || 0)
                                    color: Qt.lighter(root.accentColor, 1.35)
                                    font.pixelSize: 13
                                    font.family: "monospace"
                                    font.weight: Font.Bold
                                }
                            }
                            Item { Layout.fillWidth: true }
                        }
                    }
                }

                Label {
                    Layout.fillWidth: true
                    Layout.topMargin: 4
                    visible: root.connectionsPeerCount === 0
                    horizontalAlignment: Text.AlignHCenter
                    text: root.connectionsStatus === qsTr("Finding connections…")
                          ? qsTr("Searching for swarm connections…")
                          : qsTr("No peers connected yet")
                    color: win.muted
                    font.pixelSize: 12
                    wrapMode: Text.Wrap
                }

                // Inline card keeps a short list; "See all peers" opens the full page.
                Repeater {
                    model: swarm.peers
                    delegate: Rectangle {
                        visible: index < 6
                        height: visible ? implicitHeight : 0
                        Layout.fillWidth: true
                        radius: win.smallRadius + 2
                        color: win.surfaceHigh
                        border.width: 1
                        border.color: {
                            const active = model.activity === "receiving" || model.activity === "sending"
                            const base = root.protocolColor(model.transport)
                            return Qt.rgba(base.r, base.g, base.b, active ? 0.5 : 0.15)
                        }
                        implicitHeight: peerCol.implicitHeight + 20
                        ColumnLayout {
                            id: peerCol
                            anchors.left: parent.left
                            anchors.right: parent.right
                            anchors.top: parent.top
                            anchors.margins: 10
                            spacing: 6
                            RowLayout {
                                Layout.fillWidth: true
                                spacing: 8
                                Label {
                                    visible: !!model.country
                                    text: (model.country || "").toUpperCase()
                                    color: win.muted
                                    font.pixelSize: 11
                                    font.family: "monospace"
                                }
                                Label {
                                    Layout.fillWidth: true
                                    text: model.client
                                    color: win.textColor
                                    font.pixelSize: 13
                                    elide: Text.ElideRight
                                }
                                Rectangle {
                                    visible: model.holePunched
                                    radius: win.smallRadius
                                    color: Qt.rgba(0.48, 0.64, 1.0, 0.12)
                                    implicitWidth: punchedLabel.implicitWidth + 12
                                    implicitHeight: punchedLabel.implicitHeight + 4
                                    Label {
                                        id: punchedLabel
                                        anchors.centerIn: parent
                                        text: qsTr("PUNCHED")
                                        color: "#7aa2ff"
                                        font.family: "monospace"
                                        font.pixelSize: 10
                                        font.letterSpacing: 1
                                    }
                                }
                            }
                            Label {
                                Layout.fillWidth: true
                                text: model.displayAddress
                                color: win.muted
                                font.pixelSize: 12
                                font.family: "monospace"
                                elide: Text.ElideMiddle
                            }
                            RowLayout {
                                Layout.fillWidth: true
                                spacing: 12
                                Label {
                                    Layout.fillWidth: true
                                    text: "↓ " + fmt.bytes(model.downloaded) + "   ↑ " + fmt.bytes(model.uploaded)
                                    color: win.muted
                                    font.pixelSize: 12
                                    elide: Text.ElideRight
                                }
                                Label {
                                    text: root.activityLabel(model.activity)
                                    color: (model.activity === "receiving" || model.activity === "sending")
                                           ? root.protocolColor(model.transport) : win.muted
                                    font.pixelSize: 12
                                }
                            }
                        }
                    }
                }
                Label {
                    Layout.fillWidth: true
                    visible: root.connectionsPeerCount > 6
                    horizontalAlignment: Text.AlignHCenter
                    text: qsTr("+%n more", "", root.connectionsPeerCount - 6)
                    color: root.accentColor
                    font.pixelSize: 12
                }
            }

            Flow {
                Layout.fillWidth: true
                spacing: 16
                visible: root.connected
                Repeater {
                    model: swarm.transports
                    delegate: RowLayout {
                        spacing: 6
                        Rectangle {
                            width: 5
                            height: 5
                            radius: 2
                            color: root.protocolColor(modelData.name)
                        }
                        Label {
                            text: modelData.name
                            color: win.muted
                            font.pixelSize: 11
                        }
                        Label {
                            text: "" + modelData.count
                            color: win.textColor
                            font.pixelSize: 11
                            font.family: "monospace"
                        }
                    }
                }
            }

            AbstractButton {
                Layout.fillWidth: true
                implicitHeight: 40
                onClicked: root.openPeers()
                contentItem: Rectangle {
                    radius: win.smallRadius + 2
                    color: Qt.rgba(root.accentColor.r, root.accentColor.g, root.accentColor.b, 0.10)
                    border.color: Qt.rgba(root.accentColor.r, root.accentColor.g, root.accentColor.b, 0.28)
                    Label {
                        anchors.centerIn: parent
                        text: qsTr("See all peers")
                        color: root.accentColor
                        font.pixelSize: 13
                        font.weight: Font.DemiBold
                    }
                }
            }
        }
    }
}
