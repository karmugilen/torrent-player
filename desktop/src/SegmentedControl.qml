import QtQuick
import QtQuick.Controls

// A few choices side by side, one of them on.
Rectangle {
    id: control
    // [[value, label], ...]
    property var options: []
    property var current
    signal chosen(var value)

    implicitWidth: row.implicitWidth + 8
    implicitHeight: 40
    radius: win.radius
    color: win.surface

    Row {
        id: row
        anchors.centerIn: parent
        Repeater {
            model: control.options
            delegate: AbstractButton {
                id: option
                readonly property bool on: control.current === modelData[0]
                height: 32
                leftPadding: 12
                rightPadding: 12
                text: modelData[1]
                checkable: false
                Accessible.role: Accessible.RadioButton
                Accessible.name: text
                Accessible.checkable: true
                Accessible.checked: on
                onClicked: control.chosen(modelData[0])
                contentItem: Label {
                    text: option.text
                    font.pixelSize: 13
                    font.weight: option.on ? Font.DemiBold : Font.Normal
                    color: option.on ? theme.accent : option.hovered ? win.textColor : win.muted
                    verticalAlignment: Text.AlignVCenter
                }
                background: Rectangle {
                    radius: Math.max(0, win.radius - 4)
                    color: option.on ? Qt.alpha(theme.accent, 0.14) : option.hovered ? win.surfaceHigh : "transparent"
                    border.width: option.visualFocus ? 2 : 0
                    border.color: theme.accent
                }
            }
        }
    }
}
