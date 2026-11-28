import QtQuick

// Desktop scrolling for a Flickable / ListView / GridView:
//   WheelScroll { flickable: myView }
//
// MUST be a direct child of the Flickable so this handler's parent (event scope)
// is the Flickable viewport. WheelHandler has no default child list, so helpers
// are declared as properties.
//
// Touchpad (Wayland / Hyprland):
//   Apply compositor pixel deltas 1:1 for ScrollUpdate AND ScrollMomentum.
//   The compositor owns inertia — we do not invent a second coast with
//   Flickable.flick(), swallow momentum, or gate on velocity thresholds.
//   That handoff gap was the "stuck in between" feel of the old kinetic path.
// Mouse: discrete notches (wheelStepPx).
WheelHandler {
    id: root

    required property Flickable flickable
    property real lineHeight: 40
    property real wheelStepPx: Math.max(lineHeight * Math.max(1, Qt.styleHints.wheelScrollLines), 120)
    // 1.0 tracks fingers with compositor deltas (already scale-aware on Wayland).
    property real pixelScale: 1.0
    signal scrolled()

    target: null
    acceptedDevices: PointerDevice.Mouse | PointerDevice.TouchPad
    activeTimeout: 120

    readonly property real scrollTop: flickable ? flickable.originY : 0
    readonly property real scrollBottom: flickable
        ? Math.max(scrollTop, flickable.originY + flickable.contentHeight - flickable.height)
        : 0

    Component.onCompleted: tuneFlickable()
    onFlickableChanged: tuneFlickable()

    function tuneFlickable() {
        if (!flickable)
            return
        flickable.pixelAligned = false
        // Hard stop at ends. Inertia comes from compositor momentum frames, not Flickable.flick.
        flickable.boundsBehavior = Flickable.StopAtBounds
        flickable.flickDeceleration = 1500
        flickable.maximumFlickVelocity = 4000
    }

    function clampY(y) {
        return Math.max(scrollTop, Math.min(scrollBottom, y))
    }

    // `smooth` is accepted for call-site compatibility and ignored (always instant).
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
        return scrollTo(scrollTop)
    }
    function scrollToEnd() {
        return scrollTo(scrollBottom)
    }
    function scrollPage(pages) {
        return scrollBy(pages * Math.max(lineHeight, flickable.height - 3 * lineHeight))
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
        // Wayland often delivers fine-grained angleDelta for pads; /8 ≈ pixels.
        if (event.angleDelta && event.angleDelta.y !== 0)
            return -event.angleDelta.y / 8 * pixelScale * invert
        return 0
    }

    onWheel: (event) => {
        if (!flickable)
            return

        if (isTouchpadEvent(event)) {
            const dy = touchpadDeltaY(event)
            if (dy !== 0)
                scrollBy(dy)
            // Always accept pad phases (including ScrollMomentum / empty ScrollEnd)
            // so Qt's sticky default flick never fights the compositor stream.
            event.accepted = true
            return
        }

        // Mouse wheel notch — discrete step
        if (!event.angleDelta || event.angleDelta.y === 0)
            return
        const dy = -event.angleDelta.y / 120 * wheelStepPx * (event.inverted ? -1 : 1)
        event.accepted = scrollBy(dy) === true
    }
}
