import QtQuick
import QtQuick.Controls
import QtQuick.Controls.Material

// A quiet page action: an icon and its name on a soft panel.
Button {
    id: button
    property string iconName
    // Longer explanation for the tooltip; none when empty.
    property string tip
    property color foreground: win.textColor
    property color fill: win.surface
    topInset: 0
    bottomInset: 0
    implicitHeight: 40
    leftPadding: 12
    rightPadding: 16
    topPadding: 0
    bottomPadding: 0
    spacing: 8
    font.pixelSize: 14
    contentItem: Item {
        implicitWidth: label.implicitWidth + 20 + button.spacing
        implicitHeight: 20
        opacity: button.enabled ? 1 : 0.4
        AppIcon {
            id: icon
            anchors { left: parent.left; verticalCenter: parent.verticalCenter }
            name: button.iconName
            size: 20
            width: 20; height: 20
            color: button.foreground
        }
        Label {
            id: label
            anchors { left: icon.right; leftMargin: button.spacing; right: parent.right; verticalCenter: parent.verticalCenter }
            text: button.text
            font: button.font
            color: button.foreground
            elide: Text.ElideRight
        }
    }
    background: Rectangle {
        radius: win.radius
        color: button.down ? win.line : button.hovered ? win.surfaceHigh : button.fill
        border.width: button.visualFocus ? 2 : 0
        border.color: theme.accent
    }
    ToolTip.text: tip
    ToolTip.visible: hovered && tip !== ""
    ToolTip.delay: 600
}
