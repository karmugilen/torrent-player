import QtQuick

// Desktop scrolling for a Flickable, ListView or GridView. Declare it inside the view
// (`WheelScroll { flickable: myView }`). Qt's own wheel handling turns every event into a
// flick with velocity: a notch moves a varying distance, quick notches don't add up and a
// touchpad lags behind the fingers. Here a wheel notch moves Qt.styleHints.wheelScrollLines
// lines with a short glide (notches add up), and a touchpad's pixel deltas move the content
// 1:1. scrollBy/scrollTo serve the keyboard. `scrolled` fires on every move it makes.
WheelHandler {
    id: handler
    required property Flickable flickable
    property real lineHeight: 20
    signal scrolled()

    target: null
    acceptedDevices: PointerDevice.Mouse | PointerDevice.TouchPad

    readonly property real top: flickable.originY
    readonly property real bottom: Math.max(top, flickable.originY + flickable.contentHeight - flickable.height)

    // Moves by dy pixels (positive = down); false when already at that end.
    function scrollBy(dy, smooth) {
        const from = glide.running ? glide.to : flickable.contentY
        return scrollTo(from + dy, smooth)
    }
    function scrollTo(y, smooth) {
        const to = Math.max(top, Math.min(bottom, y))
        if (Math.abs(to - flickable.contentY) < 0.5 && !glide.running)
            return false
        flickable.cancelFlick()
        glide.stop()
        if (smooth) {
            glide.from = flickable.contentY
            glide.to = to
            glide.start()
        } else {
            flickable.contentY = to
        }
        scrolled()
        return true
    }
    function scrollToTop() { return scrollTo(top, true) }
    function scrollToEnd() { return scrollTo(bottom, true) }
    // One page, keeping a line of the previous page in sight.
    function scrollPage(pages) { return scrollBy(pages * Math.max(lineHeight, flickable.height - 3 * lineHeight), true) }

    onWheel: (event) => {
        let moved
        if (event.pixelDelta.y !== 0)
            moved = scrollBy(-event.pixelDelta.y, false)
        else if (event.angleDelta.y !== 0)
            moved = scrollBy(-event.angleDelta.y / 120 * Qt.styleHints.wheelScrollLines * lineHeight, true)
        // At an end (or nothing to scroll), let an outer view have the event.
        event.accepted = moved === true
    }

    property NumberAnimation glide: NumberAnimation {
        target: handler.flickable
        property: "contentY"
        duration: 140
        easing.type: Easing.OutCubic
    }
}
