import QtQuick
import QtQuick.Controls
import QtQuick.Layouts

// One row of a settings card: a title, a description, and an optional control. The
// control sits beside the text, or under it with stacked: true. With clickable: true the
// row reacts to clicks; with link: true it is also a button for the keyboard (Tab, Enter).
Item {
    id: row
    property string title
    property string supporting
    property color supportingColor: win.muted
    property color titleColor: win.textColor
    property bool stacked: false
    property bool clickable: link
    property bool link: false
    // Shows the "opens in the browser" mark.
    property bool external: false
    readonly property int sidePadding: win.compact ? 12 : 16
    default property alias control: slot.data
    signal clicked()

    implicitWidth: 320
    implicitHeight: Math.max(56, grid.implicitHeight + 24)
    opacity: enabled ? 1 : 0.5
    activeFocusOnTab: link
    Accessible.role: link ? (external ? Accessible.Link : Accessible.Button) : Accessible.StaticText
    Accessible.name: title
    Accessible.description: supporting
    Accessible.onPressAction: if (link) row.clicked()
    Keys.onPressed: (event) => {
        if (link && (event.key === Qt.Key_Return || event.key === Qt.Key_Enter || event.key === Qt.Key_Space)) {
            row.clicked()
            event.accepted = true
        }
    }

    Rectangle {
        anchors.fill: parent
        anchors.margins: 4
        radius: Math.max(0, win.radius - 4)
        visible: row.clickable
        color: rowMouse.containsMouse ? win.surfaceHigh : "transparent"
        border.width: row.activeFocus ? 2 : 0
        border.color: theme.accent
        Behavior on color { enabled: !settings.reducedEffects; ColorAnimation { duration: 120 } }
    }
    MouseArea {
        id: rowMouse
        anchors.fill: parent
        enabled: row.clickable
        hoverEnabled: true
        cursorShape: row.clickable ? Qt.PointingHandCursor : Qt.ArrowCursor
        onClicked: row.clicked()
    }
    GridLayout {
        id: grid
        anchors { left: parent.left; right: parent.right; verticalCenter: parent.verticalCenter
                  leftMargin: row.sidePadding; rightMargin: row.sidePadding }
        columns: row.stacked ? 1 : 3
        columnSpacing: 16
        rowSpacing: 8
        ColumnLayout {
            Layout.fillWidth: true
            spacing: 4
            Label {
                Layout.fillWidth: true
                text: row.title
                color: row.titleColor
                font.pixelSize: 14
                wrapMode: Text.Wrap
            }
            Label {
                Layout.fillWidth: true
                visible: text !== ""
                text: row.supporting
                color: row.supportingColor
                font.pixelSize: 12
                wrapMode: Text.WrapAtWordBoundaryOrAnywhere
            }
        }
        RowLayout {
            id: slot
            visible: children.length > 0
            spacing: 8
            Layout.fillWidth: row.stacked
            Layout.alignment: Qt.AlignVCenter
        }
        AppIcon {
            visible: row.external
            name: "external"
            size: 18
            Layout.preferredWidth: 18
            Layout.preferredHeight: 18
            color: win.muted
        }
    }
}
