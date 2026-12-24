import QtQuick

// A keyboard focus ring around target (shown for Tab focus, not mouse clicks).
Rectangle {
    required property Item target
    parent: target
    anchors.fill: parent
    anchors.margins: -2
    radius: win.smallRadius === 0 ? 0 : win.smallRadius + 2
    color: "transparent"
    border.width: 2
    border.color: theme.accent
    visible: target.visualFocus === true
    z: 10
}
