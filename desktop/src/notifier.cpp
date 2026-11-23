#include "notifier.h"

#include "platform.h"

#include <QDir>
#include <QFile>
#include <QFileInfo>
#include <QJsonDocument>
#include <QJsonObject>
#include <QSaveFile>
#include <QStandardPaths>
#include <QSystemTrayIcon>
#include <QTimer>
#include <QApplication>

#if TORRENTPLAYER_FREEDESKTOP
#include <QDBusConnection>
#include <QDBusMessage>
#include <QDBusPendingCallWatcher>
#include <QDBusPendingReply>
#endif

static const char *const SettingKey = "notifyDownloads";

Notifier::Notifier(const QString &path, QObject *parent) : QObject(parent), m_path(path) {
    QFile file(m_path);
    if (file.open(QIODevice::ReadOnly)) {
        const QJsonValue value = QJsonDocument::fromJson(file.readAll()).object().value(SettingKey);
        if (value.isBool())
            m_enabled = value.toBool();
    }
}

QString Notifier::defaultPath() {
    // Beside settings.json, in a file of its own (Settings rewrites settings.json whole).
    return QStandardPaths::writableLocation(QStandardPaths::AppLocalDataLocation) + "/notifications.json";
}

void Notifier::setEnabled(bool enabled) {
    if (enabled == m_enabled)
        return;
    m_enabled = enabled;
    QDir().mkpath(QFileInfo(m_path).absolutePath());
    QSaveFile file(m_path);
    if (file.open(QIODevice::WriteOnly)) {
        file.write(QJsonDocument(QJsonObject{{SettingKey, m_enabled}}).toJson());
        file.commit();
    }
    emit enabledChanged();
}

QString Notifier::title(bool failed) {
    return failed ? tr("Download failed") : tr("Download finished");
}

QString Notifier::body(const QString &name, const QString &error) {
    return error.isEmpty() ? name : name + "\n" + error;
}

void Notifier::downloadFinished(const QString &key, const QString &name) {
    show(key, title(false), body(name, {}), false);
}

void Notifier::downloadFailed(const QString &key, const QString &name, const QString &error) {
    show(key, title(true), body(name, error), true);
}

void Notifier::show(const QString &key, const QString &title, const QString &body, bool failed) {
    if (!m_enabled)
        return;
    if (!showFreedesktop(key, title, body, failed))
        showTray(key, title, body, failed);
}

void Notifier::setTrayIcon(QSystemTrayIcon *icon) {
    m_trayIcon = icon;
    if (icon)
        connect(icon, &QSystemTrayIcon::messageClicked, this, [this] { emit activated(m_trayKey); },
                Qt::UniqueConnection);
}

void Notifier::showTray(const QString &key, const QString &title, const QString &body, bool failed) {
    if (!QSystemTrayIcon::isSystemTrayAvailable() || !QSystemTrayIcon::supportsMessages())
        return;
    QSystemTrayIcon *icon = m_trayIcon;
    if (!icon) {
        // Messages need a visible icon: one of our own, shown only while the message is.
        if (!m_ownIcon) {
            m_ownIcon = new QSystemTrayIcon(qApp->windowIcon(), this);
            m_ownIcon->setToolTip(tr("Torrent Player"));
            connect(m_ownIcon, &QSystemTrayIcon::messageClicked, this, [this] {
                m_ownIcon->hide();
                emit activated(m_trayKey);
            });
        }
        icon = m_ownIcon;
        icon->show();
        QTimer::singleShot(12000, m_ownIcon, &QSystemTrayIcon::hide);
    }
    m_trayKey = key;
    icon->showMessage(title, body, failed ? QSystemTrayIcon::Warning : QSystemTrayIcon::Information, 8000);
}

bool Notifier::showFreedesktop(const QString &key, const QString &title, const QString &body, bool failed) {
#if TORRENTPLAYER_FREEDESKTOP
    QDBusConnection bus = QDBusConnection::sessionBus();
    if (!bus.isConnected())
        return false;
    const QString service = "org.freedesktop.Notifications", path = "/org/freedesktop/Notifications";
    if (!m_listening) {
        m_listening = bus.connect(service, path, service, "ActionInvoked", this, SLOT(onActionInvoked(uint, QString)));
    }
    QDBusMessage call = QDBusMessage::createMethodCall(service, path, service, "Notify");
    const QVariantMap hints{{"desktop-entry", QStringLiteral("torrentplayer")},
                            {"category", failed ? QStringLiteral("transfer.error") : QStringLiteral("transfer.complete")},
                            {"urgency", QVariant::fromValue(uchar(failed ? 2 : 1))}};
    // Plain text: servers that read markup would take "&" or "<" in a name for tags.
    QString plain = body;
    plain.replace('&', "&amp;").replace('<', "&lt;").replace('>', "&gt;");
    call << QStringLiteral("Torrent Player") << uint(0) << QStringLiteral("torrentplayer") << title << plain
         << QStringList{"default", tr("Open")} << hints << int(-1);
    auto *watcher = new QDBusPendingCallWatcher(bus.asyncCall(call, 5000), this);
    const QString torrent = key;
    connect(watcher, &QDBusPendingCallWatcher::finished, this, [this, watcher, torrent, title, body, failed] {
        watcher->deleteLater();
        const QDBusPendingReply<uint> reply = *watcher;
        if (reply.isError()) {
            // No notification service (a bare window manager): the tray, if there is one.
            showTray(torrent, title, body, failed);
            return;
        }
        m_shown.insert(reply.value(), torrent);
        if (m_shown.size() > 64)
            m_shown.erase(m_shown.begin());
    });
    return true;
#else
    Q_UNUSED(key);
    Q_UNUSED(title);
    Q_UNUSED(body);
    Q_UNUSED(failed);
    return false;
#endif
}

void Notifier::onActionInvoked(uint id, const QString &action) {
    Q_UNUSED(action);
    // Every app's notifications come through here: only ours have an id in m_shown.
    if (m_shown.contains(id))
        emit activated(m_shown.take(id));
}
