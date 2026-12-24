import QtQuick
import QtQuick.Controls
import QtQuick.Layouts

// A slider with its value beside it (keyboard: arrows move it, Home/End jump). With
// steps it moves between those values only and reports one when let go; without, it
// reports every move.
SettingsRow {
    id: ss
    property int from: 0
    property int to: 1
    property int stepSize: 1
    property var steps: []
    property int value: 0
    property var labelFor: (v) => String(v)
    signal picked(int value)

    readonly property bool stepped: steps.length > 0
    // The last step that is not above the value.
    readonly property int stepIndex: {
        let best = 0
        for (let i = 0; i < steps.length; ++i)
            if (steps[i] <= value)
                best = i
        return best
    }
    stacked: true

    Slider {
        id: slider
        Layout.fillWidth: true
        implicitHeight: 32
        from: ss.stepped ? 0 : ss.from
        to: ss.stepped ? ss.steps.length - 1 : ss.to
        stepSize: ss.stepped ? 1 : ss.stepSize
        snapMode: ss.stepped || ss.stepSize > 1 ? Slider.SnapAlways : Slider.NoSnap
        value: ss.stepped ? ss.stepIndex : ss.value
        Accessible.name: ss.title
        Accessible.description: ss.supporting
        property bool moving: false
        function pick() { ss.picked(ss.stepped ? ss.steps[Math.round(value)] : Math.round(value)) }
        onMoved: {
            moving = pressed
            // Keys move the handle with no press and release: apply at once.
            if (!ss.stepped || !pressed)
                pick()
        }
        onPressedChanged: {
            if (!pressed && moving) {
                moving = false
                pick()
            }
        }
        SettingsFocusRing { target: slider }
    }
    Label {
        // While dragging, the step under the handle.
        text: ss.labelFor(ss.stepped && slider.pressed ? ss.steps[Math.round(slider.value)] : ss.value)
        color: win.textColor
        font.pixelSize: 14
        font.weight: Font.DemiBold
        horizontalAlignment: Text.AlignHCenter
        Layout.minimumWidth: 72
        padding: 4
        leftPadding: 8
        rightPadding: 8
        background: Rectangle { color: win.surfaceHigh; radius: win.smallRadius }
    }
}
