import QtQuick
import QtQuick.Controls

// A toolbar button that is only an icon; `tip` is its name for the tooltip and screen readers.
ToolButton {
    id: button
    property string iconName
    property string tip
    property real iconSize: 22
    contentItem: Item {
        implicitWidth: button.iconSize
        implicitHeight: button.iconSize
        AppIcon {
            anchors.centerIn: parent
            name: button.iconName
            size: button.iconSize
            color: win.textColor
            opacity: button.enabled ? 1 : 0.35
        }
    }
    Accessible.name: tip
    ToolTip.text: tip
    ToolTip.visible: hovered && tip !== ""
    ToolTip.delay: 500
}
