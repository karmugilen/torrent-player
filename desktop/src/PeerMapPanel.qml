import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import Webtor 1.0

// Where the peers are: the world map, the busiest countries beside it when there is
// room, and the line about the data. Used by the swarm card and the Peers page.
Item {
    id: panel
    property var countries: []
    // Tallest the map may be.
    property int maxMapHeight: 420
    readonly property bool roomy: width >= 860
    readonly property int listWidth: roomy ? 240 : 0
    // Height follows width (2:1, the projection), so the map is never stretched.
    readonly property int mapWidth: Math.max(160, Math.min(width - (roomy ? listWidth + 24 : 0), maxMapHeight * 2))
    // Plain item outside, so the map's size never comes back into the layout that sets it.
    implicitHeight: column.implicitHeight

    ColumnLayout {
        id: column
        width: parent.width
        spacing: 12

        RowLayout {
            Layout.fillWidth: true
            spacing: 24
            WorldMap {
                id: map
                Layout.alignment: Qt.AlignHCenter
                Layout.preferredWidth: panel.mapWidth
                Layout.maximumWidth: panel.mapWidth
                Layout.preferredHeight: Math.round(panel.mapWidth / 2)
                // Keep the painted item from reporting a huge implicit width upward.
                implicitWidth: panel.mapWidth
                implicitHeight: Math.round(panel.mapWidth / 2)
                countries: panel.countries
                accent: theme.accent
                land: "#2a2a2f"
                background: win.surface
                grid: win.surfaceHigh
                Accessible.role: Accessible.Graphic
                Accessible.name: summary
            }
            // The same numbers as the dots, by name.
            Column {
                id: list
                visible: panel.roomy
                Layout.fillWidth: true
                Layout.alignment: Qt.AlignTop
                Repeater {
                    // A count model, so the rows stay in place through the once-a-second refresh.
                    model: panel.roomy ? Math.min((panel.countries || []).length, Math.floor(map.height / 36)) : 0
                    delegate: ItemDelegate {
                        id: countryRow
                        readonly property var country: panel.countries[index] || ({})
                        readonly property bool on: map.selectedCode === country.code
                        width: list.width
                        height: 36
                        topInset: 0
                        bottomInset: 0
                        leftPadding: 12
                        rightPadding: 12
                        Accessible.name: (country.name || country.code || "") + " " + (country.count || 0)
                        onClicked: map.selectedCode = on ? "" : country.code
                        background: Rectangle {
                            radius: win.smallRadius
                            color: countryRow.on ? Qt.alpha(theme.accent, 0.14) : countryRow.hovered ? win.surfaceHigh : "transparent"
                        }
                        contentItem: RowLayout {
                            spacing: 8
                            Label {
                                horizontalAlignment: Text.AlignLeft
                                Layout.fillWidth: true
                                text: countryRow.country.name || countryRow.country.code || ""
                                color: win.textColor
                                font.pixelSize: 13
                                elide: Text.ElideRight
                            }
                            Label {
                                text: countryRow.country.count || 0
                                color: win.muted
                                font.pixelSize: 13
                                font.features: { "tnum": 1 }
                            }
                        }
                    }
                }
            }
        }
        Label {
            horizontalAlignment: Text.AlignLeft
            Layout.fillWidth: true
            text: map.summary
            color: win.textColor
            font.pixelSize: 13
            wrapMode: Text.Wrap
        }
        Label {
            horizontalAlignment: Text.AlignLeft
            Layout.fillWidth: true
            Layout.topMargin: -8
            text: qsTr("Country estimates · tap a marker") + " · " + qsTr("IP Geolocation by DB-IP · offline data, Oct 2026")
            color: win.muted
            font.pixelSize: 12
            wrapMode: Text.Wrap
        }
    }
}
