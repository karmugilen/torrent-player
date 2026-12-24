import QtQuick
import QtQuick.Controls

// A torrent's picture, or a quiet tone made from its name with its first letter.
Rectangle {
    id: poster
    property string source
    property string name
    property int decodeWidth: 640
    property bool showLetter: true
    // The same name always gets the same tone; dark and barely coloured, to stay in the background.
    readonly property real tone: {
        let hash = 7
        for (let i = 0; i < name.length; ++i)
            hash = (hash * 7919 + name.charCodeAt(i)) % 1000003
        return hash / 1000003
    }
    // The first letter or digit ("[Group] Name" starts with G); none in a name of only signs.
    readonly property string letter: {
        for (const c of name)
            if (c.toLowerCase() !== c.toUpperCase() || (c >= "0" && c <= "9") || c.charCodeAt(0) > 0x2ff)
                return c.toUpperCase()
        return ""
    }
    clip: true
    gradient: Gradient {
        GradientStop { position: 0; color: Qt.hsla(poster.tone, 0.20, 0.21, 1) }
        GradientStop { position: 1; color: Qt.hsla(poster.tone, 0.24, 0.12, 1) }
    }

    Label {
        anchors.centerIn: parent
        visible: poster.showLetter && image.status !== Image.Ready && poster.letter !== ""
        text: poster.letter
        color: Qt.hsla(poster.tone, 0.24, 0.46, 1)
        font.pixelSize: Math.max(14, Math.min(72, poster.height * 0.4))
        font.weight: Font.DemiBold
        Accessible.ignored: true
    }
    AppIcon {
        anchors.centerIn: parent
        visible: poster.showLetter && image.status !== Image.Ready && poster.letter === ""
        name: "movie"
        size: Math.max(16, Math.min(56, poster.height * 0.3))
        width: size
        height: size
        color: Qt.hsla(poster.tone, 0.24, 0.46, 1)
    }
    Image {
        id: image
        anchors.fill: parent
        source: poster.source
        fillMode: Image.PreserveAspectCrop
        asynchronous: true
        sourceSize.width: poster.decodeWidth
        opacity: status === Image.Ready ? 1 : 0
        Behavior on opacity { enabled: !settings.reducedEffects; NumberAnimation { duration: 160 } }
    }
}
