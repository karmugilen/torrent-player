import QtQuick
import QtQuick.Controls
import QtQuick.Controls.Material

// The app's dialog look: a panel in the middle, on a dimmed window.
Dialog {
    id: dialog
    property int preferredWidth: 480
    // Narrow: button rows wrap and the rarer buttons go under the main ones.
    readonly property bool narrow: width < 560
    parent: Overlay.overlay
    anchors.centerIn: parent
    width: win.dialogWidth(preferredWidth)
    height: Math.min(implicitHeight, win.height - 32)
    modal: true
    // Material dims a dark app with a light veil.
    Overlay.modal: Rectangle { color: "#a6000000" }
    padding: win.compact ? 16 : 24
    topPadding: 12
    Material.roundedScale: theme.radius
    closePolicy: Popup.CloseOnEscape
    background: Rectangle { color: win.surface; radius: win.radius }
    header: Label {
        padding: win.compact ? 16 : 24
        bottomPadding: 0
        elide: Text.ElideRight
        text: dialog.title
        horizontalAlignment: Text.AlignLeft
        font.pixelSize: win.compact ? 20 : 22
        font.weight: Font.DemiBold
        color: win.textColor
    }
    enter: Transition { NumberAnimation { property: "opacity"; from: 0; to: 1; duration: settings.reducedEffects ? 0 : 140 } }
    exit: Transition { NumberAnimation { property: "opacity"; from: 1; to: 0; duration: settings.reducedEffects ? 0 : 120 } }
}
