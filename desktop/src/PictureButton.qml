import QtQuick
import QtQuick.Controls

// A round icon button that reads on any picture. `main` is the accent one (Play).
AbstractButton {
    id: button
    property string iconName
    property string tip
    property bool main: false
    property real size: 36
    implicitWidth: size
    implicitHeight: size
    focusPolicy: Qt.NoFocus
    HoverHandler { cursorShape: Qt.PointingHandCursor }
    background: Rectangle {
        radius: Math.min(width / 2, button.main || theme.radius > 0 ? width / 2 : 0)
        color: button.main ? (button.hovered ? Qt.lighter(theme.accent, 1.12) : theme.accent)
                           : Qt.rgba(0, 0, 0, button.hovered ? 0.85 : 0.6)
        scale: button.down ? 0.94 : 1
    }
    contentItem: Item {
        AppIcon {
            anchors.centerIn: parent
            name: button.iconName
            size: Math.round(button.size * 0.55)
            width: size
            height: size
            color: button.main ? theme.accentForeground : "white"
        }
    }
    Accessible.name: tip
    ToolTip.text: tip
    ToolTip.visible: hovered && tip !== ""
    ToolTip.delay: 500
}
