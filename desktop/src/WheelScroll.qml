import QtQuick

// Desktop scrolling for Flickable / ListView / GridView:
//   WheelScroll { flickable: myView }
//
// Direct child of the Flickable (event scope = viewport). Helpers are properties
// because WheelHandler has no default child list.
//
// Why this exists: on Hyprland/Wayland, Qt often delivers touchpad scroll as
// sparse angleDelta notches (~120) with 50–150 ms gaps and little/no
// ScrollMomentum. Setting contentY only on those events looks like
// jump → freeze → jump. We keep a small velocity integrator at ~120 Hz that:
//   • applies each event immediately (responsive)
//   • fills gaps between events with decaying velocity (smooth)
//   • coasts after finger-up (natural)
// Mouse notches stay discrete steps with no coast.
WheelHandler {
    id: root

    required property Flickable flickable
    readonly property bool isWayland: Qt.platform.pluginName.startsWith("wayland")
    readonly property bool nativeTouchpad: Qt.platform.os === "osx" || Qt.platform.os === "windows"
    property real lineHeight: 40
    property real wheelStepPx: Math.max(lineHeight * Math.max(1, Qt.styleHints.wheelScrollLines), 120)
    // Extra gain for touchpad on Wayland only. macOS and Windows Precision Touchpads
    // deliver native 1:1 pixel deltas and OS momentum, so scaling/integrating would double-scroll.
    property real pixelScale: isWayland ? 1.6 : 1.0
    // px/s² friction while coasting / filling gaps (higher = shorter coast).
    property real friction: 5200
    property real minVelocity: 40
    property real maxVelocity: 14000
    signal scrolled()

    target: null
    acceptedDevices: PointerDevice.Mouse | PointerDevice.TouchPad
    activeTimeout: 160

    readonly property real scrollTop: flickable ? flickable.originY : 0
    readonly property real scrollBottom: flickable
        ? Math.max(scrollTop, flickable.originY + flickable.contentHeight - flickable.height)
        : 0

    property real velY: 0
    property double lastEventMs: 0
    property bool fingerDown: false
    property bool padMode: false

    property Timer tick: Timer {
        interval: 8
        repeat: true
        running: !root.nativeTouchpad && root.padMode && (root.fingerDown || Math.abs(root.velY) > root.minVelocity)
        onTriggered: root.integrate()
    }

    Component.onCompleted: tuneFlickable()
    onFlickableChanged: tuneFlickable()

    // Wayland often omits ScrollEnd; when WheelHandler goes inactive, start coast.
    onActiveChanged: {
        if (!active && padMode && fingerDown) {
            fingerDown = false
            lastEventMs = 0
        }
    }

    function tuneFlickable() {
        if (!flickable)
            return
        flickable.pixelAligned = false
        flickable.boundsBehavior = Flickable.StopAtBounds
        // Flickable.flick is unused; keep mild defaults if something else flicks.
        flickable.flickDeceleration = 1500
        flickable.maximumFlickVelocity = 4000
    }

    function clampY(y) {
        return Math.max(scrollTop, Math.min(scrollBottom, y))
    }

    function scrollBy(dy, smooth) {
        return scrollTo(flickable.contentY + dy, smooth)
    }

    function scrollTo(y, smooth) {
        if (!flickable)
            return false
        const to = clampY(y)
        if (Math.abs(to - flickable.contentY) < 0.01)
            return false
        flickable.contentY = to
        scrolled()
        return true
    }

    function scrollToTop() {
        stopMotion()
        return scrollTo(scrollTop)
    }
    function scrollToEnd() {
        stopMotion()
        return scrollTo(scrollBottom)
    }
    function scrollPage(pages) {
        stopMotion()
        return scrollBy(pages * Math.max(lineHeight, flickable.height - 3 * lineHeight))
    }

    function stopMotion() {
        velY = 0
        fingerDown = false
        padMode = false
        lastEventMs = 0
    }

    function integrate() {
        if (!flickable || !padMode)
            return
        const dt = tick.interval / 1000
        const now = Date.now()

        // While fingers are down, only fill gaps when events go quiet (>16 ms).
        // Right after an event, content already moved; skip to avoid double motion.
        const quiet = lastEventMs <= 0 || (now - lastEventMs) > 16
        if (fingerDown && !quiet)
            return

        if (Math.abs(velY) <= minVelocity) {
            if (!fingerDown) {
                velY = 0
                padMode = false
            }
            return
        }

        const dy = velY * dt
        const prev = flickable.contentY
        const moved = scrollBy(dy)
        if (!moved || Math.abs(flickable.contentY - prev) < 0.01) {
            // Hit a bound — kill residual velocity.
            velY = 0
            if (!fingerDown)
                padMode = false
            return
        }

        if (!fingerDown) {
            const s = velY > 0 ? 1 : -1
            velY -= s * friction * dt
            if (velY * s < 0)
                velY = 0
        } else {
            // Light damping between sparse finger events so motion stays lively
            // without runaway when notches keep arriving.
            velY *= Math.exp(-1.8 * dt)
        }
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

    function touchpadDeltaY(event) {
        const invert = event.inverted ? -1 : 1
        if (event.pixelDelta && event.pixelDelta.y !== 0)
            return -event.pixelDelta.y * pixelScale * invert
        if (event.angleDelta && event.angleDelta.y !== 0) {
            // Wayland often sends ±120 notches for pads. /8 ≈ 15 px and looks
            // stepped on video; map notches to a Chrome-sized step instead.
            const steps = event.angleDelta.y / 120
            if (isWayland && Math.abs(Math.abs(steps) - Math.round(Math.abs(steps))) < 0.01 && Math.abs(event.angleDelta.y) >= 60)
                return -steps * Math.max(48, lineHeight) * pixelScale * invert
            // Fine-grained angle stream: /8 ≈ pixels.
            return -event.angleDelta.y / 8 * pixelScale * invert
        }
        return 0
    }

    function noteImpulse(dy) {
        const now = Date.now()
        let dt = 0.02
        if (lastEventMs > 0)
            dt = Math.max(0.008, Math.min(0.08, (now - lastEventMs) / 1000))
        lastEventMs = now
        const inst = dy / dt
        // Blend toward fresh impulse; keep sign changes snappy.
        if (Math.sign(inst) !== Math.sign(velY) && Math.abs(inst) > minVelocity)
            velY = inst
        else
            velY = velY * 0.25 + inst * 0.75
        if (velY > maxVelocity)
            velY = maxVelocity
        else if (velY < -maxVelocity)
            velY = -maxVelocity
    }

    onWheel: (event) => {
        if (!flickable)
            return

        if (isTouchpadEvent(event)) {
            if (nativeTouchpad) {
                stopMotion()
                const dy = touchpadDeltaY(event)
                if (dy !== 0)
                    event.accepted = scrollBy(dy) === true
                else
                    event.accepted = true
                return
            }
            padMode = true

            if (event.phase === Qt.ScrollBegin) {
                fingerDown = true
                velY = 0
                lastEventMs = Date.now()
            } else if (event.phase === Qt.ScrollEnd) {
                fingerDown = false
                // Keep velY — tick coasts from here.
            } else if (event.phase === Qt.ScrollMomentum) {
                // Compositor coast frames: fold into our integrator (do not ignore).
                fingerDown = false
            } else if (event.phase === Qt.NoScrollPhase || event.phase === Qt.ScrollUpdate) {
                // ScrollUpdate or unphased pad motion: treat as finger contact.
                if (event.phase === Qt.ScrollUpdate)
                    fingerDown = true
            }

            const dy = touchpadDeltaY(event)
            if (dy !== 0) {
                noteImpulse(dy)
                scrollBy(dy)
            } else if (event.phase === Qt.ScrollEnd && Math.abs(velY) <= minVelocity) {
                stopMotion()
            }

            event.accepted = true
            return
        }

        // Mouse wheel notch — discrete step, kill any pad coast.
        stopMotion()
        if (!event.angleDelta || event.angleDelta.y === 0)
            return
        const dy = -event.angleDelta.y / 120 * wheelStepPx * (event.inverted ? -1 : 1)
        event.accepted = scrollBy(dy) === true
    }
}
