import QtQuick
import QtQuick.Controls
import QtQuick.Controls.Material
import QtQuick.Layouts

AppDialog {
    id: dialog
    property string key
    property string name
    title: qsTr("Remove this download?")

    function ask(torrentKey) {
        key = torrentKey
        name = library.details(torrentKey).name || ""
        open()
        Qt.callLater(function() { cancelBtn.forceActiveFocus() })
    }

    onRejected: close()

    // Scrolls when the window is too short for it.
    contentItem: Flickable {
        id: deleteFlick
        implicitHeight: deleteText.implicitHeight
        contentWidth: width
        contentHeight: deleteText.implicitHeight
        clip: true
        boundsBehavior: Flickable.StopAtBounds
        ScrollBar.vertical: ScrollBar {}
        WheelScroll {
            flickable: deleteFlick
            lineHeight: 40
        }
        ColumnLayout {
            id: deleteText
            width: deleteFlick.width
            spacing: 12
            Label {
                Layout.fillWidth: true
                text: "“" + (dialog.name.length > 80 ? dialog.name.slice(0, 80) + "…" : dialog.name) + "”"
                color: win.textColor
                wrapMode: Text.Wrap
            }
            Label {
                Layout.fillWidth: true
                wrapMode: Text.Wrap
                color: win.muted
                text: qsTr("Permanently erase the downloaded files from your computer, or remove from the library while keeping files?")
            }
        }
    }

    footer: Item {
        implicitHeight: buttons.implicitHeight + 16
        // Right-aligned, wrapping from the right on a narrow window.
        Flow {
            id: buttons
            anchors { left: parent.left; right: parent.right; top: parent.top; leftMargin: 16; rightMargin: 16 }
            layoutDirection: Qt.RightToLeft
            spacing: 4
            Button {
                text: qsTr("Delete files")
                flat: true
                Material.foreground: win.danger
                onClicked: { library.remove(dialog.key, true); dialog.close(); dialog.done() }
            }
            Button {
                text: qsTr("Keep files")
                flat: true
                onClicked: { library.remove(dialog.key, false); dialog.close(); dialog.done() }
            }
            Button {
                id: cancelBtn
                text: qsTr("Cancel")
                flat: true
                focus: true
                onClicked: dialog.reject()
                Keys.onReturnPressed: dialog.reject()
                Keys.onEnterPressed: dialog.reject()
                Keys.onEscapePressed: dialog.reject()
            }
        }
    }

    // After removing from the torrent page, go back to the library.
    function done() { win.goHome() }
}
