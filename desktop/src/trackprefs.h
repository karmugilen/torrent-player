#pragma once

#include <QHash>
#include <QObject>
#include <QString>
#include <QVariantList>
#include <QVariantMap>

// Remembers the audio and subtitle choice per torrent across episodes, as Android's
// TrackPrefs: same language and title when possible, else the same language.
// Stored beside settings.json. "sub" may be Off.
class TrackPrefs : public QObject {
    Q_OBJECT

public:
    struct Pref {
        bool off = false;
        QString lang;
        QString title;
        bool external = false;
        bool valid = false; // false: nothing stored for this torrent/type
    };

    explicit TrackPrefs(const QString &path, QObject *parent = nullptr);

    static QString defaultPath();

    // Persist a choice. type is "audio" or "sub". off is only meaningful for subtitles.
    Q_INVOKABLE void save(const QString &torrent, const QString &type, bool off, const QString &lang,
                          const QString &title, bool external);
    // Clear every stored choice (tests / wipe).
    Q_INVOKABLE void clear();

    // Track id to select from [{id, lang, title, external}, …].
    // -2: no preference or no match; -1: subtitles Off; >= 0: that track id.
    Q_INVOKABLE int matchId(const QString &torrent, const QString &type, const QVariantList &tracks) const;

    Pref load(const QString &torrent, const QString &type) const;
    static Pref fromTrack(const QVariantMap &track);
    // Pure matching used by matchId and the unit tests.
    static int matchTrack(const Pref &pref, const QVariantList &tracks);

private:
    void read();
    void write() const;
    static QString key(const QString &torrent, const QString &type);

    QString m_path;
    // "torrent:audio" / "torrent:sub" → Pref
    QHash<QString, Pref> m_prefs;
};
