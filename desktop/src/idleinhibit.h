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

    // Pure: keep the screen on when a source is open and playback is not paused
    // (buffering and opening still count as playing, matching Android).
    Q_INVOKABLE static bool shouldHold(bool hasSource, bool paused);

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
#elif defined(Q_OS_MACOS)
    unsigned int m_assertion = 0; // IOPMAssertionID
#endif
};
