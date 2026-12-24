import QtQuick
import QtQuick.Controls
import QtQuick.Controls.Material

// The page's main button. Material writes white on any accent; this picks black or
// white, whichever reads on it.
Button {
    id: button
    highlighted: true
    Material.roundedScale: theme.radius
    contentItem: Label {
        text: button.text
        font: button.font
        color: !button.enabled ? win.muted : button.highlighted ? theme.accentForeground : win.textColor
        horizontalAlignment: Text.AlignHCenter
        verticalAlignment: Text.AlignVCenter
        elide: Text.ElideRight
    }
}
