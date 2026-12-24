import QtQuick
import QtQuick.Controls

// A switch whose whole row toggles it on click; the switch takes Tab focus.
SettingsRow {
    id: sw
    property bool checked
    signal toggled(bool value)
    clickable: true
    onClicked: sw.toggled(!sw.checked)
    Switch {
        id: control
        checked: sw.checked
        padding: 0
        Accessible.name: sw.title
        Accessible.description: sw.supporting
        // The setting decides: put the switch back in line with it after a click.
        onToggled: { const v = checked; checked = Qt.binding(() => sw.checked); sw.toggled(v) }
        SettingsFocusRing { target: control }
    }
}
