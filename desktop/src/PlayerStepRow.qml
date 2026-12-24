import QtQuick
import QtQuick.Controls
import QtQuick.Layouts

// "Delay  −  0 s  +": used in the subtitle panel and the right-click menu, and stays open
// while you adjust. Double-click the value to reset it.
Item {
    id: row
    property string label
    property string value
    property string downTip
    property string upTip
    signal down()
    signal up()
    signal reset()
    implicitWidth: 300
    implicitHeight: 40
    width: ListView.view ? ListView.view.width : implicitWidth
    RowLayout {
        anchors { fill: parent; leftMargin: 16; rightMargin: 8 }
        spacing: 0
        Label {
            Layout.fillWidth: true
            text: row.label
            color: win.textColor
            font.pixelSize: 14
            elide: Text.ElideRight
        }
        PlayerButton { implicitHeight: 32; iconName: "remove"; iconSize: 18; tint: win.textColor; tip: row.downTip; onClicked: row.down() }
        Label {
            Layout.preferredWidth: 60
            horizontalAlignment: Text.AlignHCenter
            text: row.value
            color: win.textColor
            font.pixelSize: 14
            font.features: { "tnum": 1 }
            MouseArea { anchors.fill: parent; onDoubleClicked: row.reset() }
            ToolTip.text: qsTr("Double-click to reset")
            ToolTip.visible: resetHover.hovered
            ToolTip.delay: 800
            HoverHandler { id: resetHover }
        }
        PlayerButton { implicitHeight: 32; iconName: "add"; iconSize: 18; tint: win.textColor; tip: row.upTip; onClicked: row.up() }
    }
}
