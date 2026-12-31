import QtQuick
import QtQuick.Controls
import QtQuick.Controls.Material
import QtQuick.Layouts
import QtQuick.Shapes
import TorrentPlayer
import "TorrentMemory.js" as Memory

Page {
    id: page
    property string torrentKey
    // Re-read on every poll; the library bumps revision once a second.
    readonly property var info: library.revision >= 0 ? library.details(torrentKey) : ({})
    readonly property string pageTitle: info.name || ""
    property string filter: "all"
    property string query: ""
    readonly property var shown: visibleFiles()
    readonly property bool showing: StackView.status === StackView.Active
    background: Rectangle { color: "#0e0e10" }
    readonly property var engineHandle: engine

    // Layout: the picture beside the numbers when there is room, else above them; the
    // content keeps to a readable width on a big screen.
    // Landscape-tablet split: video on the left, files on the right while playing.
    readonly property bool tabletSplit: width >= 900
    readonly property bool splitPlaying: tabletSplit && win.inlineMedia
        && win.inlineMedia.key === torrentKey && !!win.inlineMedia.url
    readonly property int bodyWidth: Math.min(width - 2 * win.pageMargin, 1280)
    readonly property int bodyX: Math.round((width - bodyWidth) / 2)
    readonly property bool searching: files.headerItem !== null && files.headerItem.searchFocused

    // An open menu takes the keys.
    property bool menuOpen: false

    // The folder every file is in; the list leaves it out.
    readonly property string sharedFolder: commonFolder()
    readonly property int fileCount: (info.files || []).length
    property bool detailsOpen: Memory.detailsOpen
    onDetailsOpenChanged: Memory.detailsOpen = detailsOpen
    readonly property bool canPause: info.state !== "done" && info.state !== "error"
    // Which file the picture is playing, or -1.
    readonly property int playingFile: win.inlineMedia && win.inlineMedia.key === torrentKey && !!win.inlineMedia.url
        ? win.inlineMedia.fileIndex : -1

    // The list header makes the player, so the page reaches it through this.
    property MpvPlayer smallPlayer: null
    // Keeps the place of the video playing in the picture, as the full player does; returns it in ms.
    function saveInline() {
        const media = win.inlineMedia
        if (playingFile < 0) return 0
        const opened = !!smallPlayer && smallPlayer.loaded && smallPlayer.duration > 0
        const at = opened ? smallPlayer.position : (media.startMs || 0)
        const ended = opened && (smallPlayer.eof || at > smallPlayer.duration * 0.95)
        library.savePosition(torrentKey, media.fileIndex, ended ? smallPlayer.duration : at, opened ? smallPlayer.duration : -1)
        return ended ? 0 : at
    }
    function endInline() {
        if (playingFile < 0) return
        saveInline()
        win.inlineMedia = null
    }
    StackView.onRemoved: endInline()
    Component.onDestruction: endInline()

    // The library dropped it (removed from another place): go back.
    onInfoChanged: if (info.key === undefined && StackView.status === StackView.Active) StackView.view.pop()

    Shortcut { sequence: "Space"; context: Qt.ApplicationShortcut; enabled: page.StackView.status === StackView.Active && !win.dialogOpen && !page.menuOpen && !page.searching && info.defaultVideo >= 0; onActivated: win.play(torrentKey, info.defaultVideo) }
    Shortcut { sequence: "P"; context: Qt.ApplicationShortcut; enabled: page.StackView.status === StackView.Active && !win.dialogOpen && !page.menuOpen && !page.searching; onActivated: library.togglePause(torrentKey) }
    Shortcut { sequence: "Delete"; context: Qt.ApplicationShortcut; enabled: page.StackView.status === StackView.Active && !win.dialogOpen && !page.menuOpen && !page.searching; onActivated: win.confirmRemove(torrentKey) }
    Shortcut { sequences: ["/", "Ctrl+F"]; context: Qt.ApplicationShortcut; enabled: page.StackView.status === StackView.Active && !win.dialogOpen && !page.menuOpen; onActivated: if (files.headerItem) files.headerItem.focusSearch() }
    // Scrolling keys; the search field keeps them while it has focus.
    readonly property bool scrollKeys: page.StackView.status === StackView.Active && !win.dialogOpen && !page.menuOpen && !page.searching
    Shortcut { sequence: "Down"; context: Qt.ApplicationShortcut; enabled: page.scrollKeys; onActivated: scroller.scrollBy(3 * scroller.lineHeight, true) }
    Shortcut { sequence: "Up"; context: Qt.ApplicationShortcut; enabled: page.scrollKeys; onActivated: scroller.scrollBy(-3 * scroller.lineHeight, true) }
    Shortcut { sequence: "PgDown"; context: Qt.ApplicationShortcut; enabled: page.scrollKeys; onActivated: scroller.scrollPage(1) }
    Shortcut { sequence: "PgUp"; context: Qt.ApplicationShortcut; enabled: page.scrollKeys; onActivated: scroller.scrollPage(-1) }
    Shortcut { sequence: "Home"; context: Qt.ApplicationShortcut; enabled: page.scrollKeys; onActivated: scroller.scrollToTop() }
    Shortcut { sequence: "End"; context: Qt.ApplicationShortcut; enabled: page.scrollKeys; onActivated: scroller.scrollToEnd() }

    function groupLabel(group) {
        if (group === "x") return qsTr("Extras")
        if (group.charAt(0) === "s") return qsTr("Season %1").arg(group.substring(1))
        return qsTr("Other files")
    }
    function visibleFiles() {
        const files = info.files || []
        const q = query.toLowerCase()
        // Videos first (inside its season for a series): they are what people come for.
        const ordered = []
        let others = []
        for (let i = 0; i < files.length; i++) {
            if (i > 0 && files[i].group !== files[i - 1].group) {
                ordered.push(...others)
                others = []
            }
            (files[i].video ? ordered : others).push(files[i])
        }
        ordered.push(...others)
        return ordered.filter(f => (filter === "all" || (filter === "videos" && f.video) || (filter === "subtitles" && f.subtitle))
                                 && (q === "" || f.path.toLowerCase().indexOf(q) >= 0))
    }
    function commonFolder() {
        const files = info.files || []
        let common = null
        for (const f of files) {
            const parts = f.path.split("/").slice(0, -1)
            if (common === null)
                common = parts
            let n = 0
            while (n < common.length && n < parts.length && common[n] === parts[n])
                n++
            common = common.slice(0, n)
        }
        return common && common.length > 0 ? common.join("/") + "/" : ""
    }
    function fileByIndex(index) {
        return (info.files || []).find(f => f.index === index) || ({})
    }
    // Finished files go back to position 0 but keep their length (Library::savedPosition).
    function watched(file) {
        return file.video === true && file.durationMs > 0
            && (file.positionMs === 0 || file.positionMs >= file.durationMs * 0.95)
    }
    // Speed, time left and size, on one line under the bar.
    function progressLine() {
        const parts = []
        if (info.state === "downloading") {
            parts.push(fmt.speed(info.downloadSpeed || 0))
            if (fmt.eta(info.eta) !== "")
                parts.push(qsTr("%1 left").arg(fmt.eta(info.eta)))
        }
        if (info.size > 0)
            parts.push(info.progress >= 1 ? fmt.bytes(info.size)
                       : qsTr("%1 of %2").arg(fmt.bytes(Math.min(info.downloaded || 0, info.size))).arg(fmt.bytes(info.size)))
        if (info.uploadSpeed > 0 && info.state === "done")
            parts.push(qsTr("Uploading %1").arg(fmt.speed(info.uploadSpeed)))
        return parts.join(" · ")
    }
    function copyHash() { library.copyText(torrentKey); win.toast(qsTr("Info hash copied")) }
    function copyMagnet() { library.copyMagnet(torrentKey); win.toast(qsTr("Magnet link copied")) }
    function showDetails() {
        detailsOpen = true
        files.userScrolled = true
        // After the section has taken its height.
        Qt.callLater(() => {
            files.positionViewAtEnd()
            files.forceLayout()
            files.contentY = Math.max(scroller.scrollTop, Math.min(files.footerItem.y, scroller.scrollBottom))
        })
    }

    ColumnLayout {
        anchors.fill: parent
        spacing: 0

        // Top bar: the way back, and the name once the big one has scrolled away.
        RowLayout {
            Layout.fillWidth: true
            Layout.margins: win.compact || win.height < 400 ? 8 : 16
            Layout.bottomMargin: 0
            Layout.topMargin: win.compact || win.height < 400 ? 4 : 12
            spacing: 8
            IconToolButton {
                iconName: "back"
                tip: qsTr("Back")
                onClicked: page.StackView.view.pop()
            }
            Label {
                horizontalAlignment: Text.AlignLeft
                Layout.fillWidth: true
                text: info.name || ""
                elide: Text.ElideMiddle
                font.pixelSize: 15
                font.weight: Font.DemiBold
                color: win.textColor
                opacity: files.contentY - files.originY > (files.headerItem ? files.headerItem.nameBottom : 0) ? 1 : 0
                visible: opacity > 0
                Behavior on opacity { enabled: !settings.reducedEffects; NumberAnimation { duration: 150 } }
            }
            Item { Layout.fillWidth: true }
        }

        // The summary scrolls away with the file list (the list's header), so a short
        // window still reaches every file; the rarer numbers and the map follow the files.
        ListView {
            id: files
            objectName: "torrentFiles"
            Layout.fillWidth: true
            Layout.fillHeight: true
            Layout.topMargin: 4
            // Only a row count: the delegates (and the scroll position) stay across the
            // once-a-second refresh, and each row reads its file by index. A ListModel, as
            // setting a new number resets the view and takes the focus from the search field.
            model: ListModel { id: rows }
            readonly property int wantedRows: page.shown.length
            onWantedRowsChanged: syncRows()
            Component.onCompleted: syncRows()
            function syncRows() {
                if (rows.count > wantedRows)
                    rows.remove(wantedRows, rows.count - wantedRows)
                while (rows.count < wantedRows)
                    rows.append({ row: rows.count })
            }
            // No current row: it would take the focus from the search field at each filter.
            currentIndex: -1
            clip: true
            // Keep the list from growing a horizontal scrollbar when a child
            // (swarm map) reports a large implicit width.
            contentWidth: width
            flickableDirection: Flickable.VerticalFlick
            boundsBehavior: Flickable.StopAtBounds
            // Dragging the bar moves the view without movementStarted.
            ScrollBar.vertical: ScrollBar { onPressedChanged: if (pressed) files.userScrolled = true }
            // Set by every way the user scrolls (drag, wheel, touchpad, bar, keys); until
            // then the view stays at the top while the header grows.
            property bool userScrolled: false
            onMovementStarted: userScrolled = true
            // Back at the top: stay there again when a resize changes the header.
            onContentYChanged: if (userScrolled && contentY - originY < 1) userScrolled = false
            WheelScroll {
                id: scroller
                flickable: files
                // File rows are 56 px; wheelStepPx still floors at ~100 px per notch.
                lineHeight: 56
                onScrolled: files.userScrolled = true
            }

            header: Item {
                id: headerBox
                width: files.width
                implicitHeight: headerColumn.implicitHeight + 8
                // The header grows as details arrive; stay at the top until the user scrolls.
                onHeightChanged: if (!files.userScrolled) files.positionViewAtBeginning()
                readonly property bool searchFocused: searchField.activeFocus
                readonly property real nameBottom: summaryGrid.y + details.y + nameLabel.height
                function focusSearch() {
                    if (!fileTools.visible)
                        return
                    files.userScrolled = false
                    files.positionViewAtBeginning()
                    searchField.forceActiveFocus()
                }

                ColumnLayout {
                    id: headerColumn
                    x: page.bodyX
                    width: page.bodyWidth
                    spacing: 0

                    // Picture with play, then the name, state and actions. One column on a narrow
                    // window. While playing inline, the video goes full-width on top (YouTube-in-page).
                    GridLayout {
                        id: summaryGrid
                        readonly property bool inlinePlaying: win.inlineMedia
                            && win.inlineMedia.key === page.torrentKey
                            && !!win.inlineMedia.url
                        readonly property bool stacked: (inlinePlaying && !page.tabletSplit) || page.bodyWidth < 640
                        Layout.fillWidth: true
                        Layout.topMargin: 8
                        Layout.bottomMargin: win.compact ? 16 : 24
                        columns: stacked ? 1 : 2
                        columnSpacing: 24
                        rowSpacing: 16

                        Rectangle {
                            id: poster
                            Layout.alignment: Qt.AlignTop
                            Layout.fillWidth: summaryGrid.inlinePlaying
                            // Idle: a poster beside the name. Playing: wide YouTube-like stage in this page.
                            readonly property int pictureWidth: summaryGrid.inlinePlaying
                                ? (page.tabletSplit
                                    ? Math.max(320, Math.min(Math.round(page.bodyWidth * 0.58),
                                        Math.round(Math.max(240, page.height * 0.7) * 16 / 9)))
                                    : page.bodyWidth)
                                : (summaryGrid.stacked
                                    ? Math.max(160, Math.min(page.bodyWidth, 560, Math.round(page.height * 0.45 * 16 / 9)))
                                    : Math.max(240, Math.min(480, Math.round(page.bodyWidth * 0.42),
                                        Math.round(page.height * 0.45 * 16 / 9))))
                            readonly property int pictureHeight: {
                                const ideal = Math.round(pictureWidth * 9 / 16)
                                if (!summaryGrid.inlinePlaying)
                                    return ideal
                                if (page.tabletSplit)
                                    return Math.min(ideal, Math.max(220, Math.round(page.height * 0.72)))
                                // Cap so files/map still fit under the stage.
                                return Math.min(ideal, Math.max(200, Math.round(page.height * 0.55)))
                            }
                            readonly property bool inlinePlaying: summaryGrid.inlinePlaying
                            Layout.preferredWidth: pictureWidth
                            Layout.maximumWidth: pictureWidth
                            Layout.preferredHeight: pictureHeight
                            radius: win.radius
                            color: win.surface
                            clip: true

                            Image {
                                id: picture
                                anchors.fill: parent
                                source: info.thumbnail || ""
                                fillMode: Image.PreserveAspectCrop
                                visible: status === Image.Ready && !poster.inlinePlaying
                                sourceSize.width: 960
                            }
                            // Rounds the picture's corners: the page colour over what is outside the radius.
                            Shape {
                                anchors.fill: parent
                                visible: picture.visible && win.radius > 0
                                preferredRendererType: Shape.CurveRenderer
                                ShapePath {
                                    id: corners
                                    readonly property real w: poster.width
                                    readonly property real h: poster.height
                                    readonly property real r: Math.min(win.radius, w / 2, h / 2)
                                    strokeColor: "transparent"
                                    strokeWidth: 0
                                    fillColor: win.color
                                    fillRule: ShapePath.OddEvenFill
                                    PathSvg {
                                        path: `M0 0H${corners.w}V${corners.h}H0Z`
                                            + `M${corners.r} 0H${corners.w - corners.r}A${corners.r} ${corners.r} 0 0 1 ${corners.w} ${corners.r}`
                                            + `V${corners.h - corners.r}A${corners.r} ${corners.r} 0 0 1 ${corners.w - corners.r} ${corners.h}`
                                            + `H${corners.r}A${corners.r} ${corners.r} 0 0 1 0 ${corners.h - corners.r}`
                                            + `V${corners.r}A${corners.r} ${corners.r} 0 0 1 ${corners.r} 0Z`
                                    }
                                }
                            }
                            Label {
                                anchors.centerIn: parent
                                // The play button sits in the middle; the letter shows only without one.
                                visible: !info.thumbnail && !poster.inlinePlaying && !(info.defaultVideo >= 0)
                                text: (info.name || "?").charAt(0).toUpperCase()
                                font.pixelSize: 64
                                font.weight: Font.Bold
                                color: win.line
                            }
                            Loader {
                                id: inlineLoader
                                anchors.fill: parent
                                active: poster.inlinePlaying
                                onActiveChanged: if (!active) page.smallPlayer = null
                                onLoaded: page.smallPlayer = item ? item.player : null
                                onItemChanged: page.smallPlayer = (active && item) ? item.player : null
                                Component.onDestruction: page.smallPlayer = null
                                sourceComponent: Item {
                                    readonly property alias player: inlinePlayer
                                    Component.onDestruction: if (page.smallPlayer === inlinePlayer) page.smallPlayer = null
                                    PlayerStats { id: inlineStats }
                                    MpvPlayer {
                                        id: inlinePlayer
                                        anchors.fill: parent
                                        // Bind source only while this page owns the inline session.
                                        startMs: poster.inlinePlaying ? (win.inlineMedia.startMs || 0) : 0
                                        source: poster.inlinePlaying ? (win.inlineMedia.url || "") : ""
                                        volume: inlineStats.volume
                                        muted: false
                                    }
                                    // YouTube-like chrome over the poster while playing inline.
                                    InlinePlayerChrome {
                                        anchors.fill: parent
                                        player: inlinePlayer
                                        media: win.inlineMedia || ({})
                                        stats: inlineStats
                                        onExpandRequested: win.openFullPlayer()
                                    }
                                }
                            }
                            AbstractButton {
                                id: bigPlay
                                readonly property var file: page.fileByIndex(info.defaultVideo)
                                anchors.centerIn: parent
                                visible: info.defaultVideo >= 0 && !poster.inlinePlaying
                                width: 72
                                height: 72
                                text: file.positionMs > 0 ? qsTr("Resume") : qsTr("Play")
                                Accessible.name: text
                                scale: down ? 0.96 : hovered ? 1.05 : 1
                                Behavior on scale { enabled: !settings.reducedEffects; NumberAnimation { duration: 120 } }
                                // Says which file, when there are several.
                                ToolTip.text: text + " · " + (info.grouped && file.episode ? file.episode : file.name || "")
                                ToolTip.visible: hovered
                                ToolTip.delay: 600
                                contentItem: Item {
                                    AppIcon {
                                        anchors.centerIn: parent
                                        name: "play"
                                        size: 40
                                        width: 40; height: 40
                                        color: theme.accentForeground
                                    }
                                }
                                background: Rectangle {
                                    radius: width / 2
                                    color: theme.accent
                                    border.width: bigPlay.visualFocus ? 3 : 0
                                    border.color: win.textColor
                                }
                                onClicked: win.play(torrentKey, info.defaultVideo)
                            }
                        }

                        ColumnLayout {
                            id: details
                            Layout.fillWidth: true
                            // Takes what the picture leaves, whatever buttons it shows.
                            Layout.preferredWidth: 1
                            Layout.alignment: Qt.AlignTop
                            spacing: 12
                            Label {
                                horizontalAlignment: Text.AlignLeft
                                id: nameLabel
                                Layout.fillWidth: true
                                text: info.name || ""
                                color: win.textColor
                                font.pixelSize: win.compact ? 20 : 22
                                font.weight: Font.DemiBold
                                wrapMode: Text.Wrap
                                maximumLineCount: 3
                                elide: Text.ElideRight
                            }
                            Label {
                                horizontalAlignment: Text.AlignLeft
                                Layout.fillWidth: true
                                text: {
                                    const parts = [win.stateLabel(info.state)]
                                    if (info.state !== "done" && info.state !== "error")
                                        parts.push(fmt.percent(info.progress || 0))
                                    if (info.directPlay === true)
                                        parts.push(qsTr("Direct Play"))
                                    return parts.join(" · ")
                                }
                                color: info.state === "error" ? win.danger : win.textColor
                                font.pixelSize: 14
                                elide: Text.ElideRight
                            }
                            Label {
                                horizontalAlignment: Text.AlignLeft
                                Layout.fillWidth: true
                                visible: info.state === "error" && text !== ""
                                text: info.error || ""
                                color: win.danger
                                font.pixelSize: 14
                                wrapMode: Text.Wrap
                            }
                            ProgressBar {
                                Layout.fillWidth: true
                                visible: info.state !== "done"
                                from: 0; to: 1
                                value: info.progress || 0
                                indeterminate: info.state === "fetching" || info.state === "starting"
                                Accessible.name: qsTr("Download")
                            }
                            Label {
                                horizontalAlignment: Text.AlignLeft
                                Layout.fillWidth: true
                                visible: text !== ""
                                text: page.progressLine()
                                color: win.muted
                                font.pixelSize: 12
                                font.features: { "tnum": 1 }
                                wrapMode: Text.Wrap
                            }

                            // Actions. The rarer ones move into the menu when the row is short of room.
                            Flow {
                                id: actions
                                Layout.fillWidth: true
                                Layout.topMargin: 4
                                spacing: 8
                                readonly property real mainWidth: folderButton.implicitWidth + moreButton.implicitWidth + 2 * spacing
                                    + (page.canPause || info.state === "error" ? Math.max(pauseButton.implicitWidth, retryButton.implicitWidth) : 0)
                                readonly property bool roomy: width >= mainWidth + peersButton.implicitWidth + removeButton.implicitWidth + 2 * spacing
                                    + (info.directPlay === true ? keepButton.implicitWidth + spacing : 0)
                                IconTextButton {
                                    id: pauseButton
                                    visible: page.canPause
                                    iconName: info.paused ? "play" : "pause"
                                    text: info.paused ? qsTr("Resume") : qsTr("Pause")
                                    onClicked: library.togglePause(torrentKey)
                                }
                                IconTextButton {
                                    id: retryButton
                                    visible: info.state === "error"
                                    iconName: "retry"
                                    text: qsTr("Retry")
                                    onClicked: library.retry(torrentKey)
                                }
                                // Direct Play streams only; this keeps the files instead (saved to Downloads).
                                IconTextButton {
                                    id: keepButton
                                    visible: actions.roomy && info.directPlay === true
                                    iconName: "download"
                                    text: qsTr("Download instead")
                                    tip: qsTr("Save the files to %1").arg(library.saveDirectory)
                                    onClicked: library.downloadInstead(torrentKey)
                                }
                                IconTextButton {
                                    id: folderButton
                                    iconName: "folder"
                                    text: qsTr("Open folder")
                                    onClicked: library.openFolder(torrentKey)
                                }
                                IconTextButton {
                                    id: peersButton
                                    visible: actions.roomy
                                    iconName: "peers"
                                    text: qsTr("Peers")
                                    onClicked: win.openPeers(torrentKey)
                                }
                                IconTextButton {
                                    id: removeButton
                                    visible: actions.roomy
                                    iconName: "remove"
                                    text: qsTr("Remove…")
                                    foreground: win.danger
                                    onClicked: win.confirmRemove(torrentKey)
                                }
                                IconTextButton {
                                    id: moreButton
                                    iconName: "more"
                                    text: qsTr("More")
                                    onClicked: actionsMenu.popup(moreButton, 0, moreButton.height + 4)
                                    Menu {
                                        id: actionsMenu
                                        Material.roundedScale: theme.radius
                                        Material.background: win.surfaceHigh
                                        onVisibleChanged: page.menuOpen = visible
                                        MenuItem {
                                            text: qsTr("Download instead")
                                            // Off as well as hidden, so the arrow keys pass over it.
                                            enabled: !actions.roomy && info.directPlay === true
                                            visible: enabled
                                            height: enabled ? implicitHeight : 0
                                            onTriggered: library.downloadInstead(torrentKey)
                                        }
                                        MenuItem {
                                            text: qsTr("Peers")
                                            // Off as well as hidden, so the arrow keys pass over it.
                                            enabled: !actions.roomy
                                            visible: enabled
                                            height: enabled ? implicitHeight : 0
                                            onTriggered: win.openPeers(torrentKey)
                                        }
                                        MenuItem { text: qsTr("Details"); onTriggered: page.showDetails() }
                                        MenuItem { text: qsTr("Copy magnet link"); onTriggered: page.copyMagnet() }
                                        MenuItem { text: qsTr("Copy info hash"); onTriggered: page.copyHash() }
                                        MenuSeparator { visible: !actions.roomy; height: visible ? implicitHeight : 0 }
                                        MenuItem {
                                            text: qsTr("Remove…")
                                            // Off as well as hidden, so the arrow keys pass over it.
                                            enabled: !actions.roomy
                                            visible: enabled
                                            height: enabled ? implicitHeight : 0
                                            Material.foreground: win.danger
                                            onTriggered: win.confirmRemove(torrentKey)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Files: title, filters and search (one under another when narrow). A single
                    // file needs no tools.
                    GridLayout {
                        Layout.fillWidth: true
                        Layout.bottomMargin: 4
                        columns: page.bodyWidth < 640 ? 1 : 2
                        columnSpacing: 16
                        rowSpacing: 8
                        Label {
                            horizontalAlignment: Text.AlignLeft
                            Layout.fillWidth: true
                            text: page.fileCount > 1 ? qsTr("Files") + " · " + page.fileCount : qsTr("Files")
                            color: win.textColor
                            font.pixelSize: 15
                            font.weight: Font.DemiBold
                            elide: Text.ElideRight
                        }
                        GridLayout {
                            id: fileTools
                            visible: page.fileCount > 1
                            Layout.fillWidth: page.bodyWidth < 640
                            columns: page.bodyWidth < 480 ? 1 : 2
                            columnSpacing: 8
                            rowSpacing: 8
                            SegmentedControl {
                                options: [["all", qsTr("All")], ["videos", qsTr("Videos")], ["subtitles", qsTr("Subtitles")]]
                                current: page.filter
                                onChosen: (value) => page.filter = value
                            }
                            TextField {
                                id: searchField
                                Layout.fillWidth: page.bodyWidth < 640
                                Layout.preferredWidth: page.bodyWidth < 640 ? -1 : 280
                                Layout.preferredHeight: 40
                                leftPadding: LayoutMirroring.enabled ? 12 : 40
                                rightPadding: LayoutMirroring.enabled ? 40 : 12
                                topPadding: 0
                                bottomPadding: 0
                                verticalAlignment: TextInput.AlignVCenter
                                font.pixelSize: 14
                                Accessible.name: qsTr("Search files and episodes")
                                onTextChanged: page.query = text
                                // Esc clears the search first; the next one leaves the page.
                                Keys.onShortcutOverride: (event) => event.accepted = event.key === Qt.Key_Escape
                                Keys.onEscapePressed: { text = ""; files.forceActiveFocus() }
                                background: Rectangle {
                                    radius: win.radius
                                    color: searchField.hovered || searchField.activeFocus ? win.surfaceHigh : win.surface
                                    border.width: searchField.activeFocus ? 1 : 0
                                    border.color: theme.accent
                                    AppIcon {
                                        anchors { left: parent.left; leftMargin: 12; verticalCenter: parent.verticalCenter }
                                        name: "search"
                                        size: 20
                                        width: 20; height: 20
                                        color: win.muted
                                    }
                                }
                                // Material's own placeholder floats over the frame when focused.
                                Label {
                                    anchors { left: parent.left; right: parent.right; leftMargin: 40; rightMargin: 12; verticalCenter: parent.verticalCenter }
                                    visible: searchField.text === "" && searchField.preeditText === ""
                                    text: qsTr("Search files and episodes")
                                    color: win.muted
                                    font.pixelSize: 14
                                    elide: Text.ElideRight
                                }
                            }
                        }
                    }
                }
            }

            // ListView places its delegates at x 0, so the row is centred inside a full-width item.
            delegate: Item {
                id: rowSlot
                required property int index
                width: files.width
                height: rowBox.height
                Column {
                    id: rowBox
                    readonly property int index: rowSlot.index
                    readonly property var file: page.shown[index] || ({})
                    readonly property var fileBefore: page.shown[index - 1] || ({})
                    readonly property var fileAfter: page.shown[index + 1] || ({})
                    // Season headers, as Android's natural order groups episodes; extras last.
                    readonly property bool header: info.grouped === true && file.group !== undefined &&
                                                   (index === 0 || fileBefore.group !== file.group)
                    // Each season is a panel of its own.
                    readonly property bool first: index === 0 || header
                    readonly property bool last: index === page.shown.length - 1
                                                 || (info.grouped === true && fileAfter.group !== file.group)
                    x: page.bodyX
                    width: page.bodyWidth
                    Label {
                        horizontalAlignment: Text.AlignLeft
                        visible: rowBox.header
                        width: parent.width
                        height: visible ? (rowBox.index === 0 ? 32 : 44) : 0
                        verticalAlignment: Text.AlignBottom
                        bottomPadding: 8
                        text: page.groupLabel(rowBox.file.group || "")
                        color: win.muted
                        font.pixelSize: 12
                        font.weight: Font.DemiBold
                    }
                    ItemDelegate {
                        id: row
                        readonly property int index: rowBox.index
                        readonly property var file: rowBox.file
                        readonly property bool titled: info.grouped === true && file.video === true
                        readonly property string shortPath: (file.path || "").substring(page.sharedFolder.length)
                        readonly property bool playing: file.index !== undefined && file.index === page.playingFile
                        readonly property bool loading: file.selected === true && file.progress > 0 && file.progress < 1
                        readonly property bool roomy: page.bodyWidth >= 560
                        width: rowBox.width
                        height: 56
                        topInset: 0
                        bottomInset: 0
                        topPadding: 0
                        bottomPadding: 0
                        leftPadding: win.compact ? 8 : 12
                        rightPadding: win.compact ? 0 : 4
                        onDoubleClicked: if (row.file.video) win.play(torrentKey, row.file.index)
                        background: Rectangle {
                            color: row.hovered ? win.surfaceHigh : win.surface
                            topLeftRadius: rowBox.first ? win.radius : 0
                            topRightRadius: topLeftRadius
                            bottomLeftRadius: rowBox.last ? win.radius : 0
                            bottomRightRadius: bottomLeftRadius
                            Rectangle {
                                anchors { left: parent.left; right: parent.right; bottom: parent.bottom; leftMargin: row.leftPadding + 48; rightMargin: 12 }
                                visible: !rowBox.last
                                height: 1
                                color: win.line
                            }
                        }
                        contentItem: RowLayout {
                            spacing: win.compact ? 8 : 12
                            // Play for a video, else what kind of file it is.
                            Item {
                                Layout.preferredWidth: 36
                                Layout.preferredHeight: 36
                                AbstractButton {
                                    id: rowPlay
                                    anchors.fill: parent
                                    readonly property bool main: row.file.index === info.defaultVideo
                                    visible: row.file.video === true
                                    text: row.file.positionMs > 0 ? qsTr("Resume") : qsTr("Play")
                                    Accessible.name: text
                                    ToolTip.text: text
                                    ToolTip.visible: hovered
                                    ToolTip.delay: 600
                                    onClicked: win.play(torrentKey, row.file.index)
                                    contentItem: Item {
                                        AppIcon {
                                            anchors.centerIn: parent
                                            name: "play"
                                            size: 22
                                            width: 22; height: 22
                                            color: rowPlay.main || rowPlay.hovered ? theme.accentForeground : win.textColor
                                        }
                                    }
                                    background: Rectangle {
                                        radius: width / 2
                                        color: rowPlay.main || rowPlay.hovered ? theme.accent : row.hovered ? win.line : win.surfaceHigh
                                        border.width: rowPlay.visualFocus ? 2 : 0
                                        border.color: win.textColor
                                    }
                                }
                                AppIcon {
                                    anchors.centerIn: parent
                                    visible: row.file.video !== true
                                    name: row.file.subtitle ? "subtitles" : "file"
                                    size: 20
                                    width: 20; height: 20
                                    color: win.muted
                                }
                            }
                            ColumnLayout {
                                Layout.fillWidth: true
                                spacing: 4
                                Label {
                                    horizontalAlignment: Text.AlignLeft
                                    Layout.fillWidth: true
                                    text: row.titled ? row.file.episode : row.shortPath.substring(row.shortPath.lastIndexOf("/") + 1)
                                    elide: Text.ElideMiddle
                                    font.pixelSize: 14
                                    color: row.playing ? theme.accent : row.file.selected ? win.textColor : win.muted
                                }
                                Label {
                                    horizontalAlignment: Text.AlignLeft
                                    Layout.fillWidth: true
                                    elide: Text.ElideRight
                                    color: win.muted
                                    font.pixelSize: 12
                                    font.features: { "tnum": 1 }
                                    text: {
                                        const parts = [fmt.bytes(row.file.length)]
                                        if (row.playing)
                                            parts.unshift(qsTr("Playing"))
                                        if (row.file.upNext)
                                            parts.push(row.file.upNext)
                                        if (row.loading && !row.roomy)
                                            parts.push(fmt.percent(row.file.progress))
                                        if (row.file.saved)
                                            parts.push(qsTr("Saved"))
                                        else if (!row.file.selected)
                                            parts.push(qsTr("Skipped"))
                                        if (row.file.positionMs > 0 && !page.watched(row.file))
                                            parts.push(qsTr("Watched to %1").arg(fmt.clock(row.file.positionMs)))
                                        // The file itself for an episode, else the folder it is in.
                                        const slash = row.shortPath.lastIndexOf("/")
                                        if (row.titled)
                                            parts.push(row.shortPath.substring(slash + 1))
                                        else if (slash > 0)
                                            parts.push(row.shortPath.substring(0, slash))
                                        return parts.join(" · ")
                                    }
                                }
                            }
                            // Progress, where there is room; else the percent is in the line above.
                            ProgressBar {
                                Layout.preferredWidth: 96
                                visible: row.loading && row.roomy
                                from: 0; to: 1
                                value: row.file.progress || 0
                            }
                            Label {
                                Layout.preferredWidth: 44
                                visible: row.loading && row.roomy
                                horizontalAlignment: Text.AlignRight
                                text: fmt.percent(row.file.progress || 0)
                                color: win.muted
                                font.pixelSize: 12
                                font.features: { "tnum": 1 }
                            }
                            RowLayout {
                                visible: page.watched(row.file)
                                spacing: 4
                                AppIcon {
                                    name: "check"
                                    size: 18
                                    Layout.preferredWidth: 18; Layout.preferredHeight: 18
                                    color: win.muted
                                    Accessible.role: Accessible.StaticText
                                    Accessible.name: qsTr("Watched")
                                }
                                Label {
                                    visible: row.roomy
                                    text: qsTr("Watched")
                                    color: win.muted
                                    font.pixelSize: 12
                                }
                            }
                            CheckBox {
                                // Quiet boxes: a column of accent would outshine the play buttons.
                                Material.accent: Qt.darker(win.muted, 1.6)
                                checked: row.file.selected === true
                                Accessible.name: ToolTip.text
                                ToolTip.text: checked ? qsTr("Downloading — uncheck to skip this file") : qsTr("Skipped — check to download")
                                ToolTip.visible: hovered
                                ToolTip.delay: 600
                                onToggled: {
                                    library.setFileSelected(torrentKey, row.file.index, checked)
                                    // A click breaks the binding, and this row shows another file after a filter.
                                    checked = Qt.binding(() => row.file.selected === true)
                                }
                            }
                        }
                    }
                }
            }

            // After the files: the numbers people rarely need, and where the peers are.
            footer: Item {
                id: footerBox
                width: files.width
                implicitHeight: footerColumn.implicitHeight + win.pageMargin
                ColumnLayout {
                    id: footerColumn
                    x: page.bodyX
                    width: page.bodyWidth
                    spacing: 16

                    Label {
                        Layout.fillWidth: true
                        Layout.topMargin: 16
                        Layout.bottomMargin: 8
                        wrapMode: Text.Wrap
                        horizontalAlignment: Text.AlignHCenter
                        visible: files.count === 0
                        text: page.fileCount === 0 ? qsTr("Finding files") : qsTr("No files match your search or filter.")
                        color: win.muted
                        font.pixelSize: 14
                    }

                    Rectangle {
                        id: moreDetails
                        Layout.fillWidth: true
                        Layout.topMargin: files.count === 0 ? 0 : (win.compact ? 16 : 24)
                        implicitHeight: detailsColumn.implicitHeight
                        radius: win.radius
                        color: win.surface

                        ColumnLayout {
                            id: detailsColumn
                            readonly property int pad: win.compact ? 12 : 16
                            width: parent.width
                            spacing: 0

                            AbstractButton {
                                id: fold
                                Layout.fillWidth: true
                                Layout.preferredHeight: 48
                                text: qsTr("Details")
                                Accessible.name: text
                                Accessible.checkable: true
                                Accessible.checked: page.detailsOpen
                                onClicked: { files.userScrolled = true; page.detailsOpen = !page.detailsOpen }
                                background: Rectangle {
                                    radius: win.radius
                                    color: fold.hovered ? win.surfaceHigh : "transparent"
                                    border.width: fold.visualFocus ? 2 : 0
                                    border.color: theme.accent
                                }
                                contentItem: Item {
                                    Label {
                                        anchors { left: parent.left; leftMargin: detailsColumn.pad; verticalCenter: parent.verticalCenter }
                                        text: fold.text
                                        color: win.textColor
                                        font.pixelSize: 15
                                        font.weight: Font.DemiBold
                                    }
                                    AppIcon {
                                        anchors { right: parent.right; rightMargin: detailsColumn.pad; verticalCenter: parent.verticalCenter }
                                        name: "expandMore"
                                        width: 24; height: 24
                                        color: win.muted
                                        rotation: page.detailsOpen ? 180 : 0
                                        Behavior on rotation { enabled: !settings.reducedEffects; NumberAnimation { duration: 150 } }
                                    }
                                }
                            }

                            GridLayout {
                                id: detailsBody
                                readonly property bool wide: page.bodyWidth >= 860
                                visible: page.detailsOpen
                                Layout.fillWidth: true
                                Layout.leftMargin: detailsColumn.pad
                                Layout.rightMargin: detailsColumn.pad
                                Layout.topMargin: 4
                                Layout.bottomMargin: detailsColumn.pad
                                columns: wide ? 2 : 1
                                columnSpacing: 32
                                rowSpacing: 16

                                ColumnLayout {
                                    id: numbers
                                    Layout.fillWidth: true
                                    Layout.preferredWidth: 1
                                    Layout.alignment: Qt.AlignTop
                                    spacing: 8
                                    Repeater {
                                        model: [
                                            [qsTr("Download"), fmt.speed(info.downloadSpeed || 0)],
                                            [qsTr("Upload"), fmt.speed(info.uploadSpeed || 0)],
                                            [qsTr("Downloaded"), fmt.bytes(info.downloaded || 0)],
                                            [qsTr("Size"), fmt.bytes(info.size || 0)],
                                            [qsTr("Peers"), String(info.peers || 0)],
                                            [qsTr("Connections"), swarmSection.connectionsStatus],
                                            [qsTr("Added"), info.addedAt ? Qt.formatDate(info.addedAt, Qt.locale(), Locale.ShortFormat) : ""],
                                            [qsTr("Info hash"), torrentKey]
                                        ]
                                        delegate: RowLayout {
                                            spacing: 12
                                            Label {
                                                horizontalAlignment: Text.AlignLeft
                                                Layout.preferredWidth: 104
                                                Layout.alignment: Qt.AlignTop
                                                text: modelData[0]
                                                color: win.muted
                                                font.pixelSize: 13
                                                elide: Text.ElideRight
                                            }
                                            Label {
                                                horizontalAlignment: Text.AlignLeft
                                                Layout.fillWidth: true
                                                text: modelData[1]
                                                color: win.textColor
                                                font.pixelSize: 13
                                                font.features: { "tnum": 1 }
                                                wrapMode: Text.WrapAtWordBoundaryOrAnywhere
                                            }
                                        }
                                    }
                                    Flow {
                                        Layout.fillWidth: true
                                        Layout.topMargin: 4
                                        spacing: 8
                                        IconTextButton {
                                            iconName: "copy"
                                            text: qsTr("Copy info hash")
                                            fill: win.surfaceHigh
                                            onClicked: page.copyHash()
                                        }
                                        IconTextButton {
                                            iconName: "copy"
                                            text: qsTr("Copy magnet link")
                                            fill: win.surfaceHigh
                                            onClicked: page.copyMagnet()
                                        }
                                    }
                                }

                                // Pieces map (Android PieceHeatGridSection).
                                ColumnLayout {
                                    id: pieces
                                    Layout.fillWidth: true
                                    Layout.preferredWidth: 1
                                    Layout.maximumWidth: detailsBody.wide ? -1 : 560
                                    Layout.alignment: Qt.AlignTop
                                    spacing: 8
                                    RowLayout {
                                        Layout.fillWidth: true
                                        spacing: 8
                                        Label {
                                            horizontalAlignment: Text.AlignLeft
                                            Layout.fillWidth: true
                                            text: info.directPlay ? qsTr("RAM pieces") : qsTr("Pieces")
                                            color: win.textColor
                                            font.pixelSize: 14
                                            font.weight: Font.DemiBold
                                            elide: Text.ElideRight
                                        }
                                        Label {
                                            visible: pieceGrid.hasMap
                                            text: (pieceGrid.summary.titleMeta || "") + " · "
                                                  + (pieceGrid.summary.verifiedPercent >= 0 ? pieceGrid.summary.verifiedPercent + "%" : "—")
                                            color: win.muted
                                            font.pixelSize: 12
                                            font.features: { "tnum": 1 }
                                        }
                                    }
                                    Item {
                                        Layout.fillWidth: true
                                        implicitHeight: pieceGrid.hasMap ? pieceGrid.implicitHeight : unavailable.implicitHeight
                                        PieceGrid {
                                            id: pieceGrid
                                            anchors { left: parent.left; right: parent.right; top: parent.top }
                                            height: implicitHeight
                                            engine: page.engineHandle
                                            torrentId: info.engineId || ""
                                            active: page.showing && page.detailsOpen
                                            frozen: info.paused === true || (info.progress || 0) >= 1
                                            memoryBuffer: info.directPlay === true
                                            files: info.files || []
                                            doneColor: theme.accent
                                            outlineColor: win.muted
                                            onSurfaceColor: win.textColor
                                            Accessible.name: summary.accessible || ""
                                        }
                                        Column {
                                            id: unavailable
                                            visible: !pieceGrid.hasMap
                                            anchors { left: parent.left; right: parent.right; top: parent.top }
                                            spacing: 4
                                            Label { width: parent.width; horizontalAlignment: Text.AlignLeft; text: qsTr("Map unavailable"); color: win.textColor; font.pixelSize: 13; wrapMode: Text.Wrap }
                                            Label { width: parent.width; horizontalAlignment: Text.AlignLeft; text: qsTr("Engine offline or telemetry not ready yet"); color: win.muted; font.pixelSize: 12; wrapMode: Text.Wrap }
                                        }
                                    }
                                    Flow {
                                        Layout.fillWidth: true
                                        visible: pieceGrid.hasMap
                                        spacing: 16
                                        Repeater {
                                            model: [
                                                [theme.accent, false, info.directPlay ? qsTr("Buffered") : qsTr("Done"), pieceGrid.summary.done],
                                                [pieceGrid.gettingColor, false, qsTr("Getting"), pieceGrid.summary.getting],
                                                [win.muted, true, info.directPlay ? qsTr("Empty") : qsTr("Waiting"), pieceGrid.summary.waiting],
                                                [win.muted, true, qsTr("Off"), pieceGrid.summary.off]
                                            ]
                                            delegate: Row {
                                                visible: index < 3 || modelData[3] > 0
                                                spacing: 4
                                                Rectangle {
                                                    anchors.verticalCenter: parent.verticalCenter
                                                    width: 8; height: 8; radius: 4
                                                    color: modelData[1] ? "transparent" : modelData[0]
                                                    border.color: modelData[0]
                                                    border.width: modelData[1] ? 1.25 : 0
                                                }
                                                Label { text: modelData[2] + " " + (modelData[3] || 0); color: win.muted; font.pixelSize: 12 }
                                            }
                                        }
                                        Label {
                                            visible: text !== ""
                                            width: Math.min(implicitWidth, pieces.width)
                                            text: pieceGrid.summary.bufferLine || ""
                                            color: win.muted
                                            font.pixelSize: 12
                                            elide: Text.ElideRight
                                        }
                                    }
                                    Label {
                                        horizontalAlignment: Text.AlignLeft
                                        Layout.fillWidth: true
                                        visible: pieceGrid.hasMap
                                        text: pieceGrid.peekText !== "" ? pieceGrid.peekText : pieceGrid.summary.titlePrimary || ""
                                        color: win.muted
                                        font.pixelSize: 12
                                        elide: Text.ElideRight
                                    }
                                }
                            }
                        }
                    }

                    // Swarm map (Android ConnectionMapSection).
                    SwarmMapSection {
                        id: swarmSection
                        Layout.fillWidth: true
                        torrentKey: page.torrentKey
                        engineId: info.engineId || ""
                        active: page.showing
                        onOpenPeers: win.openPeers(page.torrentKey)
                    }
                }
            }
        }
    }
}
