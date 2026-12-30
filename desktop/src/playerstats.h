#pragma once

#include <QObject>
#include <QString>
#include <QStringList>
#include <QVariantList>
#include <QVariantMap>

// The player's stats lines, worded as Android's player (PlayerActivity top info line,
// "buffered" next to the time, Formatters.kt playbackStatsLine), and what the player
// keeps between videos. Created in QML as PlayerStats; the functions are pure and tested.
//
// Kept between videos (state is shared by every PlayerStats, so a new player page sees it):
// volume, subtitle size and picture shape are saved to player.ini in the app's data
// folder (Android keeps its playerAspect the same way); speed lasts for this run only,
// so a series watched at 1.25x stays at 1.25x from one episode to the next.
class PlayerStats : public QObject {
    Q_OBJECT
    // The info panel is open (I). Shared by every player page, so it stays open across episodes.
    Q_PROPERTY(bool shown READ shown WRITE setShown NOTIFY shownChanged)
    // The episode list on the right (E). Stays open when the next episode replaces this page.
    Q_PROPERTY(bool episodesShown READ episodesShown WRITE setEpisodesShown NOTIFY episodesShownChanged)
    // 0..1, saved.
    Q_PROPERTY(double volume READ volume WRITE setVolume NOTIFY prefsChanged)
    // mpv sub-scale, saved.
    Q_PROPERTY(double subtitleScale READ subtitleScale WRITE setSubtitleScale NOTIFY prefsChanged)
    // One of aspectModes(), saved.
    Q_PROPERTY(QString aspect READ aspect WRITE setAspect NOTIFY prefsChanged)
    // Playback speed for this run.
    Q_PROPERTY(double speed READ speed WRITE setSpeed NOTIFY prefsChanged)
    // Speed steps for the menus, as numbers.
    Q_PROPERTY(QVariantList speeds READ speeds CONSTANT)

public:
    explicit PlayerStats(QObject *parent = nullptr);

    bool shown() const { return s_shown; }
    void setShown(bool shown) {
        if (shown == s_shown)
            return;
        s_shown = shown;
        emit shownChanged();
    }
    bool episodesShown() const { return s_episodesShown; }
    void setEpisodesShown(bool shown) {
        if (shown == s_episodesShown)
            return;
        s_episodesShown = shown;
        emit episodesShownChanged();
    }
    double volume() const;
    void setVolume(double volume);
    double subtitleScale() const;
    void setSubtitleScale(double scale);
    QString aspect() const;
    void setAspect(const QString &aspect);
    double speed() const { return s_speed; }
    void setSpeed(double speed);
    QVariantList speeds() const;

    // "Direct Play · streaming from RAM  ·  3 peers · 1.2 MB/s" or "42% downloaded  ·  …".
    // fileProgress < 0 is unknown; peers < 0 leaves the swarm part out.
    Q_INVOKABLE static QString line(bool directPlay, double fileProgress, int peers, double downloadSpeed);
    // "buffered 1:23" while mpv holds at least a second ahead, else "".
    Q_INVOKABLE static QString buffered(qint64 positionMs, qint64 cacheEndMs);
    // "File 42% · 120 MB of 1.2 GB · ↑ 50 KB/s"; "" until there is something to show.
    Q_INVOKABLE static QString fileLine(double fileProgress, double fileLength, double uploadSpeed);

    // ---- player helpers (pure) ----

    static const QList<double> &speedSteps();
    // The next step up (direction > 0) or down from `current`; stays at the ends.
    Q_INVOKABLE static double stepSpeed(double current, int direction);
    // "1.5×", "2×".
    Q_INVOKABLE static QString speedLabel(double speed);
    // "+0.1 s", "−1.5 s", "0 s".
    Q_INVOKABLE static QString delayLabel(qint64 ms);
    static double clampSubtitleScale(double scale);
    // "fit", "crop", "stretch", "16:9", "4:3".
    static QStringList aspectModes();
    // mpv properties for a picture shape (keepaspect, panscan, video-aspect-override).
    static QVariantMap aspectProperties(const QString &mode);
    // Menu label for a picture shape.
    Q_INVOKABLE static QString aspectLabel(const QString &mode);
    // Index of the chapter playing at `ms` in [{time (ms), title}], -1 before the first.
    Q_INVOKABLE static int chapterAt(const QVariantList &chapters, qint64 ms);
    // "Chapter 3" when it has no title.
    Q_INVOKABLE static QString chapterTitle(const QVariantList &chapters, int index);
    // Where to go for "previous chapter": the start of this one when more than
    // 3 s into it, else the one before. -1: the file start.
    Q_INVOKABLE static int previousChapter(const QVariantList &chapters, qint64 ms);

    // The file the preferences live in (tests point it elsewhere).
    static QString prefsPath();
    static void setPrefsPath(const QString &path);

signals:
    void shownChanged();
    void episodesShownChanged();
    void prefsChanged();

private:
    static void loadPrefs();
    static void savePref(const QString &key, const QVariant &value);

    static inline bool s_shown = false;
    static inline bool s_episodesShown = false;
    static inline double s_speed = 1.0;
    static inline QString s_prefsPath;
};
