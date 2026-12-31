#include "updater.h"

#include <QCoreApplication>
#include <QDesktopServices>
#include <QDir>
#include <QFileInfo>
#include <QJsonArray>
#include <QJsonDocument>
#include <QNetworkReply>
#include <QProcess>
#include <QProcessEnvironment>
#include <QStandardPaths>
#include <QVersionNumber>
#include <cstdio>

static const char *const Latest = "https://api.github.com/repos/karmugilen/torrent-player/releases/latest";
static const char *const Page = "https://github.com/karmugilen/torrent-player/releases/latest";

Updater::Updater(QObject *parent) : QObject(parent), m_kind(installKind()) {}

Updater::Kind Updater::installKind() {
#ifdef Q_OS_WIN
    // Inno Setup leaves its uninstaller next to the app; the portable zip has none.
    if (QFileInfo::exists(QCoreApplication::applicationDirPath() + "/unins000.exe"))
        return Kind::Installer;
#elif defined(Q_OS_LINUX)
    const QFileInfo image(qEnvironmentVariable("APPIMAGE"));
    if (image.isFile() && image.isWritable() && QFileInfo(image.absolutePath()).isWritable())
        return Kind::AppImage;
#endif
    return Kind::Page;
}

QString Updater::target() const {
    if (m_kind == Kind::AppImage)
        return QFileInfo(qEnvironmentVariable("APPIMAGE")).canonicalFilePath();
    return QDir(QStandardPaths::writableLocation(QStandardPaths::TempLocation))
        .filePath("TorrentPlayer-" + m_release.version + "-setup.exe");
}

bool Updater::isNewer(const QString &candidate, const QString &installed) {
    const auto a = QVersionNumber::fromString(candidate), b = QVersionNumber::fromString(installed);
    return !a.isNull() && a > b;
}

Updater::Release Updater::parse(const QJsonObject &json, Kind kind, const QString &cpu) {
    Release r;
    r.version = json.value("tag_name").toString();
    if (r.version.startsWith('v'))
        r.version.remove(0, 1);
    r.page = QUrl(json.value("html_url").toString());
    const QString suffix = kind == Kind::Installer ? (cpu == "arm64" ? "-windows-arm64-setup.exe" : "-windows-x64-setup.exe")
                         : kind == Kind::AppImage ? (cpu == "arm64" ? "-linux-aarch64.AppImage" : "-linux-x86_64.AppImage")
                         : QString();
    if (suffix.isEmpty())
        return r;
    for (const auto &v : json.value("assets").toArray()) {
        const QJsonObject asset = v.toObject();
        if (asset.value("name").toString() != "TorrentPlayer-" + r.version + suffix)
            continue;
        const QString digest = asset.value("digest").toString();
        const QUrl url(asset.value("browser_download_url").toString());
        if (digest.startsWith("sha256:") && url.scheme() == "https") {
            r.sha256 = digest.mid(7).toLower();
            r.url = url;
            r.size = asset.value("size").toInteger();
        }
    }
    return r;
}

void Updater::set(const QString &state, const QString &error) {
    m_state = state;
    m_error = error;
    emit changed();
}

void Updater::check() {
    if (m_state == "checking" || m_state == "downloading" || m_state == "ready")
        return;
    set("checking");
    QNetworkRequest request{QUrl(Latest)};
    request.setRawHeader("Accept", "application/vnd.github+json");
    request.setHeader(QNetworkRequest::UserAgentHeader, "torrentplayer");
    request.setTransferTimeout(20000);
    auto *reply = m_network.get(request);
    connect(reply, &QNetworkReply::finished, this, [this, reply] {
        reply->deleteLater();
        if (reply->error() != QNetworkReply::NoError) {
            qWarning("update check: %s", qPrintable(reply->errorString()));
            set("error", tr("Could not reach GitHub. Check your connection and try again."));
            return;
        }
        m_release = parse(QJsonDocument::fromJson(reply->readAll()).object(), m_kind);
        set(isNewer(m_release.version, QCoreApplication::applicationVersion()) ? "available" : "current");
    });
}

void Updater::update() {
    if (m_state != "available" && m_state != "error")
        return;
    if (!automatic()) {
        QDesktopServices::openUrl(m_release.page.isValid() ? m_release.page : QUrl(Page));
        return;
    }
    m_file.setFileName(target() + ".part");
    if (!m_file.open(QIODevice::WriteOnly | QIODevice::Truncate)) {
        set("error", tr("Could not write %1").arg(m_file.fileName()));
        return;
    }
    m_hash.reset();
    m_progress = 0;
    set("downloading");
    QNetworkRequest request(m_release.url);
    request.setHeader(QNetworkRequest::UserAgentHeader, "torrentplayer");
    request.setAttribute(QNetworkRequest::RedirectPolicyAttribute, QNetworkRequest::NoLessSafeRedirectPolicy);
    request.setTransferTimeout(60000);
    m_reply = m_network.get(request);
    connect(m_reply, &QNetworkReply::readyRead, this, [this] {
        const QByteArray data = m_reply->readAll();
        m_hash.addData(data);
        if (m_file.write(data) != data.size())
            m_reply->abort();
        const double progress = m_release.size > 0 ? double(m_file.pos()) / double(m_release.size) : 0;
        if (progress - m_progress >= 0.01) {
            m_progress = progress;
            emit changed();
        }
    });
    connect(m_reply, &QNetworkReply::finished, this, &Updater::finishDownload);
}

void Updater::finishDownload() {
    m_reply->deleteLater();
    const bool written = m_file.flush() && m_file.error() == QFile::NoError;
    m_file.close();
    if (m_reply->error() != QNetworkReply::NoError || !written) {
        qWarning("update download: %s", qPrintable(m_reply->errorString()));
        m_file.remove();
        set("error", tr("The download did not finish. Your current version is unchanged."));
        return;
    }
    // GitHub's own checksum for the file, so a broken download never replaces the app.
    if (QString::fromLatin1(m_hash.result().toHex()) != m_release.sha256) {
        m_file.remove();
        set("error", tr("The downloaded file is damaged. Your current version is unchanged."));
        return;
    }
    const QString final = target();
    bool ok = true;
    if (m_kind == Kind::AppImage) {
        ok = m_file.setPermissions(QFileInfo(final).permissions() | QFile::ExeOwner);
        // rename(2) replaces the file in one step; the running app keeps the old one open.
        ok = ok && std::rename(QFile::encodeName(m_file.fileName()).constData(), QFile::encodeName(final).constData()) == 0;
    } else {
        QFile::remove(final);
        ok = m_file.rename(final);
    }
    if (!ok) {
        m_file.remove();
        set("error", tr("Could not replace the app. Your current version is unchanged."));
        return;
    }
    set("ready");
}

void Updater::restart() {
    if (m_state != "ready")
        return;
    // The installer waits for this app to close, and opens the new one when it is done.
    m_restart = true;
    emit quitRequested();
}

void Updater::launch() {
    if (!m_restart)
        return;
    if (m_kind == Kind::Installer) {
        QProcess::startDetached(target(), {"/SILENT", "/SUPPRESSMSGBOXES", "/NORESTART", "/RELAUNCH=1"});
    } else {
        QProcess process;
        process.setProgram(target());
        if (m_kind == Kind::AppImage) {
            // Strip stale AppImage mount variables so the replacement does not inherit the dying FUSE mount.
            QProcessEnvironment env = QProcessEnvironment::systemEnvironment();
            for (const char *var : {"APPDIR", "APPIMAGE", "LD_LIBRARY_PATH", "QT_PLUGIN_PATH",
                                    "QML2_IMPORT_PATH", "ARGV0", "OWD"})
                env.remove(QString::fromLatin1(var));
            process.setProcessEnvironment(env);
        }
        process.startDetached();
    }
}
