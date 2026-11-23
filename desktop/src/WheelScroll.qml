import QtQuick

// Desktop scrolling for a Flickable / ListView / GridView:
//   WheelScroll { flickable: myView }
//
// MUST be declared as a direct child of the Flickable so this handler's parent
// (event scope) is the Flickable viewport. WheelHandler has no default child list,
// so Timer / Connections are declared as properties.
//
// Touchpad:
//   • Two-finger drag follows fingers with lively response (pixelScale).
//   • Soft rubber-band overshoot at the ends with spring-back rebound.
//   • Fast flick release coasts smoothly (kinetic deceleration via Flickable.flick),
//     where faster flick → longer/faster coast.
//   • Touching the touchpad during coast immediately halts the glide and tracks fingers.
//   • Ignores compositor ScrollMomentum frames so they cannot kill or fight our flick.
// Mouse: discrete notches (wheelStepPx).
WheelHandler {
    id: root

    required property Flickable flickable
    property real lineHeight: 40
    property real wheelStepPx: Math.max(lineHeight * Math.max(1, Qt.styleHints.wheelScrollLines), 120)
    property real pixelScale: 1.55
    property real flingBoost: 2.4
    property real overshootPx: 96
    signal scrolled()

    // Event scope = parent Flickable content viewport. target null = we handle in onWheel.
    target: null
    acceptedDevices: PointerDevice.Mouse | PointerDevice.TouchPad
    activeTimeout: 100

    readonly property real scrollTop: flickable ? flickable.originY : 0
    readonly property real scrollBottom: flickable ? Math.max(scrollTop, flickable.originY + flickable.contentHeight - flickable.height) : 0

    property bool inTouchpadGesture: false
    property bool coasting: false
    property real peakVelocityY: 0
    property real lastVelocityY: 0
    property double lastEventMs: 0
    property var samples: []

    // Timer as a property (not a child) — WheelHandler has no default child list.
    property Timer coastTimer: Timer {
        interval: 40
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
        flickable.flickDeceleration = 750
        flickable.maximumFlickVelocity = 12000
    }

    function clampY(y) {
        return Math.max(scrollTop, Math.min(scrollBottom, y))
    }

    function scrollBy(dy, smooth) {
        if (inTouchpadGesture) {
            const maxOver = Math.min(overshootPx, Math.max(48, flickable.height * 0.15))
            if (flickable.contentY < scrollTop && dy < 0) {
                const resistance = Math.max(0.15, 0.45 * (1 - (scrollTop - flickable.contentY) / maxOver))
                dy = dy * resistance
            } else if (flickable.contentY > scrollBottom && dy > 0) {
                const resistance = Math.max(0.15, 0.45 * (1 - (flickable.contentY - scrollBottom) / maxOver))
                dy = dy * resistance
            }
            const nextY = Math.max(scrollTop - maxOver, Math.min(scrollBottom + maxOver, flickable.contentY + dy))
            return scrollToRaw(nextY, smooth)
        }
        return scrollTo(flickable.contentY + dy, smooth)
    }

    function scrollTo(y, smooth) {
        return scrollToRaw(clampY(y), smooth)
    }

    function scrollToRaw(to, smooth) {
        if (Math.abs(to - flickable.contentY) < 0.01)
            return false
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
        if (flickable && (flickable.contentY < scrollTop - 0.5 || flickable.contentY > scrollBottom + 0.5))
            flickable.returnToBounds()
    }

    function noteSample(dy) {
        const now = Date.now()
        if (lastEventMs > 0) {
            const dt = Math.max(0.004, (now - lastEventMs) / 1000)
            const instant = dy / dt
            lastVelocityY = instant
            if (Math.sign(instant) !== Math.sign(peakVelocityY))
                peakVelocityY = instant
            else if (Math.abs(instant) > Math.abs(peakVelocityY))
                peakVelocityY = instant
            samples = samples.concat([{ t: now, dy: dy }]).filter(s => now - s.t <= 80)
        }
        lastEventMs = now
    }

    function releaseVelocity() {
        if (samples.length >= 2) {
            const first = samples[0]
            const last = samples[samples.length - 1]
            const dt = Math.max(0.008, (last.t - first.t) / 1000)
            let sum = 0
            for (let i = 0; i < samples.length; i++)
                sum += samples[i].dy
            const windowV = sum / dt
            if (Math.abs(windowV) < 80)
                return 0
            if (Math.sign(peakVelocityY) === Math.sign(windowV) && Math.abs(peakVelocityY) > Math.abs(windowV))
                return windowV * 0.35 + peakVelocityY * 0.65
            return windowV
        }
        return (Math.abs(peakVelocityY) >= 80) ? peakVelocityY : 0
    }

    function beginCoast() {
        if (coasting && samples.length === 0)
            return

        const v = releaseVelocity()
        inTouchpadGesture = false
        samples = []
        lastEventMs = 0
        peakVelocityY = 0
        lastVelocityY = 0

        // If stretched past bounds, spring back smoothly instead of flinging further
        if (flickable.contentY < scrollTop - 0.5 || flickable.contentY > scrollBottom + 0.5) {
            coasting = false
            flickable.returnToBounds()
            return
        }

        if (Math.abs(v) < 180) {
            coasting = false
            return
        }

        // v > 0 means moving down (contentY increasing). If at bottom, do not fling further.
        if (flickable.contentY >= scrollBottom - 0.5 && v > 0) {
            coasting = false
            return
        }
        // v < 0 means moving up (contentY decreasing). If at top, do not fling further.
        if (flickable.contentY <= scrollTop + 0.5 && v < 0) {
            coasting = false
            return
        }

        coasting = true
        // In Qt Quick Flickable.flick(xVelocity, yVelocity):
        // Negative yVelocity drives contentY upwards (increasing contentY, scrolling down).
        // Positive yVelocity drives contentY downwards (decreasing contentY, scrolling up).
        // Therefore yVelocity must be -v * flingBoost.
        flickable.flick(0, -v * flingBoost)
    }

    function isTouchpadEvent(event) {
        if (event.device && event.device.type === PointerDevice.TouchPad)
            return true
        if (event.pixelDelta && (event.pixelDelta.y !== 0 || event.pixelDelta.x !== 0))
            return true
        if (event.phase !== undefined && event.phase !== Qt.NoScrollPhase)
            return true
        return false
    }

    onWheel: (event) => {
        const touchpad = isTouchpadEvent(event)

        if (touchpad) {
            // Compositor-generated momentum tail: we drive kinetic coast ourselves, so ignore
            if (event.phase === Qt.ScrollMomentum) {
                event.accepted = true
                return
            }

            // Finger touch-down or renewed gesture interrupts any active coast immediately
            if (event.phase === Qt.ScrollBegin || (coasting && !inTouchpadGesture && event.phase !== Qt.ScrollEnd)) {
                coasting = false
                inTouchpadGesture = true
                peakVelocityY = 0
                lastVelocityY = 0
                lastEventMs = 0
                samples = []
                flickable.cancelFlick()
                coastTimer.stop()
            }

            let dy = 0
            if (event.pixelDelta.y !== 0)
                dy = -event.pixelDelta.y * pixelScale * (event.inverted ? -1 : 1)
            else if (event.angleDelta.y !== 0)
                dy = -event.angleDelta.y / 8 * pixelScale * (event.inverted ? -1 : 1)
            else {
                event.accepted = inTouchpadGesture || event.phase !== Qt.NoScrollPhase
                if (event.phase === Qt.ScrollEnd) {
                    coastTimer.stop()
                    beginCoast()
                }
                return
            }

            coasting = false
            inTouchpadGesture = true
            scrollBy(dy, false)
            noteSample(dy)

            if (event.phase === Qt.ScrollEnd) {
                coastTimer.stop()
                beginCoast()
            } else {
                coastTimer.restart()
            }
            event.accepted = true
            return
        }

        // Mouse wheel notch — discrete step, no kinetic coast
        endGesture()
        if (event.angleDelta.y === 0)
            return
        const dy = -event.angleDelta.y / 120 * wheelStepPx * (event.inverted ? -1 : 1)
        event.accepted = scrollBy(dy, false) === true
    }

    // Connections must be a property — WheelHandler has no default child list.
    property Connections flickConnections: Connections {
        target: root.flickable
        function onMovementEnded() {
            root.coasting = false
            if (root.flickable && (root.flickable.contentY < root.scrollTop - 0.5 || root.flickable.contentY > root.scrollBottom + 0.5))
                root.flickable.returnToBounds()
        }
        function onFlickEnded() {
            root.coasting = false
            if (root.flickable && (root.flickable.contentY < root.scrollTop - 0.5 || root.flickable.contentY > root.scrollBottom + 0.5))
                root.flickable.returnToBounds()
        }
    }
}
