import QtQuick

// Desktop scrolling for a Flickable, ListView or GridView. Declare it inside the view
// (`WheelScroll { flickable: myView }`).
//
// Qt's built-in wheel path turns every tick into a velocity flick, so touchpads fight
// themselves mid-gesture. We take over:
//
//   • Touchpad (pixelDelta, ScrollPhase, or fine angleDelta): move content 1:1 with the
//     fingers (compositor already applied acceleration — no hard-coded gain), sample
//     velocity, then Flickable.flick() on finger-up so it coasts like a browser / Android.
//   • Mouse wheel (NoScrollPhase + coarse angleDelta): one notch ≈ wheelStepPx, instant.
//
// scrollBy/scrollTo serve the keyboard. `scrolled` fires on every move we make.
// The `smooth` argument is kept for call-site compatibility.
Item {
    id: root
    // Zero-size overlay; parent is the Flickable / ListView.
    width: 0
    height: 0

    required property Flickable flickable
    property real lineHeight: 40
    // Only used for discrete mouse notches. Touchpads ignore this and track 1:1.
    property real wheelStepPx: Math.max(lineHeight * Math.max(1, Qt.styleHints.wheelScrollLines), 100)
    // Kept so older call sites that set pixelScale still load; touchpad path no longer uses it.
    property real pixelScale: 1.0
    signal scrolled()

    // Named scrollTop/scrollBottom — Item already has a final `top` anchor property.
    readonly property real scrollTop: flickable.originY
    readonly property real scrollBottom: Math.max(scrollTop, flickable.originY + flickable.contentHeight - flickable.height)

    // contentY velocity sample (px/s), positive = scrolling down (contentY increasing).
    property real velocityY: 0
    property double lastEventMs: 0
    property bool inTouchpadGesture: false

    // Browser / file-manager coast: after the last touchpad frame, fling with the
    // sampled velocity. Short delay so ScrollEnd (if any) can fire first.
    Timer {
        id: coastTimer
        interval: 48
        repeat: false
        onTriggered: root.coast()
    }

    Component.onCompleted: tuneFlickable()
    onFlickableChanged: tuneFlickable()

    function tuneFlickable() {
        if (!flickable)
            return
        // Sub-pixel motion — integer snapping feels "stepped" on a touchpad.
        flickable.pixelAligned = false
        // Longer, softer deceleration (lower = coasts farther). Defaults feel abrupt.
        if (flickable.flickDeceleration > 1800 || flickable.flickDeceleration <= 0)
            flickable.flickDeceleration = 1500
        if (flickable.maximumFlickVelocity < 5000)
            flickable.maximumFlickVelocity = 5000
    }

    function clampY(y) {
        return Math.max(scrollTop, Math.min(scrollBottom, y))
    }

    // Moves by dy pixels (positive = down); false when already at that end.
    function scrollBy(dy, smooth) {
        return scrollTo(flickable.contentY + dy, smooth)
    }
    function scrollTo(y, smooth) {
        const to = clampY(y)
        if (Math.abs(to - flickable.contentY) < 0.01)
            return false
        flickable.cancelFlick()
        flickable.contentY = to
        scrolled()
        return true
    }
    function scrollToTop() { return scrollTo(scrollTop, false) }
    function scrollToEnd() { return scrollTo(scrollBottom, false) }
    function scrollPage(pages) {
        return scrollBy(pages * Math.max(lineHeight, flickable.height - 3 * lineHeight), false)
    }

    function noteVelocity(dy, continuous) {
        const now = Date.now()
        if (continuous && lastEventMs > 0) {
            const dt = Math.max(0.004, (now - lastEventMs) / 1000) // seconds, floor ~4 ms
            const instant = dy / dt
            // Light EMA so a single noisy frame does not launch a wild fling.
            velocityY = velocityY * 0.55 + instant * 0.45
        } else if (!continuous) {
            velocityY = 0
        }
        lastEventMs = now
    }

    function coast() {
        inTouchpadGesture = false
        const v = velocityY
        velocityY = 0
        lastEventMs = 0
        // Ignore tiny leftover motion (finger stopped).
        if (Math.abs(v) < 120)
            return
        if (flickable.contentY <= scrollTop + 0.5 && v < 0)
            return
        if (flickable.contentY >= scrollBottom - 0.5 && v > 0)
            return
        // flick yVelocity moves contentY in the same sign (positive → scroll down).
        flickable.flick(0, v)
    }

    function isTouchpadEvent(event) {
        if (event.device && event.device.type === PointerDevice.TouchPad)
            return true
        if (event.pixelDelta && event.pixelDelta.y !== 0)
            return true
        // Wayland often tags the gesture with a scroll phase even when pixelDelta
        // rounds to 0 for a frame (Qt QTBUG-149567 class of events).
        if (event.phase !== undefined && event.phase !== Qt.NoScrollPhase)
            return true
        return false
    }

    WheelHandler {
        id: handler
        // Parent Item sits in the Flickable; null target → handle for that parent.
        target: null
        acceptedDevices: PointerDevice.Mouse | PointerDevice.TouchPad
        // Keep active across gaps between touchpad frames so one gesture stays continuous.
        activeTimeout: 80

        onWheel: (event) => {
            const touchpad = root.isTouchpadEvent(event)
            let dy = 0

            if (touchpad) {
                if (event.phase === Qt.ScrollBegin) {
                    root.inTouchpadGesture = true
                    root.velocityY = 0
                    root.lastEventMs = 0
                    root.flickable.cancelFlick()
                    coastTimer.stop()
                }

                // Prefer real pixels. When a frame rounds pixelDelta to 0 but angleDelta
                // still carries the motion (Wayland/Cocoa), use a gentle angle→px mapping
                // — NOT the mouse notch size, which feels hard-coded on a pad.
                if (event.pixelDelta.y !== 0) {
                    dy = -event.pixelDelta.y * (event.inverted ? -1 : 1)
                } else if (event.angleDelta.y !== 0) {
                    // angleDelta is 1/8 degree units; /8 ≈ pixels on many pads.
                    dy = -event.angleDelta.y / 8 * (event.inverted ? -1 : 1)
                } else {
                    // Zero-pixel frame inside a gesture: still accept so Flickable does not
                    // start its own mid-gesture flick.
                    event.accepted = root.inTouchpadGesture || event.phase !== Qt.NoScrollPhase
                    if (event.phase === Qt.ScrollEnd)
                        root.coast()
                    return
                }

                const moved = root.scrollBy(dy, false)
                root.noteVelocity(dy, true)
                root.inTouchpadGesture = true

                if (event.phase === Qt.ScrollEnd) {
                    coastTimer.stop()
                    root.coast()
                } else {
                    // No ScrollEnd on some compositors — coast shortly after the last frame.
                    coastTimer.restart()
                }
                event.accepted = moved === true || root.inTouchpadGesture
                return
            }

            // Discrete mouse wheel notch.
            coastTimer.stop()
            root.velocityY = 0
            root.lastEventMs = 0
            root.inTouchpadGesture = false
            if (event.angleDelta.y === 0)
                return
            dy = -event.angleDelta.y / 120 * root.wheelStepPx * (event.inverted ? -1 : 1)
            const moved = root.scrollBy(dy, false)
            event.accepted = moved === true
        }
    }
}
