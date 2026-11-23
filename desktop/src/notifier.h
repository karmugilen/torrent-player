#pragma once

#include <QHash>
#include <QObject>
#include <QPointer>
#include <QString>

class QSystemTrayIcon;

// Desktop notifications when a download finishes or fails (context property `notifier`).
// Linux and the BSDs: org.freedesktop.Notifications over D-Bus, with a click that brings
// the window back. Windows and macOS: QSystemTrayIcon::showMessage.
class Notifier : public QObject {
    Q_OBJECT
    // Setting "notifyDownloads", on by default: notify when a download finishes or fails.
    Q_PROPERTY(bool enabled READ enabled WRITE setEnabled NOTIFY enabledChanged)

public:
    // path: the JSON file that keeps the setting (defaultPath() in the app).
    explicit Notifier(const QString &path, QObject *parent = nullptr);

    static QString defaultPath();

    bool enabled() const { return m_enabled; }
    void setEnabled(bool enabled);

    // The icon showMessage uses where there is no D-Bus notification service. Without
    // one, a hidden icon of its own is shown while the message is up.
    void setTrayIcon(QSystemTrayIcon *icon);

    // What a notification says, pure for tests. failed: the error, else empty.
    static QString title(bool failed);
    static QString body(const QString &name, const QString &error);

public slots:
    void downloadFinished(const QString &key, const QString &name);
    void downloadFailed(const QString &key, const QString &name, const QString &error);

signals:
    void enabledChanged();
    // The user clicked a notification about this torrent.
    void activated(const QString &key);

private slots:
    void onActionInvoked(uint id, const QString &action);

private:
    void show(const QString &key, const QString &title, const QString &body, bool failed);
    bool showFreedesktop(const QString &key, const QString &title, const QString &body, bool failed);
    void showTray(const QString &key, const QString &title, const QString &body, bool failed);

    QString m_path;
    bool m_enabled = true;
    QPointer<QSystemTrayIcon> m_trayIcon;
    QSystemTrayIcon *m_ownIcon = nullptr;
    QString m_trayKey; // the torrent the last tray message was about
    QHash<uint, QString> m_shown; // notification id -> torrent key
    bool m_listening = false;
};
