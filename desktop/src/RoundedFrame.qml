import QtQuick

// Rounds the corners of what lies under it (Qt Quick's clip is always square): a ring in
// the page's colour whose inner edge is the rounded corner. Put it last in the item.
Rectangle {
    property color pageColor: "#0e0e10"
    property real corner: win.radius
    readonly property real ring: Math.ceil(corner * 0.42) + 1
    anchors.fill: parent
    anchors.margins: -ring
    visible: corner > 0
    color: "transparent"
    radius: corner + ring
    border.width: ring
    border.color: pageColor
}
