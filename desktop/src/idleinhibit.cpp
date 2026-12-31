#include "idleinhibit.h"

#include "platform.h"

#if TORRENTPLAYER_FREEDESKTOP
#include <QDBusConnection>
#include <QDBusMessage>
#include <QDBusReply>
#elif defined(Q_OS_WIN)
#include <windows.h>
#elif defined(Q_OS_MACOS)
#include <IOKit/pwr_mgt/IOPMLib.h>
#endif

#if TORRENTPLAYER_FREEDESKTOP
namespace {
// Blocking calls run on the UI thread: a missing or stalled ScreenSaver daemon
// must not freeze the player. Same bound as battery.cpp's UPower calls.
constexpr int kDbusTimeoutMs = 500;
} // namespace
#endif

IdleInhibit::IdleInhibit(QObject *parent) : QObject(parent) {}

IdleInhibit::~IdleInhibit() {
    m_holders.clear();
    syncOs();
}

bool IdleInhibit::shouldHold(bool hasSource, bool paused, bool ended) {
    // Playing only: a still frame (user pause or end of file) must not pin the
    // display, or OLED panels burn in and the screensaver never starts.
    return hasSource && !paused && !ended;
}

void IdleInhibit::hold(const QString &id) {
    if (id.isEmpty())
        return;
    const bool before = active();
    m_holders.insert(id);
    if (active() != before)
        emit activeChanged();
    syncOs();
}

void IdleInhibit::release(const QString &id) {
    if (id.isEmpty() || !m_holders.contains(id))
        return;
    const bool before = active();
    m_holders.remove(id);
    if (active() != before)
        emit activeChanged();
    syncOs();
}

void IdleInhibit::syncOs() {
    if (active() && !m_osHeld) {
        inhibitOs();
        m_osHeld = true;
    } else if (!active() && m_osHeld) {
        uninhibitOs();
        m_osHeld = false;
    }
}

void IdleInhibit::inhibitOs() {
#if TORRENTPLAYER_FREEDESKTOP
    if (m_haveCookie)
        return;
    QDBusConnection bus = QDBusConnection::sessionBus();
    if (!bus.isConnected())
        return;
    // Friendly name for Omarchy / GNOME / KDE idle inhibitor lists.
    const QString app = QStringLiteral("Torrent Player");
    const QString reason = tr("Playing a video");
    // Omarchy, GNOME and Chromium use /org/freedesktop/ScreenSaver; Firefox and
    // VLC also talk to the legacy KDE path. Try the standard path first.
    for (const char *path : {"/org/freedesktop/ScreenSaver", "/ScreenSaver"}) {
        QDBusMessage call = QDBusMessage::createMethodCall(
            QStringLiteral("org.freedesktop.ScreenSaver"), QString::fromLatin1(path),
            QStringLiteral("org.freedesktop.ScreenSaver"), QStringLiteral("Inhibit"));
        call << app << reason;
        QDBusReply<quint32> reply = bus.call(call, QDBus::Block, kDbusTimeoutMs);
        if (reply.isValid()) {
            m_cookie = reply.value();
            m_cookiePath = QString::fromLatin1(path);
            m_haveCookie = true;
            return;
        }
    }
#elif defined(Q_OS_WIN)
    SetThreadExecutionState(ES_CONTINUOUS | ES_DISPLAY_REQUIRED | ES_SYSTEM_REQUIRED);
#elif defined(Q_OS_MACOS)
    if (m_assertion)
        return;
    IOPMAssertionCreateWithName(kIOPMAssertionTypeNoDisplaySleep, kIOPMAssertionLevelOn,
                                CFSTR("Torrent Player playing video"), &m_assertion);
#endif
}

void IdleInhibit::uninhibitOs() {
#if TORRENTPLAYER_FREEDESKTOP
    if (!m_haveCookie)
        return;
    QDBusConnection bus = QDBusConnection::sessionBus();
    if (bus.isConnected() && !m_cookiePath.isEmpty()) {
        // Only the path that issued the cookie; Omarchy ties UnInhibit to the caller.
        QDBusMessage call = QDBusMessage::createMethodCall(
            QStringLiteral("org.freedesktop.ScreenSaver"), m_cookiePath,
            QStringLiteral("org.freedesktop.ScreenSaver"), QStringLiteral("UnInhibit"));
        call << m_cookie;
        bus.call(call, QDBus::Block, kDbusTimeoutMs);
    }
    m_cookie = 0;
    m_cookiePath.clear();
    m_haveCookie = false;
#elif defined(Q_OS_WIN)
    SetThreadExecutionState(ES_CONTINUOUS);
#elif defined(Q_OS_MACOS)
    if (m_assertion) {
        IOPMAssertionRelease(m_assertion);
        m_assertion = 0;
    }
#endif
}
