import QtQuick

// Desktop scrolling for a Flickable / ListView / GridView:
//   WheelScroll { flickable: myView }
//
// MUST be declared as a direct child of the Flickable so this handler's parent
// (event scope) is the full viewport. A zero-size wrapper Item broke delivery —
// wheel events never reached us and Qt's sticky default scroll ran instead.
//
// Touchpad: follow fingers, then coast with Flickable.flick from peak/release
// velocity (faster flick → faster coast). Ignore compositor ScrollMomentum so
// it cannot cancel our fling. Mouse: discrete notches.
WheelHandler {
    id: root

    required property Flickable flickable
    property real lineHeight: 40
    property real wheelStepPx: Math.max(lineHeight * Math.max(1, Qt.styleHints.wheelScrollLines), 120)
    property real pixelScale: 1.55
    property real flingBoost: 2.4
    signal scrolled()

    // Event scope = parent Flickable (full viewport). target null = we only use onWheel.
    target: null
    acceptedDevices: PointerDevice.Mouse | PointerDevice.TouchPad
    activeTimeout: 100

    readonly property real scrollTop: flickable.originY
    readonly property real scrollBottom: Math.max(scrollTop, flickable.originY + flickable.contentHeight - flickable.height)

    property bool inTouchpadGesture: false
    property bool coasting: false
    property real peakVelocityY: 0
    property real lastVelocityY: 0
    property double lastEventMs: 0
    property var samples: []

    // Timer as a property (not a child) — WheelHandler has no default child list.
    property Timer coastTimer: Timer {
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
            samples = samples.concat([{ t: now, dy: dy }]).filter(s => now - s.t <= 70)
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
            if (Math.abs(peakVelocityY) > Math.abs(windowV))
                return windowV * 0.35 + peakVelocityY * 0.65
            return windowV
        }
        return peakVelocityY || lastVelocityY
    }

    function beginCoast() {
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

    onWheel: (event) => {
        const touchpad = isTouchpadEvent(event)

        if (touchpad) {
            if (event.phase === Qt.ScrollMomentum || (coasting && !inTouchpadGesture)) {
                event.accepted = true
                return
            }

            if (event.phase === Qt.ScrollBegin) {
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

        endGesture()
        if (event.angleDelta.y === 0)
            return
        const dy = -event.angleDelta.y / 120 * wheelStepPx * (event.inverted ? -1 : 1)
        event.accepted = scrollBy(dy, false) === true
    }

    // Connections must be a property — WheelHandler has no default child list.
    property Connections flickConnections: Connections {
        target: root.flickable
        function onMovementEnded() { root.coasting = false }
        function onFlickEnded() { root.coasting = false }
    }
}
