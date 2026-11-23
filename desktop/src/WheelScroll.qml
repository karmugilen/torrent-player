import QtQuick

// Desktop scrolling for a Flickable, ListView or GridView. Declare it inside the view
// (`WheelScroll { flickable: myView }`). Qt's own wheel handling turns every event into a
// flick with velocity: a notch moves a varying distance, quick notches don't add up and a
// touchpad lags behind the fingers. Here a wheel notch moves about a Chrome-sized step
// (notches add up with a very short glide), and a touchpad's pixel deltas move ~1.5:1 so
// trackpads feel as fast as the browser. scrollBy/scrollTo serve the keyboard.
// `scrolled` fires on every move it makes.
WheelHandler {
    id: handler
    required property Flickable flickable
    property real lineHeight: 40
    // Chrome-like multipliers: touchpads feel slow at raw 1:1 inside Flickable; mouse
    // notches use at least ~100 px so one tick is a real step, not a crawl.
    property real pixelScale: 1.5
    property real wheelStepPx: Math.max(lineHeight * Math.max(1, Qt.styleHints.wheelScrollLines), 100)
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
    function scrollToTop() { return scrollTo(top, false) }
    function scrollToEnd() { return scrollTo(bottom, false) }
    // One page, keeping a line of the previous page in sight.
    function scrollPage(pages) { return scrollBy(pages * Math.max(lineHeight, flickable.height - 3 * lineHeight), false) }

    onWheel: (event) => {
        let moved
        if (event.pixelDelta.y !== 0)
            // High-precision touchpad / Magic Mouse: follow the fingers, sped up to feel native.
            moved = scrollBy(-event.pixelDelta.y * pixelScale, false)
        else if (event.angleDelta.y !== 0)
            // Discrete mouse wheel: one notch ≈ wheelStepPx (Chrome-ish), tiny glide only.
            moved = scrollBy(-event.angleDelta.y / 120 * wheelStepPx, true)
        // At an end (or nothing to scroll), let an outer view have the event.
        event.accepted = moved === true
    }

    property NumberAnimation glide: NumberAnimation {
        target: handler.flickable
        property: "contentY"
        // Short enough that stacked notches stay snappy (was 140 ms and felt sluggish).
        duration: 50
        easing.type: Easing.OutCubic
    }
}
