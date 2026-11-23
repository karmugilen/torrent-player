import QtQuick

// Desktop scrolling for a Flickable / ListView / GridView:
//   WheelScroll { flickable: myView }
//
// Touchpad goal (Android / browser):
//   • Fingers down  → content follows at a lively pace
//   • Fingers up    → keep coasting; faster flick ⇒ longer/faster coast
//   • Edge          → brief overshoot then spring back (Flickable rebound)
//
// Wayland often sends a slow "momentum" tail after lift. We ignore that tail and
// drive coast ourselves from the peak finger velocity, otherwise the fling dies
// the moment you let go (the sticky stop the user reported).
Item {
    id: root
    width: 0
    height: 0

    required property Flickable flickable
    property real lineHeight: 40
    property real wheelStepPx: Math.max(lineHeight * Math.max(1, Qt.styleHints.wheelScrollLines), 120)
    // Lively but not wild — compositor already accelerates the pad.
    property real pixelScale: 1.55
    // How hard a flick launches the coast (Android lists fling strongly).
    property real flingBoost: 2.4
    signal scrolled()

    readonly property real scrollTop: flickable.originY
    readonly property real scrollBottom: Math.max(scrollTop, flickable.originY + flickable.contentHeight - flickable.height)

    property bool inTouchpadGesture: false
    property bool coasting: false
    // Peak |contentY velocity| (px/s) seen during the current finger gesture.
    property real peakVelocityY: 0
    property real lastVelocityY: 0
    property double lastEventMs: 0
    // Recent samples for a short velocity window (last ~70 ms of real motion).
    property var samples: []

    Timer {
        id: coastTimer
        interval: 32
        repeat: false
        onTriggered: root.beginCoast()
    }

    Component.onCompleted: tuneFlickable()
    onFlickableChanged: tuneFlickable()

    function tuneFlickable() {
        if (!flickable)
            return
        flickable.pixelAligned = false
        flickable.boundsBehavior = Flickable.DragAndOvershootBounds
        // Floaty coast (lower = glides longer).
        flickable.flickDeceleration = 700
        flickable.maximumFlickVelocity = 12000
    }

    function clampY(y) {
        return Math.max(scrollTop, Math.min(scrollBottom, y))
    }

    function scrollBy(dy, smooth) {
        return scrollTo(flickable.contentY + dy, smooth)
    }
    function scrollTo(y, smooth) {
        const to = clampY(y)
        if (Math.abs(to - flickable.contentY) < 0.01)
            return false
        // Only cancel an in-flight fling when the user is actively dragging again.
        if (!coasting)
            flickable.cancelFlick()
        flickable.contentY = to
        scrolled()
        return true
    }
    function scrollToTop() {
        endGesture()
        return scrollTo(scrollTop, false)
    }
    function scrollToEnd() {
        endGesture()
        return scrollTo(scrollBottom, false)
    }
    function scrollPage(pages) {
        endGesture()
        return scrollBy(pages * Math.max(lineHeight, flickable.height - 3 * lineHeight), false)
    }

    function endGesture() {
        inTouchpadGesture = false
        coasting = false
        peakVelocityY = 0
        lastVelocityY = 0
        lastEventMs = 0
        samples = []
        coastTimer.stop()
    }

    function noteSample(dy) {
        const now = Date.now()
        if (lastEventMs > 0) {
            const dt = Math.max(0.004, (now - lastEventMs) / 1000)
            const instant = dy / dt
            lastVelocityY = instant
            if (Math.abs(instant) > Math.abs(peakVelocityY))
                peakVelocityY = instant
            // Keep ~70 ms of samples for a release-velocity estimate.
            samples = samples.concat([{ t: now, dy: dy }]).filter(s => now - s.t <= 70)
        }
        lastEventMs = now
    }

    function releaseVelocity() {
        // Prefer the last 70 ms of finger motion (ignores a final near-zero frame).
        if (samples.length >= 2) {
            const first = samples[0]
            const last = samples[samples.length - 1]
            const dt = Math.max(0.008, (last.t - first.t) / 1000)
            let sum = 0
            for (let i = 0; i < samples.length; i++)
                sum += samples[i].dy
            const windowV = sum / dt
            // Blend window with peak so a sharp flick still launches hard.
            if (Math.abs(peakVelocityY) > Math.abs(windowV))
                return windowV * 0.35 + peakVelocityY * 0.65
            return windowV
        }
        return peakVelocityY || lastVelocityY
    }

    function beginCoast() {
        if (!inTouchpadGesture && !coasting) {
            // Already cleared.
        }
        const v = releaseVelocity()
        inTouchpadGesture = false
        samples = []
        lastEventMs = 0
        peakVelocityY = 0
        lastVelocityY = 0

        if (Math.abs(v) < 200) {
            coasting = false
            if (flickable.contentY < scrollTop - 0.5 || flickable.contentY > scrollBottom + 0.5)
                flickable.returnToBounds()
            return
        }
        if (flickable.contentY <= scrollTop + 0.5 && v < 0) {
            coasting = false
            return
        }
        if (flickable.contentY >= scrollBottom - 0.5 && v > 0) {
            coasting = false
            return
        }

        coasting = true
        // Positive v → contentY increases (scroll down). Boost so flick speed
        // tracks how hard the user flicked.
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

    function isCompositorMomentum(event) {
        // After finger-up, many compositors send ScrollMomentum frames. Driving
        // those as absolute contentY kills our fling and feels sticky.
        return event.phase === Qt.ScrollMomentum
    }

    WheelHandler {
        id: handler
        target: null
        acceptedDevices: PointerDevice.Mouse | PointerDevice.TouchPad
        activeTimeout: 100

        onWheel: (event) => {
            const touchpad = root.isTouchpadEvent(event)

            if (touchpad) {
                // Compositor momentum: we own the coast — swallow and keep flicking.
                if (root.isCompositorMomentum(event) || (root.coasting && event.phase === Qt.NoScrollPhase && event.pixelDelta.y !== 0 && !root.inTouchpadGesture)) {
                    event.accepted = true
                    return
                }

                if (event.phase === Qt.ScrollBegin) {
                    root.coasting = false
                    root.inTouchpadGesture = true
                    root.peakVelocityY = 0
                    root.lastVelocityY = 0
                    root.lastEventMs = 0
                    root.samples = []
                    root.flickable.cancelFlick()
                    coastTimer.stop()
                }

                let dy = 0
                if (event.pixelDelta.y !== 0)
                    dy = -event.pixelDelta.y * root.pixelScale * (event.inverted ? -1 : 1)
                else if (event.angleDelta.y !== 0)
                    dy = -event.angleDelta.y / 8 * root.pixelScale * (event.inverted ? -1 : 1)
                else {
                    event.accepted = root.inTouchpadGesture || event.phase !== Qt.NoScrollPhase
                    if (event.phase === Qt.ScrollEnd) {
                        coastTimer.stop()
                        root.beginCoast()
                    }
                    return
                }

                // Finger still down: track 1:1 (with gain). Do not treat as coasting.
                root.coasting = false
                root.inTouchpadGesture = true
                root.scrollBy(dy, false)
                root.noteSample(dy)

                if (event.phase === Qt.ScrollEnd) {
                    coastTimer.stop()
                    root.beginCoast()
                } else {
                    coastTimer.restart()
                }
                event.accepted = true
                return
            }

            // Mouse wheel notch — no kinetic coast.
            root.endGesture()
            if (event.angleDelta.y === 0)
                return
            const dy = -event.angleDelta.y / 120 * root.wheelStepPx * (event.inverted ? -1 : 1)
            event.accepted = root.scrollBy(dy, false) === true
        }
    }

    // When the fling finishes (or is canceled by a new gesture), clear the flag.
    Connections {
        target: root.flickable
        function onMovementEnded() { root.coasting = false }
        function onFlickEnded() { root.coasting = false }
    }
}
