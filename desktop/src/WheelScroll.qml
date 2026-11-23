import QtQuick

// Desktop scrolling for a Flickable, ListView or GridView. Declare it inside the view
// (`WheelScroll { flickable: myView }`). Qt's own wheel handling turns every event into a
// flick with velocity: a notch moves a varying distance, quick notches don't add up and a
// touchpad lags behind the fingers.
//
// This helper applies contentY instantly (Chrome-style — no glide that fights stacked
// events). Touchpad pixelDelta is scaled up so trackpads feel native; mouse notches move
// a fixed Chrome-sized step. Wayland often delivers touchpad motion as fine-grained
// angleDelta only — those are applied instantly too so they follow the fingers.
// scrollBy/scrollTo serve the keyboard. `scrolled` fires on every move it makes.
// The `smooth` argument is kept for call-site compatibility but is ignored: animation
// made rapid wheels feel sluggish.
WheelHandler {
    id: handler
    required property Flickable flickable
    property real lineHeight: 40
    // Touchpad: raw pixelDelta feels slow inside Flickable / on scaled Wayland; 2.5×
    // tracks closer to Chrome. Mouse notches floor at ~100 px so one tick is a real step.
    property real pixelScale: 2.5
    property real wheelStepPx: Math.max(lineHeight * Math.max(1, Qt.styleHints.wheelScrollLines), 100)
    signal scrolled()

    // Parent is the Flickable; null target means handle events for that parent.
    target: null
    acceptedDevices: PointerDevice.Mouse | PointerDevice.TouchPad

    readonly property real top: flickable.originY
    readonly property real bottom: Math.max(top, flickable.originY + flickable.contentHeight - flickable.height)

    // Moves by dy pixels (positive = down); false when already at that end.
    // `smooth` is accepted but ignored — scrolling is always instant.
    function scrollBy(dy, smooth) {
        return scrollTo(flickable.contentY + dy, smooth)
    }
    function scrollTo(y, smooth) {
        const to = Math.max(top, Math.min(bottom, y))
        if (Math.abs(to - flickable.contentY) < 0.5)
            return false
        flickable.cancelFlick()
        flickable.contentY = to
        scrolled()
        return true
    }
    function scrollToTop() { return scrollTo(top, false) }
    function scrollToEnd() { return scrollTo(bottom, false) }
    // One page, keeping a line of the previous page in sight.
    function scrollPage(pages) { return scrollBy(pages * Math.max(lineHeight, flickable.height - 3 * lineHeight), false) }

    onWheel: (event) => {
        let dy = 0
        if (event.pixelDelta.y !== 0) {
            // High-precision touchpad / Magic Mouse: follow the fingers at browser speed.
            dy = -event.pixelDelta.y * pixelScale
        } else if (event.angleDelta.y !== 0) {
            // Discrete mouse notch, or Wayland touchpad that only sends angleDelta.
            dy = -event.angleDelta.y / 120 * wheelStepPx
        } else {
            return
        }
        // Instant contentY — no NumberAnimation. Momentum phases (after finger lift)
        // arrive as more wheel events and are applied the same way.
        const moved = scrollBy(dy, false)
        // At an end (or nothing to scroll), let an outer view have the event.
        event.accepted = moved === true
    }
}
