import QtQuick
import QtQuick.Controls

// One row of the sidebar; only the icon when `expanded` is false.
AbstractButton {
    id: item
    property string iconName
    property int count: -1      // shown on the right; -1 for none
    property bool selected: false
    property bool expanded: true
    property bool alert: false  // the count (or a dot on the icon) in the danger colour
    implicitHeight: 40
    implicitWidth: 40
    focusPolicy: Qt.TabFocus
    HoverHandler { cursorShape: Qt.PointingHandCursor }
    // Space and Enter press this row, not the library's current card.
    Keys.onShortcutOverride: (event) => {
        event.accepted = event.key === Qt.Key_Space || event.key === Qt.Key_Return || event.key === Qt.Key_Enter
    }
    Keys.onReturnPressed: click()
    Keys.onEnterPressed: click()

    background: Rectangle {
        radius: win.radius
        color: item.selected || item.hovered || item.down ? win.surfaceHigh : "transparent"
        border.width: item.visualFocus ? 2 : 0
        border.color: theme.accent
        Behavior on color { enabled: !settings.reducedEffects; ColorAnimation { duration: 120 } }
    }
    contentItem: Item {
        AppIcon {
            id: icon
            x: !item.expanded ? (parent.width - width) / 2 : item.mirrored ? parent.width - width - 12 : 12
            anchors.verticalCenter: parent.verticalCenter
            name: item.iconName
            size: 20
            width: size
            height: size
            color: item.selected ? theme.accent : win.muted
            Rectangle {
                visible: !item.expanded && item.alert
                x: 14
                y: -2
                width: 8
                height: 8
                radius: 4
                color: win.danger
            }
        }
        Label {
            anchors { left: parent.left; right: countLabel.left; leftMargin: 44; rightMargin: 8; verticalCenter: parent.verticalCenter }
            visible: item.expanded
            text: item.text
            horizontalAlignment: Text.AlignLeft
            elide: Text.ElideRight
            font.pixelSize: 14
            font.weight: item.selected ? Font.DemiBold : Font.Normal
            color: win.textColor
        }
        Label {
            id: countLabel
            anchors { right: parent.right; rightMargin: 12; verticalCenter: parent.verticalCenter }
            visible: item.expanded && item.count >= 0
            text: item.count
            font.pixelSize: 12
            color: item.alert ? win.danger : win.muted
        }
    }
    Accessible.name: item.count >= 0 ? item.text + " " + item.count : item.text
    ToolTip.text: Accessible.name
    ToolTip.visible: hovered && !expanded
    ToolTip.delay: 500
}
