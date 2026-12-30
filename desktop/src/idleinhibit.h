#pragma once

#include <QObject>
#include <QSet>
#include <QString>

// Keeps the screen awake while a video is playing, as Android's FLAG_KEEP_SCREEN_ON.
// Linux: org.freedesktop.ScreenSaver Inhibit (Omarchy's idle service, GNOME, KDE, …).
// Windows: SetThreadExecutionState. macOS: IOPMAssertion NoDisplaySleep.
// Named holders let the fullscreen page and the inline player ask independently.
class IdleInhibit : public QObject {
    Q_OBJECT
    // True while at least one holder wants the screen kept on.
    Q_PROPERTY(bool active READ active NOTIFY activeChanged)

public:
    explicit IdleInhibit(QObject *parent = nullptr);
    ~IdleInhibit() override;

    bool active() const { return !m_holders.isEmpty(); }

    // Take or drop a named hold. Empty id is ignored. Releasing an unknown id is fine.
    Q_INVOKABLE void hold(const QString &id);
    Q_INVOKABLE void release(const QString &id);

    // Pure: keep the screen awake only while video is actually moving.
    // Paused or ended (static frame) releases the hold so idle can blank the
    // screen and run the screensaver — important on OLED to avoid burn-in.
    // Buffering with pause=false still holds, matching Android FLAG_KEEP_SCREEN_ON.
    Q_INVOKABLE static bool shouldHold(bool hasSource, bool paused, bool ended = false);

signals:
    void activeChanged();

private:
    void syncOs();
    void inhibitOs();
    void uninhibitOs();

    QSet<QString> m_holders;
    bool m_osHeld = false;
#if defined(Q_OS_UNIX) && !defined(Q_OS_DARWIN)
    quint32 m_cookie = 0;
    bool m_haveCookie = false;
    QString m_cookiePath; // which ScreenSaver path handed out the cookie
#elif defined(Q_OS_MACOS)
    unsigned int m_assertion = 0; // IOPMAssertionID
#endif
};
