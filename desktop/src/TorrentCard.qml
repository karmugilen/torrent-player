import QtQuick
import QtQuick.Controls
import QtQuick.Controls.Material
import QtQuick.Layouts

Item {
    id: card
    property bool current: false
    // The buttons on the picture, without the pointer being over the card.
    property bool showActions: false
    // One line of name and no details, for a short window.
    property bool shortText: false
    // The 16:9 picture's height; 0 means the short-window row layout.
    property int pictureHeight: Math.round((width - 16) * 9 / 16)
    readonly property bool compactRow: pictureHeight <= 0
    readonly property string cardKey: model.key
    readonly property bool actionsShown: hover.hovered || showActions || menu.visible
    readonly property bool done: model.state === "done"
    readonly property bool failed: model.state === "error"
    readonly property string pauseIcon: failed ? "retry" : (model.state === "paused" ? "download" : "pause")
    readonly property string pauseTip: failed ? qsTr("Retry") : (model.state === "paused" ? qsTr("Resume") : qsTr("Pause"))
    signal clicked()

    function pauseOrRetry() {
        if (model.state === "error")
            library.retry(model.key)
        else
            library.togglePause(model.key)
    }
    readonly property string stateIcon: {
        switch (model.state) {
        case "error": return "attention"
        case "done": return "ready"
        case "paused": return "pause"
        case "downloading": return "download"
        default: return "search"
        }
    }
    readonly property color stateColor: failed ? win.danger
        : done || model.state === "downloading" ? theme.accent : win.muted
    // "Downloading · 42%"
    readonly property string stateText: {
        const label = win.stateLabel(model.state)
        return done || failed || model.state === "fetching" || (model.progress <= 0 && model.state !== "downloading") ? label
             : label + " · " + fmt.percent(model.progress)
    }
    // "3.1 MB/s · 4 min · 1.2 GB"
    readonly property string detailText: {
        if (failed)
            return model.error
        const parts = []
        if (model.state === "downloading") {
            parts.push(fmt.speed(model.downloadSpeed))
            if (fmt.eta(model.eta) !== "")
                parts.push(fmt.eta(model.eta))
        } else if (!done && model.state !== "paused") {
            parts.push(qsTr("%n peers", "", model.peers))
        }
        parts.push(fmt.bytes(model.size))
        return parts.join(" · ")
    }

    Rectangle {
        id: body
        anchors.fill: parent
        anchors.margins: card.compactRow ? 4 : 8
        radius: win.radius
        color: hover.hovered || card.current ? win.surfaceHigh : win.surface
        Behavior on color { enabled: !settings.reducedEffects; ColorAnimation { duration: 120 } }
        Accessible.role: Accessible.ListItem
        Accessible.name: model.name + ", " + card.stateText
        ToolTip.delay: 900
        ToolTip.visible: hover.hovered && !overButton && !menu.visible && model.name !== ""
        ToolTip.text: model.name + " — " + win.stateLabel(model.state) + (card.failed ? "\n" + model.error : "")
        readonly property bool overButton: playButton.hovered || pauseButton.hovered || moreButton.hovered
                                           || rowPause.hovered || rowPlay.hovered

        // -------- short window: one row so the name stays visible --------
        RowLayout {
            anchors.fill: parent
            anchors.margins: 6
            anchors.rightMargin: 8
            spacing: 12
            visible: card.compactRow

            Poster {
                Layout.preferredWidth: 72
                Layout.fillHeight: true
                source: card.compactRow ? model.thumbnail : ""
                name: model.name
                decodeWidth: 160
                RoundedFrame { corner: win.smallRadius; pageColor: body.color }
            }
            ColumnLayout {
                Layout.fillWidth: true
                spacing: 2
                Label {
                    Layout.fillWidth: true
                    text: model.name
                    horizontalAlignment: Text.AlignLeft
                    elide: Text.ElideRight
                    color: win.textColor
                    font.pixelSize: 14
                    font.weight: Font.Medium
                }
                Label {
                    Layout.fillWidth: true
                    elide: Text.ElideRight
                    color: card.failed ? win.danger : win.muted
                    font.pixelSize: 12
                    text: card.failed ? model.error : card.stateText + (card.done ? " · " + fmt.bytes(model.size) : "")
                    horizontalAlignment: Text.AlignLeft
                }
            }
            IconToolButton {
                id: rowPause
                visible: !card.done
                iconName: card.pauseIcon
                iconSize: 18
                Layout.preferredWidth: 32
                Layout.preferredHeight: 32
                tip: card.pauseTip
                onClicked: card.pauseOrRetry()
            }
            IconToolButton {
                id: rowPlay
                visible: model.hasVideo
                iconName: "play"
                iconSize: 22
                Layout.preferredWidth: 32
                Layout.preferredHeight: 32
                tip: qsTr("Play")
                onClicked: win.play(model.key)
            }
        }

        // -------- normal card: picture on top --------
        Poster {
            id: picture
            anchors { left: parent.left; right: parent.right; top: parent.top }
            height: card.pictureHeight
            visible: !card.compactRow
            source: card.compactRow ? "" : model.thumbnail
            name: model.name

            // Dims the picture under the buttons.
            Rectangle {
                anchors.fill: parent
                color: "black"
                opacity: card.actionsShown ? 0.3 : 0
                Behavior on opacity { enabled: !settings.reducedEffects; NumberAnimation { duration: 140 } }
            }
            Rectangle {
                anchors { left: parent.left; top: parent.top; margins: 12 }
                visible: model.directPlay
                width: directPlayText.implicitWidth + 16
                height: directPlayText.implicitHeight + 8
                radius: win.smallRadius
                color: Qt.rgba(0, 0, 0, 0.7)
                Label {
                    id: directPlayText
                    anchors.centerIn: parent
                    text: qsTr("Direct Play")
                    font.pixelSize: 12
                    color: "white"
                }
            }
            Item {
                anchors.fill: parent
                opacity: card.actionsShown ? 1 : 0
                visible: opacity > 0
                Behavior on opacity { enabled: !settings.reducedEffects; NumberAnimation { duration: 140 } }
                PictureButton {
                    id: playButton
                    anchors.centerIn: parent
                    visible: model.hasVideo
                    main: true
                    size: Math.max(32, Math.min(56, picture.height - 16))
                    iconName: "play"
                    tip: qsTr("Play")
                    onClicked: win.play(model.key)
                }
                Row {
                    anchors { right: parent.right; top: parent.top; margins: 8 }
                    spacing: 8
                    PictureButton {
                        id: pauseButton
                        visible: !card.done
                        iconName: card.pauseIcon
                        tip: card.pauseTip
                        onClicked: card.pauseOrRetry()
                    }
                    PictureButton {
                        id: moreButton
                        iconName: "more"
                        tip: qsTr("More")
                        onClicked: menu.popup()
                    }
                }
            }
            // The download, along the picture's lower edge.
            Rectangle {
                anchors { left: parent.left; right: parent.right; bottom: parent.bottom }
                height: 4
                visible: !card.done
                color: Qt.rgba(0, 0, 0, 0.6)
                Rectangle {
                    anchors { left: parent.left; top: parent.top; bottom: parent.bottom }
                    width: parent.width * Math.max(0, Math.min(1, model.progress))
                    color: card.failed ? win.danger : model.state === "paused" ? win.muted : theme.accent
                    Behavior on width { enabled: !settings.reducedEffects; NumberAnimation { duration: 180 } }
                }
            }
        }

        Label {
            id: nameLabel
            anchors { left: parent.left; right: parent.right; top: picture.bottom; margins: 12 }
            visible: !card.compactRow
            text: model.name
            horizontalAlignment: Text.AlignLeft
            wrapMode: Text.Wrap
            maximumLineCount: card.shortText ? 1 : 2
            elide: Text.ElideRight
            color: win.textColor
            font.pixelSize: 14
            font.weight: Font.Medium
        }
        ColumnLayout {
            anchors { left: parent.left; right: parent.right; bottom: parent.bottom; margins: 12 }
            spacing: 4
            visible: !card.compactRow
            RowLayout {
                Layout.fillWidth: true
                Layout.preferredHeight: 18
                spacing: 8
                AppIcon { name: card.stateIcon; size: 16; color: card.stateColor; Layout.preferredWidth: size; Layout.preferredHeight: size }
                Label {
                    Layout.fillWidth: true
                    text: card.stateText
                    horizontalAlignment: Text.AlignLeft
                    elide: Text.ElideRight
                    font.pixelSize: 12
                    font.weight: Font.Medium
                    color: card.failed ? win.danger : win.textColor
                }
            }
            Label {
                Layout.fillWidth: true
                visible: !card.shortText
                text: card.detailText
                horizontalAlignment: Text.AlignLeft
                elide: Text.ElideRight
                font.pixelSize: 12
                color: win.muted
            }
        }

        RoundedFrame { visible: !card.compactRow && corner > 0 }
        Rectangle {
            anchors.fill: parent
            visible: card.current
            color: "transparent"
            radius: win.radius
            border.width: 2
            border.color: theme.accent
        }

        HoverHandler { id: hover; cursorShape: Qt.PointingHandCursor }
        TapHandler {
            onTapped: { card.clicked(); win.openTorrent(model.key) }
        }
        TapHandler {
            acceptedButtons: Qt.RightButton
            onTapped: { card.clicked(); menu.popup() }
        }
        Menu {
            id: menu
            Material.roundedScale: theme.radius
            MenuItem { text: qsTr("Play"); enabled: model.hasVideo; onTriggered: win.play(model.key) }
            MenuItem { text: qsTr("Details"); onTriggered: win.openTorrent(model.key) }
            MenuItem {
                text: card.pauseTip
                enabled: !card.done
                onTriggered: card.pauseOrRetry()
            }
            MenuItem { text: qsTr("Peers"); onTriggered: win.openPeers(model.key) }
            MenuItem { text: qsTr("Open folder"); onTriggered: library.openFolder(model.key) }
            MenuItem { text: qsTr("Copy magnet link"); onTriggered: { library.copyMagnet(model.key); win.toast(qsTr("Magnet link copied")) } }
            MenuSeparator {}
            MenuItem { text: qsTr("Remove…"); onTriggered: win.confirmRemove(model.key) }
        }
    }
}
