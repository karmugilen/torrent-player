import QtQuick
import QtQuick.Controls
import QtQuick.Controls.Material
import QtQuick.Layouts

// Videos started and not finished, newest first; a click plays from the saved place.
FocusScope {
    id: section
    signal leave() // Down: on to the grid
    Keys.onDownPressed: leave()
    property var items: []
    property int cardWidth: 224
    readonly property int pictureHeight: Math.round(cardWidth * 9 / 16)
    // The gap around the cards, so they line up with the grid's.
    property int inset: 8
    implicitHeight: heading.height + 8 + list.height

    FontMetrics { id: nameFont; font.pixelSize: 14; font.weight: Font.Medium }
    FontMetrics { id: smallFont; font.pixelSize: 12 }

    RowLayout {
        id: heading
        anchors { left: parent.left; right: parent.right; leftMargin: section.inset; rightMargin: section.inset }
        height: 32
        spacing: 4
        Label {
            Layout.fillWidth: true
            text: qsTr("Continue watching")
            horizontalAlignment: Text.AlignLeft
            elide: Text.ElideRight
            font.pixelSize: 15
            font.weight: Font.DemiBold
            color: win.textColor
        }
        IconToolButton {
            Layout.preferredWidth: 32
            Layout.preferredHeight: 32
            visible: list.contentWidth > list.width
            enabled: list.currentIndex > 0
            iconName: win.rtl ? "chevron" : "chevronLeft"
            tip: qsTr("Previous")
            focusPolicy: Qt.TabFocus
            onClicked: list.page(-1)
        }
        IconToolButton {
            Layout.preferredWidth: 32
            Layout.preferredHeight: 32
            visible: list.contentWidth > list.width
            enabled: list.currentIndex < list.lastFirst
            iconName: win.rtl ? "chevronLeft" : "chevron"
            tip: qsTr("Next")
            focusPolicy: Qt.TabFocus
            onClicked: list.page(1)
        }
    }

    ListView {
        id: list
        anchors { left: parent.left; right: parent.right; top: heading.bottom; topMargin: 8; leftMargin: section.inset; rightMargin: section.inset }
        height: section.pictureHeight + 12 + nameFont.height + 4 + smallFont.height + 12
        orientation: ListView.Horizontal
        // currentIndex is the first card in view; the buttons move it by a screenful.
        readonly property int perPage: Math.max(1, Math.floor((width + spacing) / (section.cardWidth + spacing)))
        readonly property int lastFirst: Math.max(0, count - perPage)
        function page(step) { currentIndex = Math.max(0, Math.min(lastFirst, currentIndex + step * perPage)) }
        spacing: 16
        // A resized window keeps the first card whole.
        onWidthChanged: Qt.callLater(realign)
        function realign() {
            currentIndex = Math.min(Math.max(0, currentIndex), lastFirst)
            positionViewAtIndex(currentIndex, ListView.Beginning)
        }
        clip: true
        boundsBehavior: Flickable.StopAtBounds
        interactive: contentWidth > width
        highlightRangeMode: ListView.ApplyRange
        preferredHighlightBegin: 0
        preferredHighlightEnd: section.cardWidth
        highlightMoveDuration: settings.reducedEffects ? 0 : 180
        highlightMoveVelocity: -1
        cacheBuffer: 1000
        model: section.items

        delegate: AbstractButton {
            id: card
            required property var modelData
            required property int index
            width: section.cardWidth
            height: list.height
            hoverEnabled: true
            focusPolicy: Qt.TabFocus
            text: modelData.name
            readonly property string leftText: modelData.leftMs >= 0 ? qsTr("%1 left").arg(fmt.eta(modelData.leftMs / 1000))
                                                                 : qsTr("Stopped at %1").arg(fmt.clock(modelData.positionMs))
            onClicked: win.play(modelData.key, modelData.fileIndex)
            onActiveFocusChanged: if (visualFocus && (index < list.currentIndex || index >= list.currentIndex + list.perPage)) list.currentIndex = Math.min(index, list.lastFirst)
            // Space and Enter resume this one, not the library's current card.
            Keys.onShortcutOverride: (event) => {
                event.accepted = event.key === Qt.Key_Space || event.key === Qt.Key_Return || event.key === Qt.Key_Enter
            }
            Keys.onReturnPressed: click()
            Keys.onEnterPressed: click()
            Accessible.name: qsTr("Resume %1").arg(modelData.name) + ", " + leftText
            ToolTip.text: modelData.name + " — " + leftText
            ToolTip.visible: hovered
            ToolTip.delay: 900
            HoverHandler { cursorShape: Qt.PointingHandCursor }
            TapHandler {
                acceptedButtons: Qt.RightButton
                onTapped: menu.popup()
            }
            Menu {
                id: menu
                Material.roundedScale: theme.radius
                MenuItem { text: qsTr("Resume"); onTriggered: card.click() }
                MenuItem { text: qsTr("Details"); onTriggered: win.openTorrent(card.modelData.key) }
            }

            background: Rectangle {
                radius: win.radius
                color: card.hovered ? win.surfaceHigh : win.surface
                Behavior on color { enabled: !settings.reducedEffects; ColorAnimation { duration: 120 } }
            }
            contentItem: Item {
                Poster {
                    id: picture
                    width: parent.width
                    height: section.pictureHeight
                    source: card.modelData.thumbnail
                    name: card.modelData.name
                    showLetter: false // the play button is there
                    Rectangle {
                        anchors.centerIn: parent
                        width: 44
                        height: 44
                        radius: 22
                        color: card.hovered || card.visualFocus ? theme.accent : Qt.rgba(0, 0, 0, 0.6)
                        AppIcon { anchors.centerIn: parent; name: "play"; size: 26; color: card.hovered || card.visualFocus ? theme.accentForeground : "white"; width: size; height: size }
                    }
                    Rectangle {
                        anchors { left: parent.left; right: parent.right; bottom: parent.bottom }
                        height: 4
                        visible: card.modelData.durationMs > 0
                        color: Qt.rgba(0, 0, 0, 0.6)
                        Rectangle {
                            anchors { left: parent.left; top: parent.top; bottom: parent.bottom }
                            width: parent.width * Math.max(0.02, Math.min(1, card.modelData.progress))
                            color: theme.accent
                        }
                    }
                }
                Label {
                    id: nameLabel
                    anchors { left: parent.left; right: parent.right; top: picture.bottom; margins: 12 }
                    text: card.modelData.name
                    horizontalAlignment: Text.AlignLeft
                    elide: Text.ElideRight
                    font.pixelSize: 14
                    font.weight: Font.Medium
                    color: win.textColor
                }
                Label {
                    anchors { left: parent.left; right: parent.right; top: nameLabel.bottom; leftMargin: 12; rightMargin: 12; topMargin: 4 }
                    text: card.leftText
                    horizontalAlignment: Text.AlignLeft
                    elide: Text.ElideRight
                    font.pixelSize: 12
                    color: win.muted
                }
                RoundedFrame {}
                Rectangle {
                    anchors.fill: parent
                    visible: card.visualFocus
                    color: "transparent"
                    radius: win.radius
                    border.width: 2
                    border.color: theme.accent
                }
            }
            padding: 0
        }
    }
}
