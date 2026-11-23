#include "playerstats.h"

#include "format.h"

#include <QSettings>
#include <QStandardPaths>
#include <QStringList>
#include <QtMath>

namespace {
struct Prefs {
    bool loaded = false;
    double volume = 1.0;
    double subtitleScale = 1.0;
    QString aspect = QStringLiteral("fit");
};
Prefs &prefs() {
    static Prefs p;
    return p;
}
} // namespace

PlayerStats::PlayerStats(QObject *parent) : QObject(parent) { loadPrefs(); }

QString PlayerStats::prefsPath() {
    if (!s_prefsPath.isEmpty())
        return s_prefsPath;
    return QStandardPaths::writableLocation(QStandardPaths::AppDataLocation) + "/player.ini";
}

void PlayerStats::setPrefsPath(const QString &path) {
    s_prefsPath = path;
    prefs().loaded = false;
    loadPrefs();
}

void PlayerStats::loadPrefs() {
    Prefs &p = prefs();
    if (p.loaded)
        return;
    p = Prefs{};
    p.loaded = true;
    QSettings file(prefsPath(), QSettings::IniFormat);
    p.volume = qBound(0.0, file.value("volume", 1.0).toDouble(), 1.0);
    p.subtitleScale = clampSubtitleScale(file.value("subtitleScale", 1.0).toDouble());
    const QString aspect = file.value("aspect").toString();
    p.aspect = aspectModes().contains(aspect) ? aspect : QStringLiteral("fit");
}

void PlayerStats::savePref(const QString &key, const QVariant &value) {
    QSettings file(prefsPath(), QSettings::IniFormat);
    file.setValue(key, value);
}

double PlayerStats::volume() const { return prefs().volume; }
void PlayerStats::setVolume(double volume) {
    volume = qBound(0.0, volume, 1.0);
    if (qFuzzyCompare(volume + 1, prefs().volume + 1))
        return;
    prefs().volume = volume;
    savePref("volume", volume);
    emit prefsChanged();
}

double PlayerStats::subtitleScale() const { return prefs().subtitleScale; }
void PlayerStats::setSubtitleScale(double scale) {
    scale = clampSubtitleScale(scale);
    if (qFuzzyCompare(scale, prefs().subtitleScale))
        return;
    prefs().subtitleScale = scale;
    savePref("subtitleScale", scale);
    emit prefsChanged();
}

QString PlayerStats::aspect() const { return prefs().aspect; }
void PlayerStats::setAspect(const QString &aspect) {
    const QString known = aspectModes().contains(aspect) ? aspect : QStringLiteral("fit");
    if (known == prefs().aspect)
        return;
    prefs().aspect = known;
    savePref("aspect", known);
    emit prefsChanged();
}

void PlayerStats::setSpeed(double speed) {
    speed = qBound(speedSteps().first(), speed, speedSteps().last());
    if (qFuzzyCompare(speed, s_speed))
        return;
    s_speed = speed;
    emit prefsChanged();
}

QVariantList PlayerStats::speeds() const {
    QVariantList list;
    for (double s : speedSteps())
        list << s;
    return list;
}

const QList<double> &PlayerStats::speedSteps() {
    static const QList<double> steps{0.25, 0.5, 0.75, 1.0, 1.25, 1.5, 1.75, 2.0, 2.5, 3.0, 4.0};
    return steps;
}

double PlayerStats::stepSpeed(double current, int direction) {
    const QList<double> &steps = speedSteps();
    if (direction > 0) {
        for (double s : steps)
            if (s > current + 1e-6)
                return s;
        return steps.last();
    }
    for (auto it = steps.rbegin(); it != steps.rend(); ++it)
        if (*it < current - 1e-6)
            return *it;
    return steps.first();
}

QString PlayerStats::speedLabel(double speed) {
    return QString::number(qRound(speed * 100) / 100.0) + QStringLiteral("×");
}

QString PlayerStats::delayLabel(qint64 ms) {
    if (ms == 0)
        return QStringLiteral("0 s");
    const QString number = QString::number(qAbs(ms) / 1000.0, 'f', ms % 100 == 0 ? 1 : 2);
    return (ms > 0 ? QStringLiteral("+") : QStringLiteral("−")) + number + QStringLiteral(" s");
}

double PlayerStats::clampSubtitleScale(double scale) {
    if (!qIsFinite(scale) || scale <= 0)
        return 1.0;
    return qBound(0.5, scale, 3.0);
}

QStringList PlayerStats::aspectModes() { return {"fit", "crop", "stretch", "16:9", "4:3"}; }

QVariantMap PlayerStats::aspectProperties(const QString &mode) {
    return {{"keepaspect", mode == "stretch" ? "no" : "yes"},
            {"panscan", mode == "crop" ? "1.0" : "0.0"},
            {"video-aspect-override", mode == "16:9" || mode == "4:3" ? mode : QStringLiteral("no")}};
}

QString PlayerStats::aspectLabel(const QString &mode) {
    if (mode == "crop")
        return tr("Crop");
    if (mode == "stretch")
        return tr("Stretch");
    if (mode == "16:9" || mode == "4:3")
        return mode;
    return tr("Best fit");
}

int PlayerStats::chapterAt(const QVariantList &chapters, qint64 ms) {
    int found = -1;
    for (int i = 0; i < chapters.size(); ++i)
        if (chapters.at(i).toMap().value("time").toLongLong() <= ms)
            found = i;
    return found;
}

QString PlayerStats::chapterTitle(const QVariantList &chapters, int index) {
    if (index < 0 || index >= chapters.size())
        return {};
    const QString title = chapters.at(index).toMap().value("title").toString().trimmed();
    return title.isEmpty() ? tr("Chapter %1").arg(index + 1) : title;
}

int PlayerStats::previousChapter(const QVariantList &chapters, qint64 ms) {
    const int current = chapterAt(chapters, ms);
    if (current < 0)
        return -1;
    if (ms - chapters.at(current).toMap().value("time").toLongLong() > 3000)
        return current;
    return current - 1;
}

QString PlayerStats::line(bool directPlay, double fileProgress, int peers, double downloadSpeed) {
    QStringList parts;
    // Direct Play keeps video in RAM, so a percentage means nothing there.
    if (directPlay)
        parts << tr("Direct Play · streaming from RAM");
    else if (fileProgress >= 0)
        parts << tr("%1% downloaded").arg(int(qBound(0.0, fileProgress, 1.0) * 100));
    if (peers >= 0)
        parts << tr("%n peers", "", peers) + " · " + Format::speed(downloadSpeed);
    return parts.join(QStringLiteral("  ·  "));
}

QString PlayerStats::buffered(qint64 positionMs, qint64 cacheEndMs) {
    const qint64 ahead = qMax<qint64>(0, cacheEndMs - positionMs);
    return ahead >= 1000 ? tr("buffered %1").arg(Format::clock(double(ahead))) : QString();
}

QString PlayerStats::fileLine(double fileProgress, double fileLength, double uploadSpeed) {
    if (fileLength <= 0 || fileProgress < 0)
        return {};
    const double progress = qBound(0.0, fileProgress, 1.0);
    QString text = tr("File %1% · %2 of %3")
                       .arg(int(100 * progress))
                       .arg(Format::bytes(fileLength * progress), Format::bytes(fileLength));
    if (uploadSpeed > 0)
        text += " · ↑ " + Format::speed(uploadSpeed);
    return text;
}
