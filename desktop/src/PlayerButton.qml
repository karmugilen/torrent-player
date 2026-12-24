import QtQuick
import QtQuick.Controls

// A button of the player's controls: an icon, or a short `label` such as "1.5×". It never
// takes the keyboard, so Space and the arrows keep driving the video.
ToolButton {
    id: button
    property string iconName
    property string label
    property string tip
    property real iconSize: 24
    property bool active: false     // its panel is open
    property bool marked: false     // a small accent dot: this is on
    property color tint: "white"    // the controls sit on the picture, not on the app's surfaces
    focusPolicy: Qt.NoFocus
    padding: 0
    implicitHeight: 40
    implicitWidth: label !== "" ? Math.max(40, text_.implicitWidth + 16) : implicitHeight
    background: Rectangle {
        radius: win.radius
        color: Qt.rgba(1, 1, 1, button.down ? 0.24 : button.hovered || button.active ? 0.14 : 0)
        Behavior on color { enabled: !settings.reducedEffects; ColorAnimation { duration: 120 } }
    }
    contentItem: Item {
        opacity: button.enabled ? 1 : 0.35
        AppIcon {
            anchors.centerIn: parent
            visible: button.label === ""
            name: button.iconName
            size: button.iconSize
            width: size     // a Shape's implicit size is its path's, which is off centre
            height: size
            color: button.tint
        }
        Label {
            id: text_
            anchors.centerIn: parent
            visible: button.label !== ""
            text: button.label
            color: button.tint
            font.pixelSize: 14
            font.weight: Font.DemiBold
            font.features: { "tnum": 1 }
        }
        Rectangle {
            anchors { horizontalCenter: parent.horizontalCenter; bottom: parent.bottom; bottomMargin: 3 }
            visible: button.marked
            width: 12
            height: 2
            radius: 1
            color: theme.accent
        }
    }
    ToolTip.text: tip
    ToolTip.visible: hovered && !active && tip !== ""
    ToolTip.delay: 600
    Accessible.name: tip
}
