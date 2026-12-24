import QtQuick
import QtQuick.Controls
import QtQuick.Layouts

// One choice from a short list, as buttons: beside the title when they fit, else under it.
SettingsRow {
    id: choice
    property var options: []
    property var selected
    property var labelFor: (v) => String(v)
    signal picked(var value)

    readonly property real optionsWidth: {
        let sum = 0
        for (let i = 0; i < repeater.count; ++i) {
            const item = repeater.itemAt(i)
            if (item)
                sum += item.implicitWidth + (i > 0 ? flow.spacing : 0)
        }
        return Math.ceil(sum)
    }
    stacked: optionsWidth > (width - 2 * sidePadding) * 0.55

    Flow {
        id: flow
        Layout.fillWidth: true
        Layout.preferredWidth: choice.optionsWidth
        spacing: 4
        Repeater {
            id: repeater
            model: choice.options
            delegate: AbstractButton {
                id: option
                required property var modelData
                checkable: true
                checked: modelData === choice.selected
                text: choice.labelFor(modelData)
                implicitWidth: Math.max(44, label.implicitWidth + 24)
                implicitHeight: 32
                hoverEnabled: true
                focusPolicy: Qt.StrongFocus
                Accessible.name: text
                Accessible.description: choice.title
                Accessible.role: Accessible.RadioButton
                onClicked: {
                    // The selection follows the setting, not the click.
                    checked = Qt.binding(() => modelData === choice.selected)
                    choice.picked(modelData)
                }
                HoverHandler { cursorShape: Qt.PointingHandCursor }
                contentItem: Label {
                    id: label
                    text: option.text
                    color: option.checked ? theme.accentForeground : win.textColor
                    font.pixelSize: 13
                    font.weight: option.checked ? Font.DemiBold : Font.Normal
                    horizontalAlignment: Text.AlignHCenter
                    verticalAlignment: Text.AlignVCenter
                }
                background: Rectangle {
                    radius: win.smallRadius
                    color: option.checked ? (option.hovered ? Qt.lighter(theme.accent, 1.08) : theme.accent)
                                          : option.hovered ? Qt.lighter(win.surfaceHigh, 1.35) : win.surfaceHigh
                    Behavior on color { enabled: !settings.reducedEffects; ColorAnimation { duration: 120 } }
                }
                SettingsFocusRing { target: option }
            }
        }
    }
}
