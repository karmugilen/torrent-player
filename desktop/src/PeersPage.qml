import QtQuick
import QtQuick.Controls
import QtQuick.Controls.Material
import QtQuick.Layouts
import Webtor 1.0

Page {
    id: page
    property string torrentKey
    readonly property var info: library.revision >= 0 ? library.details(torrentKey) : ({})
    // Prefer details.engineId when present; otherwise Connections resolves via
    // library.entry(key).id (engine ids are UUIDs), then the info-hash key.
    readonly property string engineId: (info && info.engineId) ? info.engineId : ""
    readonly property string pageTitle: info.name ? qsTr("Peers · %1").arg(info.name) : qsTr("Peers")
    // Narrow windows drop the less useful columns; a huge one keeps content readable.
    readonly property int bodyWidth: Math.min(width - 2 * win.pageMargin, 1280)
    readonly property bool showFlags: bodyWidth >= 640
    readonly property bool showAddress: bodyWidth >= 520
    readonly property bool showHave: bodyWidth >= 400
    readonly property int countryWidth: bodyWidth >= 900 ? 160 : 72
    readonly property int addressWidth: bodyWidth < 700 ? 130 : 200
    readonly property int rowHeight: 40
    // Full country names where there is room for them.
    readonly property var countryNames: {
        const names = {}
        if (bodyWidth >= 900)
            for (const c of swarm.countries) names[c.code] = c.name
        return names
    }
    // A child binding like `engine: engine` finds the child's own empty property.
    readonly property var ctxEngine: engine
    readonly property var ctxLibrary: library
    background: Rectangle { color: "#0e0e10" }

    TorrentConnections {
        id: swarm
        engine: page.ctxEngine
        library: page.ctxLibrary
        torrentKey: page.torrentKey
        engineId: page.engineId
        active: page.StackView.status === StackView.Active && page.visible
    }

    readonly property bool scrollKeys: page.StackView.status === StackView.Active && !win.dialogOpen
    Shortcut { sequence: "Down"; context: Qt.ApplicationShortcut; enabled: page.scrollKeys; onActivated: peersScroller.scrollBy(3 * peersScroller.lineHeight, true) }
    Shortcut { sequence: "Up"; context: Qt.ApplicationShortcut; enabled: page.scrollKeys; onActivated: peersScroller.scrollBy(-3 * peersScroller.lineHeight, true) }
    Shortcut { sequence: "PgDown"; context: Qt.ApplicationShortcut; enabled: page.scrollKeys; onActivated: peersScroller.scrollPage(1) }
    Shortcut { sequence: "PgUp"; context: Qt.ApplicationShortcut; enabled: page.scrollKeys; onActivated: peersScroller.scrollPage(-1) }
    Shortcut { sequence: "Home"; context: Qt.ApplicationShortcut; enabled: page.scrollKeys; onActivated: peersScroller.scrollToTop() }
    Shortcut { sequence: "End"; context: Qt.ApplicationShortcut; enabled: page.scrollKeys; onActivated: peersScroller.scrollToEnd() }

    ColumnLayout {
        anchors.fill: parent
        spacing: 0

        RowLayout {
            Layout.fillWidth: true
            Layout.margins: win.compact ? 8 : 16
            Layout.bottomMargin: 8
            spacing: 8
            IconToolButton {
                iconName: "back"
                tip: qsTr("Back")
                onClicked: page.StackView.view.pop()
            }
            ColumnLayout {
                Layout.fillWidth: true
                spacing: 2
                Label {
                    horizontalAlignment: Text.AlignLeft
                    Layout.fillWidth: true
                    text: page.pageTitle
                    elide: Text.ElideMiddle
                    font.pixelSize: win.compact ? 18 : 22
                    font.weight: Font.DemiBold
                    color: win.textColor
                }
                Label {
                    horizontalAlignment: Text.AlignLeft
                    Layout.fillWidth: true
                    text: swarm.peerCount > 0 ? qsTr("%n peers", "", swarm.peerCount) : swarm.status
                    color: win.muted
                    font.pixelSize: 12
                    elide: Text.ElideRight
                }
            }
        }

        Flickable {
            id: flick
            Layout.fillWidth: true
            Layout.fillHeight: true
            contentWidth: width
            contentHeight: body.implicitHeight + win.pageMargin
            clip: true
            boundsBehavior: Flickable.StopAtBounds
            ScrollBar.vertical: ScrollBar {}
            WheelScroll {
                id: peersScroller
                flickable: flick
                lineHeight: page.rowHeight
            }

            ColumnLayout {
                id: body
                x: Math.round((flick.width - width) / 2)
                y: 8
                width: page.bodyWidth
                spacing: 16

                Rectangle {
                    Layout.fillWidth: true
                    radius: win.radius
                    color: win.surface
                    implicitHeight: mapPanel.implicitHeight + 2 * mapPanel.anchors.margins
                    PeerMapPanel {
                        id: mapPanel
                        anchors { left: parent.left; right: parent.right; top: parent.top; margins: win.compact ? 12 : 16 }
                        countries: swarm.countries
                        // Leaves the first connections in view under the map.
                        maxMapHeight: Math.max(140, Math.round(flick.height * 0.55))
                    }
                }

                Rectangle {
                    Layout.fillWidth: true
                    radius: win.radius
                    color: win.surface
                    implicitHeight: table.implicitHeight + 16

                    ColumnLayout {
                        id: table
                        anchors { left: parent.left; right: parent.right; top: parent.top; topMargin: 8; leftMargin: win.compact ? 12 : 16; rightMargin: win.compact ? 12 : 16 }
                        spacing: 0

                        RowLayout {
                            Layout.fillWidth: true
                            spacing: 12
                            Repeater {
                                model: [
                                    { role: "country", label: qsTr("Country"), width: page.countryWidth },
                                    { role: "client", label: qsTr("Client"), width: 0, fill: true },
                                    { role: "transport", label: qsTr("Connection"), width: 120, shown: page.showFlags },
                                    { role: "displayAddress", label: qsTr("Address"), width: page.addressWidth, shown: page.showAddress },
                                    { role: "progress", label: qsTr("Have"), width: 56, shown: page.showHave, number: true },
                                    { role: "downloadRate", label: qsTr("Down"), width: 80, number: true }
                                ]
                                delegate: AbstractButton {
                                    id: heading
                                    readonly property bool sorted: swarm.sortRole === modelData.role
                                    visible: modelData.shown !== false
                                    Layout.preferredWidth: modelData.width || 0
                                    Layout.fillWidth: !!modelData.fill
                                    Layout.preferredHeight: 36
                                    Accessible.name: modelData.label
                                    onClicked: swarm.toggleSort(modelData.role)
                                    contentItem: Item {
                                        Row {
                                            height: parent.height
                                            anchors.right: modelData.number ? parent.right : undefined
                                            anchors.left: modelData.number ? undefined : parent.left
                                            Label {
                                                anchors.verticalCenter: parent.verticalCenter
                                                width: Math.min(implicitWidth, heading.width - (heading.sorted ? 16 : 0))
                                                text: modelData.label
                                                color: heading.sorted || heading.hovered ? win.textColor : win.muted
                                                font.pixelSize: 12
                                                font.weight: Font.DemiBold
                                                elide: Text.ElideRight
                                            }
                                            AppIcon {
                                                anchors.verticalCenter: parent.verticalCenter
                                                visible: heading.sorted
                                                name: "expandMore"
                                                size: 16
                                                width: 16; height: 16
                                                color: win.textColor
                                                rotation: swarm.sortAscending ? 180 : 0
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        ListView {
                            id: peerList
                            Layout.fillWidth: true
                            // From the count, so the page keeps its height (and its place) while the list refreshes.
                            Layout.preferredHeight: swarm.peerCount * page.rowHeight
                            interactive: false
                            clip: true
                            model: swarm.peers
                            delegate: Item {
                                id: peerRow
                                width: peerList.width
                                height: page.rowHeight
                                Rectangle { width: parent.width; height: 1; color: win.line }
                                RowLayout {
                                    anchors.fill: parent
                                    spacing: 12
                                    Label {
                                        horizontalAlignment: Text.AlignLeft
                                        Layout.preferredWidth: page.countryWidth
                                        text: page.countryNames[model.country] || model.country || "—"
                                        color: win.muted
                                        font.pixelSize: 13
                                        elide: Text.ElideRight
                                    }
                                    Label {
                                        horizontalAlignment: Text.AlignLeft
                                        Layout.fillWidth: true
                                        Layout.preferredWidth: 0
                                        text: model.client
                                        color: win.textColor
                                        font.pixelSize: 14
                                        elide: Text.ElideRight
                                    }
                                    Label {
                                        horizontalAlignment: Text.AlignLeft
                                        visible: page.showFlags
                                        Layout.preferredWidth: 120
                                        text: model.holePunched ? qsTr("%1, hole-punched").arg(model.transport) : model.transport
                                        color: win.muted
                                        font.pixelSize: 13
                                        elide: Text.ElideRight
                                    }
                                    Label {
                                        horizontalAlignment: Text.AlignLeft
                                        visible: page.showAddress
                                        Layout.preferredWidth: page.addressWidth
                                        text: model.displayAddress
                                        color: win.muted
                                        font.pixelSize: 13
                                        font.features: { "tnum": 1 }
                                        elide: Text.ElideMiddle
                                    }
                                    Label {
                                        visible: page.showHave
                                        Layout.preferredWidth: 56
                                        horizontalAlignment: Text.AlignRight
                                        text: model.progress >= 0 ? fmt.percent(model.progress) : "—"
                                        color: win.muted
                                        font.pixelSize: 13
                                        font.features: { "tnum": 1 }
                                        elide: Text.ElideRight
                                    }
                                    Label {
                                        Layout.preferredWidth: 80
                                        horizontalAlignment: Text.AlignRight
                                        text: model.downloadRate >= 0 ? fmt.speed(model.downloadRate) : "—"
                                        color: model.downloadRate > 0 ? win.textColor : win.muted
                                        font.pixelSize: 13
                                        font.features: { "tnum": 1 }
                                        elide: Text.ElideRight
                                    }
                                }
                            }
                        }

                        Label {
                            Layout.fillWidth: true
                            Layout.margins: 24
                            visible: swarm.peerCount === 0
                            horizontalAlignment: Text.AlignHCenter
                            wrapMode: Text.Wrap
                            text: swarm.status
                            color: win.muted
                            font.pixelSize: 14
                        }
                    }
                }
            }
        }
    }
}
