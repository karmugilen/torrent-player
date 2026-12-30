import QtQuick
import QtQuick.Controls
import QtQuick.Layouts

// The panel over the player's controls: subtitles, audio or speed. It is part of the page,
// not a popup, and takes no keyboard focus, so every player key works while it is open.
Rectangle {
    id: panel
    required property var page          // PlayerPage: what the choices do
    required property var player
    required property var stats
    property string kind: ""            // "subtitles", "audio", "speed", "" when closed
    property real maxHeight: 400
    readonly property bool open: kind !== ""
    // Delay and size stay in view under a long list, unless the panel is too low for both.
    readonly property bool footerPinned: maxHeight >= 300

    function toggle(which) { kind = kind === which ? "" : which }
    function close() { kind = "" }

    visible: open
    width: Math.min(kind === "speed" ? 220 : 340, parent.width - 16)
    height: body.implicitHeight + 16
    radius: win.radius
    color: win.surface
    opacity: open ? 1 : 0
    Behavior on opacity { enabled: panel.open && !settings.reducedEffects; NumberAnimation { duration: 140 } }
    onKindChanged: list.contentY = 0
    Accessible.role: Accessible.Pane
    Accessible.name: title.text

    // Clicks and the wheel in the panel are not for the video under it.
    MouseArea {
        anchors.fill: parent
        hoverEnabled: true
        acceptedButtons: Qt.AllButtons
        onWheel: (wheel) => wheel.accepted = true
    }

    component Choice: AbstractButton {
        id: choice
        property bool on: false
        property string note
        property string iconName: "check"
        readonly property bool pick: iconName === "check"   // one of the choices, not an action
        focusPolicy: Qt.NoFocus
        width: parent ? parent.width : implicitWidth
        implicitWidth: 200
        implicitHeight: panel.kind === "speed" ? 34 : 40
        background: Rectangle { color: choice.hovered || choice.down ? win.surfaceHigh : "transparent" }
        contentItem: RowLayout {
            spacing: 12
            AppIcon {
                Layout.leftMargin: 16
                Layout.preferredWidth: 18
                Layout.preferredHeight: 18
                size: 18
                name: choice.iconName
                color: choice.pick ? theme.accent : win.textColor
                opacity: choice.on || !choice.pick ? 1 : 0
            }
            Label {
                Layout.fillWidth: true
                Layout.rightMargin: choice.note === "" ? 16 : 0
                text: choice.text
                color: win.textColor
                font.pixelSize: 14
                font.weight: choice.on ? Font.DemiBold : Font.Normal
                elide: Text.ElideMiddle
            }
            Label {
                Layout.rightMargin: 16
                visible: text !== ""
                text: choice.note
                color: win.muted
                font.pixelSize: 12
            }
        }
        Accessible.role: pick ? Accessible.RadioButton : Accessible.Button
        Accessible.name: note === "" ? text : text + ", " + note
        Accessible.checkable: pick
        Accessible.checked: on
    }

    Component {
        id: subtitleChoices
        Column {
            Choice {
                text: qsTr("Off")
                on: panel.page.subtitleChoice === -1 && panel.player.subtitleId < 0
                onClicked: panel.page.subtitlesOff()
            }
            Repeater {
                model: panel.page.media.subtitles || []
                delegate: Choice {
                    readonly property bool fetching: on && panel.page.subtitleFetching
                    text: modelData.label
                    note: fetching ? qsTr("Downloading") : modelData.ready || on ? "" : qsTr("Not downloaded")
                    on: panel.page.subtitleChoice === modelData.index
                    onClicked: panel.page.chooseTorrentSubtitle(modelData)
                }
            }
            Repeater {
                model: panel.page.embeddedSubtitles
                delegate: Choice {
                    text: modelData.label
                    note: qsTr("In the video")
                    on: panel.page.subtitleChoice === -1 && panel.player.subtitleId === modelData.id
                    onClicked: panel.page.chooseEmbedded(modelData)
                }
            }
            Choice {
                visible: panel.page.subtitleChoice === -2
                text: panel.page.subtitleLabel
                note: qsTr("Your file")
                on: true
            }
        }
    }
    Component {
        id: audioChoices
        Column {
            Repeater {
                model: panel.player.audioTracks
                delegate: Choice {
                    text: modelData.label
                    on: panel.player.audioId === modelData.id
                    onClicked: { panel.player.audioId = modelData.id; panel.page.rememberAudio() }
                }
            }
        }
    }
    Component {
        id: speedChoices
        Column {
            Repeater {
                model: panel.stats.speeds
                delegate: Choice {
                    text: panel.stats.speedLabel(modelData)
                    note: modelData === 1 ? qsTr("Normal") : ""
                    on: Math.abs(panel.stats.speed - modelData) < 0.001
                    onClicked: panel.page.setSpeed(modelData)
                }
            }
        }
    }
    Component {
        id: subtitleTools
        Column {
            Item { width: 1; height: 4 }
            Rectangle { width: parent.width; height: 1; color: win.line }
            Item { width: 1; height: 4 }
            Choice { text: qsTr("Open subtitle file…"); iconName: "openFile"; onClicked: picker.open("subtitle") }
            PlayerStepRow {
                width: parent.width
                label: qsTr("Delay (Z, X)")
                value: panel.stats.delayLabel(panel.page.subtitleDelayMs)
                downTip: qsTr("Subtitles earlier")
                upTip: qsTr("Subtitles later")
                onDown: panel.page.shiftSubtitles(-100)
                onUp: panel.page.shiftSubtitles(100)
                onReset: panel.page.shiftSubtitles(0)
            }
            PlayerStepRow {
                width: parent.width
                label: qsTr("Size (Ctrl −, Ctrl +)")
                value: fmt.percent(panel.stats.subtitleScale)
                downTip: qsTr("Smaller subtitles")
                upTip: qsTr("Larger subtitles")
                onDown: panel.page.scaleSubtitles(-0.1)
                onUp: panel.page.scaleSubtitles(0.1)
                onReset: panel.page.scaleSubtitles(0)
            }
        }
    }

    Column {
        id: body
        y: 8
        width: parent.width
        RowLayout {
            id: header
            width: parent.width
            height: 40
            spacing: 0
            Label {
                id: title
                Layout.fillWidth: true
                Layout.leftMargin: 16
                text: panel.kind === "audio" ? qsTr("Audio") : panel.kind === "speed" ? qsTr("Speed") : qsTr("Subtitles")
                color: win.textColor
                font.pixelSize: 15
                font.weight: Font.DemiBold
                elide: Text.ElideRight
            }
            PlayerButton {
                Layout.rightMargin: 8
                implicitHeight: 32
                iconName: "close"
                iconSize: 20
                tint: win.textColor
                tip: qsTr("Close")
                onClicked: panel.close()
            }
        }
        Flickable {
            id: list
            width: parent.width
            height: Math.max(40, Math.min(contentHeight, panel.maxHeight - 16 - header.height - (pinnedTools.active ? pinnedTools.height : 0)))
            contentHeight: listColumn.implicitHeight
            clip: true
            interactive: contentHeight > height
            boundsBehavior: Flickable.StopAtBounds
            ScrollBar.vertical: ScrollBar {
                id: scroll
                policy: list.contentHeight > list.height ? ScrollBar.AlwaysOn : ScrollBar.AlwaysOff
                padding: 4
                contentItem: Rectangle {
                    implicitWidth: 4
                    radius: 2
                    color: win.muted
                    opacity: scroll.pressed || scroll.hovered ? 0.8 : 0.4
                }
                background: Item {}
            }
            WheelScroll { flickable: list; lineHeight: 40 }
            Column {
                id: listColumn
                width: list.width
                Loader {
                    width: parent.width
                    active: panel.open
                    sourceComponent: panel.kind === "audio" ? audioChoices : panel.kind === "speed" ? speedChoices : subtitleChoices
                }
                Loader {
                    width: parent.width
                    active: panel.kind === "subtitles" && !panel.footerPinned
                    visible: active
                    sourceComponent: subtitleTools
                }
            }
        }
        Loader {
            id: pinnedTools
            width: parent.width
            active: panel.kind === "subtitles" && panel.footerPinned
            visible: active
            sourceComponent: subtitleTools
        }
    }
}
