#pragma once

#include <QObject>
#include <QPointer>
#include <QString>
#include <QSystemTrayIcon>

class Library;
class QAction;
class QMenu;
class QQuickWindow;

// What the tray shows, worked out from the library (pure, for tests).
struct TraySummary {
    int downloading = 0;    // Library::activeCount(): running and unfinished
    int paused = 0;         // entries the user paused
    int total = 0;          // entries in the library
    double downloadSpeed = 0;  // bytes/s over every torrent
    double uploadSpeed = 0;
};

// The tooltip: the app name, then the speeds and what is running.
QString trayTooltip(const TraySummary &summary);
// The speed line ("↓ 1.2 MB/s  ↑ 40 KB/s").
QString traySpeedLine(const TraySummary &summary);
// Pause all applies while something is not paused; Resume all while something is.
inline bool trayCanPauseAll(const TraySummary &s) { return s.total > s.paused; }
inline bool trayCanResumeAll(const TraySummary &s) { return s.paused > 0; }

// StatusNotifierItem / system tray: Show or Hide the window, Pause all, Resume all,
// Quit; a left click shows or hides the window and the tooltip carries the speeds.
// Closing the main window hides to the tray; Quit asks when downloads are active.
class Tray : public QObject {
    Q_OBJECT
    Q_PROPERTY(bool available READ available CONSTANT)
    Q_PROPERTY(bool backgroundHintShown READ backgroundHintShown WRITE setBackgroundHintShown NOTIFY backgroundHintShownChanged)

public:
    Tray(Library *library, QQuickWindow *window = nullptr, QObject *parent = nullptr);
    ~Tray() override;

    bool available() const { return m_icon.isSystemTrayAvailable(); }
    QSystemTrayIcon *trayIcon() { return &m_icon; }
    bool backgroundHintShown() const { return m_backgroundHintShown; }
    void setBackgroundHintShown(bool shown);
    void setWindow(QQuickWindow *window);

    // Shows, un-minimizes and raises the window (back to maximized when it was).
    Q_INVOKABLE void showWindow();
    Q_INVOKABLE void hideToTray();
    // Shows the window when it is hidden or minimized, else hides it to the tray.
    Q_INVOKABLE void toggleWindow();
    Q_INVOKABLE void updateTooltip();

    TraySummary summary() const;

signals:
    void quitRequested();
    void backgroundHintShownChanged();
    void firstHideToTray();

private slots:
    void onActivated(QSystemTrayIcon::ActivationReason reason);

private:
    void buildMenu();
    void updateMenu();
    bool windowShown() const;

    Library *m_library = nullptr;
    QPointer<QQuickWindow> m_window;
    QSystemTrayIcon m_icon;
    QMenu *m_menu = nullptr;
    QAction *m_speedAction = nullptr;
    QAction *m_showAction = nullptr;
    QAction *m_pauseAction = nullptr;
    QAction *m_resumeAction = nullptr;
    QAction *m_quitAction = nullptr;
    bool m_backgroundHintShown = false;
};
