import QtQuick

// Desktop scrolling for a Flickable, ListView or GridView. Declare it inside the view
// (`WheelScroll { flickable: myView }`).
//
// Touchpad: follow the fingers with a modest gain, allow Android-style edge bounce
// (overshoot + spring back), then fling with boosted velocity so a swipe keeps
// coasting. Mouse: discrete notches. Keyboard uses scrollBy/scrollTo.
Item {
    id: root
    width: 0
    height: 0

    required property Flickable flickable
    property real lineHeight: 40
    property real wheelStepPx: Math.max(lineHeight * Math.max(1, Qt.styleHints.wheelScrollLines), 120)
    // Touchpad gain on top of compositor acceleration (1.0 felt slow; ~1.7 is closer
    // to Chrome / Android list speed on a laptop pad).
    property real pixelScale: 1.7
    // Multiply sampled velocity when starting the coast fling (Android lists fling hard).
    property real flingBoost: 1.85
    // How far past the ends the content may stretch during a gesture (px).
    property real overshootPx: 96
    signal scrolled()

    readonly property real scrollTop: flickable.originY
    readonly property real scrollBottom: Math.max(scrollTop, flickable.originY + flickable.contentHeight - flickable.height)

    property real velocityY: 0
    property double lastEventMs: 0
    property bool inTouchpadGesture: false

    Timer {
        id: coastTimer
        interval: 40
        repeat: false
        onTriggered: root.coast()
    }

    Component.onCompleted: tuneFlickable()
    onFlickableChanged: tuneFlickable()

    function tuneFlickable() {
        if (!flickable)
            return
        flickable.pixelAligned = false
        // Android / Material lists: bounce at the ends, then spring back.
        flickable.boundsBehavior = Flickable.DragAndOvershootBounds
        // Lower deceleration = longer coast after a swipe.
        flickable.flickDeceleration = 950
        flickable.maximumFlickVelocity = 9000
    }

    function clampY(y) {
        return Math.max(scrollTop, Math.min(scrollBottom, y))
    }

    // Soft clamp: during a touchpad swipe, allow a rubber-band overshoot.
    function softClampY(y) {
        if (!inTouchpadGesture)
            return clampY(y)
        const maxOver = Math.min(overshootPx, Math.max(48, flickable.height * 0.12))
        return Math.max(scrollTop - maxOver, Math.min(scrollBottom + maxOver, y))
    }

    function scrollBy(dy, smooth) {
        return scrollTo(flickable.contentY + dy, smooth)
    }
    function scrollTo(y, smooth) {
        const to = softClampY(y)
        if (Math.abs(to - flickable.contentY) < 0.01)
            return false
        flickable.cancelFlick()
        flickable.contentY = to
        scrolled()
        return true
    }
    function scrollToTop() {
        inTouchpadGesture = false
        return scrollTo(scrollTop, false)
    }
    function scrollToEnd() {
        inTouchpadGesture = false
        return scrollTo(scrollBottom, false)
    }
    function scrollPage(pages) {
        inTouchpadGesture = false
        return scrollBy(pages * Math.max(lineHeight, flickable.height - 3 * lineHeight), false)
    }

    function noteVelocity(dy, continuous) {
        const now = Date.now()
        if (continuous && lastEventMs > 0) {
            const dt = Math.max(0.004, (now - lastEventMs) / 1000)
            const instant = dy / dt
            // Prefer recent motion so a fast swipe launches a strong fling.
            velocityY = velocityY * 0.4 + instant * 0.6
        } else if (!continuous) {
            velocityY = 0
        }
        lastEventMs = now
    }

    function springBackIfNeeded() {
        const y = flickable.contentY
        if (y >= scrollTop - 0.5 && y <= scrollBottom + 0.5)
            return false
        // Built-in rebound for DragAndOvershootBounds.
        flickable.returnToBounds()
        scrolled()
        return true
    }

    function coast() {
        inTouchpadGesture = false
        const v = velocityY
        velocityY = 0
        lastEventMs = 0

        if (springBackIfNeeded())
            return

        if (Math.abs(v) < 90)
            return
        if (flickable.contentY <= scrollTop + 0.5 && v < 0)
            return
        if (flickable.contentY >= scrollBottom - 0.5 && v > 0)
            return
        // Boosted fling — Android RecyclerView style swipe coast.
        flickable.flick(0, v * flingBoost)
    }

    function isTouchpadEvent(event) {
        if (event.device && event.device.type === PointerDevice.TouchPad)
            return true
        if (event.pixelDelta && event.pixelDelta.y !== 0)
            return true
        if (event.phase !== undefined && event.phase !== Qt.NoScrollPhase)
            return true
        return false
    }

    WheelHandler {
        id: handler
        target: null
        acceptedDevices: PointerDevice.Mouse | PointerDevice.TouchPad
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

                if (event.pixelDelta.y !== 0) {
                    dy = -event.pixelDelta.y * root.pixelScale * (event.inverted ? -1 : 1)
                } else if (event.angleDelta.y !== 0) {
                    // angleDelta /8 ≈ px; then same gain as pixel path.
                    dy = -event.angleDelta.y / 8 * root.pixelScale * (event.inverted ? -1 : 1)
                } else {
                    event.accepted = root.inTouchpadGesture || event.phase !== Qt.NoScrollPhase
                    if (event.phase === Qt.ScrollEnd)
                        root.coast()
                    return
                }

                // Always accept during a gesture so overscroll bounce frames still land.
                root.scrollBy(dy, false)
                root.noteVelocity(dy, true)
                root.inTouchpadGesture = true

                if (event.phase === Qt.ScrollEnd) {
                    coastTimer.stop()
                    root.coast()
                } else {
                    coastTimer.restart()
                }
                event.accepted = true
                return
            }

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
