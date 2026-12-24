#pragma once

#include <QCryptographicHash>
#include <QFile>
#include <QJsonObject>
#include <QNetworkAccessManager>
#include <QObject>
#include <QPointer>
#include <QUrl>
#include <QSysInfo>

class QNetworkReply;

// "Check for updates" in Settings. Asks GitHub only when the user presses the button.
// The installed Windows app runs the new installer and an AppImage replaces its own file;
// anything else (Arch package, portable zip, macOS) opens the download page.
class Updater : public QObject {
    Q_OBJECT
    // idle, checking, current, available, downloading, ready, error
    Q_PROPERTY(QString state READ state NOTIFY changed)
    Q_PROPERTY(QString version READ version NOTIFY changed)
    Q_PROPERTY(QString error READ error NOTIFY changed)
    Q_PROPERTY(double progress READ progress NOTIFY changed)
    Q_PROPERTY(double size READ size NOTIFY changed)
    // False: update() opens the download page instead.
    Q_PROPERTY(bool automatic READ automatic NOTIFY changed)

public:
    enum class Kind { Page, Installer, AppImage };
    struct Release {
        QString version;
        QUrl url, page;
        QString sha256;
        qint64 size = 0;
    };

    explicit Updater(QObject *parent = nullptr);

    QString state() const { return m_state; }
    QString version() const { return m_release.version; }
    QString error() const { return m_error; }
    double progress() const { return m_progress; }
    double size() const { return double(m_release.size); }
    bool automatic() const { return m_kind != Kind::Page && m_release.url.isValid() && !m_release.sha256.isEmpty(); }

    Q_INVOKABLE void check();
    Q_INVOKABLE void update();
    // Starts the new version; the app then has to quit (quitRequested).
    Q_INVOKABLE void restart();
    // After the app has let go of its files (end of main): starts the installer or the new AppImage.
    void launch();

    static bool isNewer(const QString &candidate, const QString &installed);
    // What this kind of install needs from GitHub's "latest release" answer.
    // The file for this app's own kind of processor.
    static Release parse(const QJsonObject &json, Kind kind, const QString &cpu = QSysInfo::buildCpuArchitecture());

signals:
    void changed();
    void quitRequested();

private:
    void set(const QString &state, const QString &error = {});
    void finishDownload();
    static Kind installKind();
    QString target() const;

    QNetworkAccessManager m_network;
    Kind m_kind;
    Release m_release;
    QString m_state = "idle", m_error;
    double m_progress = 0;
    bool m_restart = false;
    QPointer<QNetworkReply> m_reply;
    QFile m_file;
    QCryptographicHash m_hash{QCryptographicHash::Sha256};
};
