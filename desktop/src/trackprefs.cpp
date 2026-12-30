#include "trackprefs.h"

#include <QDir>
#include <QFile>
#include <QFileInfo>
#include <QJsonDocument>
#include <QJsonObject>
#include <QSaveFile>
#include <QStandardPaths>

TrackPrefs::TrackPrefs(const QString &path, QObject *parent) : QObject(parent), m_path(path) {
    read();
}

QString TrackPrefs::defaultPath() {
    return QStandardPaths::writableLocation(QStandardPaths::AppLocalDataLocation) + "/track-prefs.json";
}

QString TrackPrefs::key(const QString &torrent, const QString &type) {
    return torrent + ":" + type;
}

TrackPrefs::Pref TrackPrefs::fromTrack(const QVariantMap &track) {
    Pref p;
    p.valid = true;
    p.off = false;
    p.lang = track.value("lang").toString().trimmed();
    p.title = track.value("title").toString().trimmed();
    p.external = track.value("external").toBool();
    return p;
}

int TrackPrefs::matchTrack(const Pref &pref, const QVariantList &tracks) {
    if (!pref.valid)
        return -2;
    if (pref.off)
        return -1;
    // Exact: language, title and embedded/external, as Android.
    for (const QVariant &v : tracks) {
        const QVariantMap t = v.toMap();
        if (t.value("lang").toString().trimmed() == pref.lang && t.value("title").toString().trimmed() == pref.title
            && t.value("external").toBool() == pref.external)
            return t.value("id").toInt();
    }
    // External pick: same language among external tracks (or any external if no lang).
    if (pref.external) {
        for (const QVariant &v : tracks) {
            const QVariantMap t = v.toMap();
            if (!t.value("external").toBool())
                continue;
            if (pref.lang.isEmpty() || t.value("lang").toString().trimmed() == pref.lang)
                return t.value("id").toInt();
        }
    }
    // Same language on any track.
    if (!pref.lang.isEmpty()) {
        for (const QVariant &v : tracks) {
            const QVariantMap t = v.toMap();
            if (t.value("lang").toString().trimmed() == pref.lang)
                return t.value("id").toInt();
        }
    }
    return -2;
}

TrackPrefs::Pref TrackPrefs::load(const QString &torrent, const QString &type) const {
    if (torrent.isEmpty() || (type != "audio" && type != "sub"))
        return {};
    return m_prefs.value(key(torrent, type));
}

int TrackPrefs::matchId(const QString &torrent, const QString &type, const QVariantList &tracks) const {
    return matchTrack(load(torrent, type), tracks);
}

void TrackPrefs::save(const QString &torrent, const QString &type, bool off, const QString &lang,
                      const QString &title, bool external) {
    if (torrent.isEmpty() || (type != "audio" && type != "sub"))
        return;
    Pref p;
    p.valid = true;
    p.off = off && type == "sub";
    if (!p.off) {
        p.lang = lang.trimmed();
        p.title = title.trimmed();
        p.external = external;
    }
    m_prefs.insert(key(torrent, type), p);
    write();
}

void TrackPrefs::clear() {
    m_prefs.clear();
    write();
}

void TrackPrefs::read() {
    m_prefs.clear();
    QFile file(m_path);
    if (!file.open(QIODevice::ReadOnly))
        return;
    const QJsonObject root = QJsonDocument::fromJson(file.readAll()).object();
    for (auto it = root.begin(); it != root.end(); ++it) {
        const QJsonObject o = it.value().toObject();
        Pref p;
        p.valid = true;
        p.off = o.value("off").toBool();
        p.lang = o.value("lang").toString();
        p.title = o.value("title").toString();
        p.external = o.value("external").toBool();
        m_prefs.insert(it.key(), p);
    }
}

void TrackPrefs::write() const {
    QDir().mkpath(QFileInfo(m_path).absolutePath());
    QJsonObject root;
    for (auto it = m_prefs.begin(); it != m_prefs.end(); ++it) {
        const Pref &p = it.value();
        if (!p.valid)
            continue;
        QJsonObject o;
        if (p.off) {
            o.insert("off", true);
        } else {
            o.insert("lang", p.lang);
            o.insert("title", p.title);
            o.insert("external", p.external);
        }
        root.insert(it.key(), o);
    }
    QSaveFile file(m_path);
    if (!file.open(QIODevice::WriteOnly))
        return;
    file.write(QJsonDocument(root).toJson(QJsonDocument::Compact));
    file.commit();
}
