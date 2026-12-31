#include <QDir>
#include <QFile>
#include <QJsonArray>
#include <QJsonObject>
#include <QTemporaryDir>
#include <QJsonDocument>
#include <QtTest>

#include "addsession.h"
#include "autostart.h"
#include "idleinhibit.h"
#include "battery.h"
#include "connections.h"
#include "engine.h"
#include "format.h"
#include "library.h"
#include "libraryproxy.h"
#include "links.h"
#include "nativefilepicker.h"
#include "platform.h"
#include "policy.h"
#include "settings.h"
#include "playback.h"
#include "piecegrid.h"
#include "pipwindow.h"
#include "playerstats.h"
#include "series.h"
#include "subtitles.h"
#include "theme.h"
#include "updater.h"
#include "translator.h"
#include "tray.h"
#include "worldmap.h"
#include "notifier.h"
#include "trackprefs.h"

#include <QElapsedTimer>
#include <QImage>
#include <QNetworkInformation>
#include <QPainter>
#include <QSignalSpy>
#include <QQmlEngine>
#include <QQmlComponent>

static QJsonObject file(int index, const QString &path, double length, const QString &type = {}) {
    return {{"index", index}, {"name", path.section('/', -1)}, {"path", path}, {"length", length}, {"type", type}};
}

static QVariantMap countryRow(const char *code, int count, const char *name, double lon, double lat) {
    return QVariantMap{{"code", QString::fromUtf8(code)},
                       {"count", count},
                       {"name", QString::fromUtf8(name)},
                       {"longitude", lon},
                       {"latitude", lat}};
}

class TorrentPlayerTests : public QObject {
    Q_OBJECT

private slots:
    void magnetHashes() {
        QCOMPARE(Links::magnetInfoHash("magnet:?xt=urn:btih:08ADA5A7A6183AAE1E09D831DF6748D566095A10&dn=Sintel"),
                 QString("08ada5a7a6183aae1e09d831df6748d566095a10"));
        // Base32 form of the same hash.
        QCOMPARE(Links::magnetInfoHash("magnet:?xt=urn:btih:BCW2LJ5GDA5K4HQJ3AY56Z2I2VTASWQQ"),
                 QString("08ada5a7a6183aae1e09d831df6748d566095a10"));
        QCOMPARE(Links::magnetInfoHash("magnet:?xt=urn:btmh:1220" + QString(64, 'a')), QString(64, 'a'));
        QVERIFY(Links::magnetInfoHash("magnet:?dn=nothing").isEmpty());
        QVERIFY(Links::magnetInfoHash("https://example.com").isEmpty());
    }

    void classifiesInput() {
        QTemporaryDir dir;
        const QString path = dir.filePath("a.torrent");
        QFile f(path);
        QVERIFY(f.open(QIODevice::WriteOnly));
        f.write("d4:infod");
        f.close();
        QCOMPARE(Links::classify("magnet:?xt=urn:btih:08ada5a7a6183aae1e09d831df6748d566095a10"), Links::Kind::Magnet);
        QCOMPARE(Links::classify("magnet:?dn=x"), Links::Kind::Invalid);
        QCOMPARE(Links::classify("https://example.com/a.torrent"), Links::Kind::TorrentUrl);
        QCOMPARE(Links::classify(path), Links::Kind::TorrentFile);
        QCOMPARE(Links::classify("file://" + path), Links::Kind::TorrentFile);
        QCOMPARE(Links::classify("hello"), Links::Kind::Invalid);
        QCOMPARE(Links::classify(""), Links::Kind::Invalid);
    }

    void fileKinds() {
        QVERIFY(Links::isVideo("a.MKV"));
        QVERIFY(Links::isVideo("a.bin", "video/mp4"));
        QVERIFY(!Links::isVideo("a.srt"));
        QVERIFY(Links::isSubtitle("a.en.srt"));
        QVERIFY(Links::subtitleMatches("Movie.mkv", "Movie.en.srt"));
        QVERIFY(!Links::subtitleMatches("Movie.mkv", "Other.en.srt"));
    }

    void defaultSelectionPicksVideosAndSubtitles() {
        const QJsonArray files{file(0, "S/Sintel.de.srt", 10), file(1, "S/Sintel.mp4", 100, "video/mp4"),
                               file(2, "S/poster.jpg", 5), file(3, "S/readme.txt", 1)};
        QCOMPARE(AddSession::defaultSelection(files), (QList<int>{0, 1}));
        const QJsonArray noVideo{file(0, "a.iso", 10), file(1, "b.txt", 1)};
        QCOMPARE(AddSession::defaultSelection(noVideo), (QList<int>{0, 1}));
    }

    void formats() {
        QLocale::setDefault(QLocale::c());
        QCOMPARE(Format::clock(0), QString("0:00"));
        QCOMPARE(Format::clock(65000), QString("1:05"));
        QCOMPARE(Format::clock(3723000), QString("1:02:03"));
        QCOMPARE(Format::eta(0), QString());
        QCOMPARE(Format::eta(40), QString("40 s"));
        QCOMPARE(Format::eta(300), QString("5 min"));
        QCOMPARE(Format::eta(3 * 3600 + 240), QString("3 h 4 min"));
        QCOMPARE(Format::percent(0.42), QString("42%"));
        QCOMPARE(Format::percent(0.9965), QString("99.6%"));
        QCOMPARE(Format::percent(1), QString("100%"));
        QVERIFY(Format::bytes(129241752).contains("MB"));
    }

    void parsesSubRip() {
        const QByteArray srt = "1\r\n00:00:01,000 --> 00:00:02,500\r\n<i>Hello</i>\r\nthere\r\n\r\n"
                               "2\r\n00:00:03,000 --> 00:00:04,000\r\nSecond\r\n";
        Subtitles s;
        s.setCues(Subtitles::parse(srt), "x");
        QCOMPARE(s.cues().size(), 2);
        QCOMPARE(s.textAt(500), QString());
        QCOMPARE(s.textAt(1500), QString("Hello\nthere"));
        QCOMPARE(s.textAt(2700), QString());
        QCOMPARE(s.textAt(3500), QString("Second"));
    }

    void parsesWebVtt() {
        const QByteArray vtt = "WEBVTT\n\n00:01.000 --> 00:02.000 align:start\nHi\n\n01:00:00.000 --> 01:00:01.000\nLate\n";
        const auto cues = Subtitles::parse(vtt);
        QCOMPARE(cues.size(), 2);
        QCOMPARE(cues[0].start, 1000);
        QCOMPARE(cues[1].start, 3600000);
    }

    void libraryEntryRoundTrips() {
        Library::Entry e;
        e.key = "abc";
        e.magnet = "magnet:?xt=urn:btih:abc";
        e.name = "Name";
        e.selected = {1, 3};
        e.files = QJsonArray{file(1, "a/b.mkv", 5)};
        e.paused = true;
        e.exported = {3};
        e.positions = {{"1", 42000.0}};
        e.lastFile = 1;
        const Library::Entry back = Library::fromJson(Library::toJson(e));
        QCOMPARE(back.key, e.key);
        QCOMPARE(back.selected, e.selected);
        QCOMPARE(back.paused, true);
        QCOMPARE(back.exported, e.exported);
        QCOMPARE(back.positions.value("1").toDouble(), 42000.0);
        QCOMPARE(back.lastFile, 1);
    }

    void libraryPersistsAndKeepsExportsInsideSaveFolder() {
        QTemporaryDir dir;
        Engine engine(dir.filePath("engine"));
        {
            Library library(&engine, dir.filePath("data"), dir.filePath("save"));
            library.adopt("id", "hash1", "magnet:?xt=urn:btih:hash1", "Show",
                          QJsonArray{file(0, "Show/../../evil.mkv", 10), file(1, "Show/ep.srt", 1)}, {0}, "d4:infoe");
            QCOMPARE(library.count(), 1);
            const auto *e = library.entry("hash1");
            QVERIFY(e);
            const QString path = library.exportPath(*e, 0);
            QVERIFY2(path.startsWith(dir.filePath("save") + "/"), qPrintable(path));
            QVERIFY(!path.contains(".."));
        }
        Library reloaded(&engine, dir.filePath("data"), dir.filePath("save"));
        QCOMPARE(reloaded.count(), 1);
        QCOMPARE(reloaded.entry("hash1")->name, QString("Show"));
        QVERIFY(QFile::exists(dir.filePath("data/torrents/hash1.torrent")));
        reloaded.remove("hash1", false);
        QCOMPARE(reloaded.count(), 0);
        QVERIFY(!QFile::exists(dir.filePath("data/torrents/hash1.torrent")));
    }

    void displayStates() {
        Library::Entry e;
        QCOMPARE(Library::displayState(e), QString("starting"));
        e.id = "x";
        QCOMPARE(Library::displayState(e), QString("fetching"));
        e.ready = true;
        QCOMPARE(Library::displayState(e), QString("searching"));
        e.peers = 3;
        QCOMPARE(Library::displayState(e), QString("waiting"));
        e.downloadSpeed = 10;
        QCOMPARE(Library::displayState(e), QString("downloading"));
        e.paused = true;
        QCOMPARE(Library::displayState(e), QString("paused"));
        e.error = "boom";
        QCOMPARE(Library::displayState(e), QString("error"));
    }

    void themeFallsBack() {
        QTemporaryDir dir;
        Theme theme(dir.path());
        QCOMPARE(theme.accent(), QString("#FFD60A"));
        QCOMPARE(theme.accentForeground(), QString("black"));
    }

    void themeCornersWithoutHyprland() {
        const QByteArray signature = qgetenv("HYPRLAND_INSTANCE_SIGNATURE");
        qunsetenv("HYPRLAND_INSTANCE_SIGNATURE");
        Theme theme;
        QCOMPARE(theme.radius(), 12);
        if (!signature.isEmpty())
            qputenv("HYPRLAND_INSTANCE_SIGNATURE", signature);
    }

    void themeReadsAccent() {
        QTemporaryDir dir;
        QDir(dir.path()).mkpath("theme");
        QFile colors(dir.path() + "/theme/colors.toml");
        QVERIFY(colors.open(QIODevice::WriteOnly));
        colors.write("accent = \"#112233\"\n");
        colors.close();
        Theme theme(dir.path());
        QCOMPARE(theme.accent(), QString("#112233"));
        QCOMPARE(theme.accentForeground(), QString("white"));
    }

    void translatorFallsBackToEnglish() {
        QTemporaryDir dir;
        Translator translator(dir.path() + "/language", dir.path());
        QCOMPARE(translator.language(), QString("en"));
        QVERIFY(translator.translate("Main", "Save").isNull());
    }

    void englishPlurals() {
        QTemporaryDir dir;
        Translator translator(dir.path() + "/language", ":/nothing");
        // The shipped catalog is compiled into the app; check its JSON directly.
        QFile catalog(QStringLiteral(SRCDIR "/../src/i18n/en.json"));
        QVERIFY(catalog.open(QIODevice::ReadOnly));
        const auto object = QJsonDocument::fromJson(catalog.readAll()).object();
        QCOMPARE(object.value("%n peers").toObject().value("one").toString(), QString("%n peer"));
    }

    // --- shared/policy.json and settings ---

    void policyLoads() {
        const Policy &compiled = Policy::instance();
        QVERIFY2(compiled.isValid(), qPrintable(compiled.error()));
        const Policy file = Policy::load(SRCDIR "/../../shared/policy.json");
        QVERIFY2(file.isValid(), qPrintable(file.error()));
        QCOMPARE(compiled.root(), file.root());
        QVERIFY(!Policy::load("/nonexistent/policy.json").isValid());
        QCOMPARE(compiled.ramCacheStepsMiB(),
                 QList<int>({16, 24, 32, 48, 64, 96, 128, 192, 256, 384, 512, 768, 1024}));
        // Android-only settings stay out of the desktop.
        QVERIFY(!compiled.settingKeys().contains("playbackMethod"));
        QVERIFY(compiled.settingKeys("android").contains("playbackMethod"));
        // builtInPlayer is shared; desktop uses it for built-in vs mpv window.
        QVERIFY(compiled.settingKeys().contains("builtInPlayer"));
        QVERIFY(compiled.settingKeys("android").contains("builtInPlayer"));
        QCOMPARE(compiled.defaultValue("builtInPlayer").toBool(), true);
        // Every setting says whether Android shows it and has a default.
        for (const QString &key : compiled.settingKeys("android")) {
            QVERIFY2(compiled.setting(key).value("visible").isBool(), qPrintable(key));
            QVERIFY2(compiled.defaultValue(key).isValid(), qPrintable(key));
        }
        // The fixed playback mode and hidden engine switches Android uses.
        const QJsonObject play = compiled.play(), engine = compiled.engine();
        QVERIFY(play.value("boost").toBool() && play.value("fileOnly").toBool() && play.value("adaptiveBuffer").toBool());
        QVERIFY(!play.value("burstAwareBuffer").toBool() && !play.value("preloadStart").toBool());
        QVERIFY(play.value("playNext").toBool());
        QVERIFY(engine.value("ghostProMode").toBool() && !engine.value("ghostMode").toBool());
        QVERIFY(engine.value("claudeSeekMode").toBool() && !engine.value("deadlineSeek").toBool());
        QCOMPARE(engine.value("dialRatePerSec").toInt(), 30);
    }

    void settingsDefaultsMatchPolicy() {
        QTemporaryDir dir;
        Settings settings(dir.filePath("settings.json"));
        const Policy &policy = Policy::instance();
        QVERIFY(!settings.keys().isEmpty());
        for (const QString &key : settings.keys())
            QCOMPARE(settings.value(key), policy.defaultValue(key));
        // Android's UiState / LibrarySession defaults.
        QCOMPARE(settings.directPlayDefault(), false);
        QCOMPARE(settings.idleDropMinutes(), 15);
        QCOMPARE(settings.builtInPlayer(), true);
        QCOMPARE(settings.networkPolicy(), QString("ANY"));
        QCOMPARE(settings.downloadRateKiB(), 0);
        QCOMPARE(settings.maxPeers(), 55);
        QCOMPARE(settings.antiDpiEnabled(), false);
        QCOMPARE(settings.seedingEnabled(), true);
        QCOMPARE(settings.seedRatioMilli(), 2000);
        QCOMPARE(settings.seedTimeMinutes(), 180);
        QCOMPARE(settings.seedUploadKiB(), 0);
        QCOMPARE(settings.seedWiFiOnly(), true);
        QCOMPARE(settings.seedChargingOnly(), false);
        QCOMPARE(settings.pauseOnLowBattery(), false);
        QCOMPARE(settings.ramCacheAuto(), true);
        QCOMPARE(settings.value("ramCacheMiB").toInt(), 64);
        QVERIFY(settings.ramCacheMiB() == 64 || settings.ramCacheMiB() == 128);
        QCOMPARE(settings.ramCacheBytes(), qint64(settings.ramCacheMiB()) * 1024 * 1024);
    }

    void autoRamCacheMatchesAndroid() {
        // RamCachePolicyTest.kt cases with a low-memory threshold below a tenth of RAM,
        // so Android reserves the same; results follow RamCachePolicy.kt's 128 MiB cap.
        const qint64 gib = 1024LL * 1024 * 1024;
        QCOMPARE(autoRamCacheMiB(8 * gib, 4 * gib, 1), 128);
        QCOMPARE(autoRamCacheMiB(8 * gib, 4 * gib, 2), 128);
        QCOMPARE(autoRamCacheMiB(8 * gib, 4 * gib, 4), 128);
        QCOMPARE(autoRamCacheMiB(8 * gib, 4 * gib, 5), 64);
        QCOMPARE(autoRamCacheMiB(8 * gib, gib + gib / 2, 1), 128);
        QCOMPARE(autoRamCacheMiB(8 * gib, gib / 2, 1), 64);
        QCOMPARE(autoRamCacheMiB(16 * gib, 10 * gib, 0), 128);
        QCOMPARE(autoRamCacheMiB(0, 0, -1), 64);
        QCOMPARE(autoRamCacheMiB(8 * gib, -1, 1), 64);
        const Policy::RamRule rule = Policy::instance().ramRule();
        QCOMPARE(rule.reserveTotalDivisor, 10);
        QCOMPARE(rule.budgetTotalDivisor, 16);
        QCOMPARE(rule.budgetAvailableDivisor, 4);
        QCOMPARE(rule.autoStepsMiB, QList<int>({128, 64}));
        QCOMPARE(rule.minMiB, 64);
    }

    void readsMemInfo() {
        QTemporaryDir dir;
        QFile f(dir.filePath("meminfo"));
        QVERIFY(f.open(QIODevice::WriteOnly));
        f.write("MemTotal:       16000000 kB\nMemFree:  100 kB\nMemAvailable:    8000000 kB\n");
        f.close();
        qint64 total = 0, available = 0;
        QVERIFY(readMemInfo(total, available, f.fileName()));
        QCOMPARE(total, 16000000LL * 1024);
        QCOMPARE(available, 8000000LL * 1024);
        QVERIFY(!readMemInfo(total, available, dir.filePath("missing")));
    }

    void settingsSaveAndReload() {
        QTemporaryDir dir;
        const QString path = dir.filePath("sub/settings.json");
        {
            Settings settings(path);
            QSignalSpy spy(&settings, &Settings::settingChanged);
            settings.setMaxPeers(120);
            settings.setSeedingEnabled(false);
            settings.setNetworkPolicy("WIFI_ONLY");
            settings.setDownloadRateKiB(4096);
            settings.setRamCacheMiB(256);
            QCOMPARE(spy.count(), 5);
            settings.setMaxPeers(120);
            QCOMPARE(spy.count(), 5);
            QVERIFY(!settings.ramCacheAuto());
            QCOMPARE(settings.ramCacheMiB(), 256);
            QVERIFY(settings.save());
        }
        {
            Settings settings(path);
            QCOMPARE(settings.maxPeers(), 120);
            QCOMPARE(settings.seedingEnabled(), false);
            QCOMPARE(settings.networkPolicy(), QString("WIFI_ONLY"));
            QCOMPARE(settings.downloadRateKiB(), 4096);
            QCOMPARE(settings.ramCacheAuto(), false);
            QCOMPARE(settings.ramCacheBytes(), 256LL * 1024 * 1024);
            // Out-of-range values are clamped or fall back, as Android's coerceIn does.
            settings.setMaxPeers(9999);
            QCOMPARE(settings.maxPeers(), 500);
            settings.setDownloadRateKiB(3000);
            QCOMPARE(settings.downloadRateKiB(), 0);
            settings.setNetworkPolicy("BOGUS");
            QCOMPARE(settings.networkPolicy(), QString("ANY"));
            settings.reset();
            QCOMPARE(settings.maxPeers(), 55);
            QCOMPARE(settings.ramCacheAuto(), true);
        }
        {
            Settings settings(path);  // reset() saved
            QCOMPARE(settings.maxPeers(), 55);
            QCOMPARE(settings.seedingEnabled(), true);
        }
        // A broken or hand-edited file still loads.
        QFile f(path);
        QVERIFY(f.open(QIODevice::WriteOnly));
        f.write(R"({"maxPeers": 2, "seedWiFiOnly": "yes", "ramCacheMiB": 96})");
        f.close();
        Settings settings(path);
        QCOMPARE(settings.maxPeers(), 8);
        QCOMPARE(settings.seedWiFiOnly(), true);
        QCOMPARE(settings.ramCacheAuto(), false);  // a chosen size without the Auto flag
        QCOMPARE(settings.ramCacheMiB(), 96);
    }

    void engineGetsAndroidStartRequests() {
        QTemporaryDir dir;
        Settings settings(dir.filePath("settings.json"));
        settings.setRamCacheMiB(128);
        DeviceConditions device;
        const QList<EngineRequest> r = EngineSettings::startRequests(settings, device);
        auto at = [&](int i) { return r.value(i).body; };
        QCOMPARE(r.size(), 16);
        QCOMPARE(at(0), QJsonObject({{"maxPeers", 55}}));
        QCOMPARE(at(1), QJsonObject({{"downloadRateBytesSec", 0}}));
        QCOMPARE(at(2), QJsonObject({{"dialRatePerSec", 30}}));
        QCOMPARE(at(3), QJsonObject({{"peerExploration", false}}));
        QCOMPARE(at(4), QJsonObject({{"ghostMode", false}}));
        QCOMPARE(at(5), QJsonObject({{"ghostProMode", true}}));
        QCOMPARE(at(6), QJsonObject({{"claudeSeekMode", true}}));
        QCOMPARE(at(7), QJsonObject({{"hedgeRequests", true}}));
        QCOMPARE(at(8), QJsonObject({{"slowPeerYield", true}}));
        QCOMPARE(at(9), QJsonObject({{"dropChokers", true}}));
        QCOMPARE(at(10), QJsonObject({{"deadlineSeek", false}}));
        QCOMPARE(at(11), QJsonObject({{"idleDropMinutes", 15}}));
        QCOMPARE(at(12), QJsonObject({{"ramCacheBytes", 128LL * 1024 * 1024}}));
        QCOMPARE(at(13), QJsonObject({{"seedingEnabled", true}, {"seedingAllowed", true}, {"seedRatioMilli", 2000},
                                      {"seedTimeMinutes", 180}, {"uploadRateBytesSec", 0}}));
        QCOMPARE(at(14), QJsonObject({{"payloadTransfersAllowed", true}}));
        QCOMPARE(r[15].path, QString("/bypass"));
        QCOMPARE(at(15), QJsonObject({{"enabled", false}}));
        for (int i = 0; i < 15; ++i)
            QCOMPARE(r[i].path, QString("/settings"));

        // Seeding pauses while playing, off Wi-Fi when asked, and sends no upload rate when off.
        device.playing = true;
        QVERIFY(!EngineSettings::seedingAllowed(settings, device));
        device.playing = false;
        device.wifi = false;
        QVERIFY(!EngineSettings::seedingAllowed(settings, device));
        settings.setNetworkPolicy("WIFI_ONLY");
        QVERIFY(!EngineSettings::networkAllowed(settings, device));
        settings.setPauseOnLowBattery(true);
        device = {};
        device.charging = false;
        device.batteryPercent = 10;
        QVERIFY(EngineSettings::batteryPaused(settings, device));
        settings.setSeedingEnabled(false);
        const QList<EngineRequest> seeding = EngineSettings::requestsFor("seedingEnabled", settings, device);
        QCOMPARE(seeding.size(), 1);
        QCOMPARE(seeding[0].body.value("uploadRateBytesSec").toInteger(), 0);
    }

    void engineHearsSettingChanges() {
        QTemporaryDir dir;
        Settings settings(dir.filePath("settings.json"));
        QList<EngineRequest> sent;
        EngineSettings engineSettings(&settings, [&](const QString &path, const QJsonObject &body, Engine::Reply reply) {
            sent << EngineRequest{path, body};
            if (reply)
                reply(QJsonObject{{"ramCacheBytes", 192LL * 1024 * 1024}}, 200);
        });
        engineSettings.applyAll();
        QCOMPARE(sent.size(), 16);
        QCOMPARE(settings.ramCacheMiB(), 192);  // what the engine applied
        sent.clear();
        // A dragged slider: only the last value goes out.
        for (int n = 60; n <= 80; ++n)
            settings.setMaxPeers(n);
        settings.setAntiDpiEnabled(true);
        QTRY_COMPARE(sent.size(), 2);
        QVERIFY(sent.contains(EngineRequest{"/settings", {{"maxPeers", 80}}}));
        QVERIFY(sent.contains(EngineRequest{"/bypass", {{"enabled", true}}}));
        sent.clear();
        settings.setDirectPlayDefault(true);  // app-only setting
        QTest::qWait(400);
        QVERIFY(sent.isEmpty());
    }

    // The settings screen draws from the catalog: every shared setting must be drawable there.
    void policyCatalogIsComplete() {
        const Policy &policy = Policy::instance();
        const QStringList order = policy.engine().value("startOrder").toVariant().toStringList();
        QStringList pages;
        for (const QVariant &page : policy.categories())
            pages << page.toMap().value("id").toString();
        QCOMPARE(pages, (QStringList{"playback", "appearance", "storage", "connections", "seeding",
                                     "maintenance", "experimental", "about"}));
        for (const QString &key : policy.settingKeys("android") + policy.settingKeys("desktop")) {
            const QJsonObject s = policy.setting(key);
            const QVariantMap row = policy.catalogRow(key);
            QVERIFY2(!row.isEmpty(), qPrintable(key));
            QVERIFY2(row.value("kind").toString() == s.value("kind").toString(), qPrintable(key));
            QVERIFY2(!s.value("title").toString().isEmpty(), qPrintable(key));
            QVERIFY2(pages.contains(row.value("category").toString()), qPrintable(key));
            const int options = row.value("options").toList().size();
            QVERIFY2(row.value("optionLabels").toList().size() == options, qPrintable(key));
            const int summaries = row.value("optionSummaries").toList().size();
            QVERIFY2(summaries == 0 || summaries == options, qPrintable(key));
            const QString parent = row.value("showWhen").toString();
            QVERIFY2(parent.isEmpty() || policy.defaultValue(parent).typeId() == QMetaType::Bool, qPrintable(key));
            for (const QString &request : policy.engineBinding(key).requests)
                QVERIFY2(order.contains(request), qPrintable(key + ": " + request));
        }
    }

    void settingsCatalogForTheScreen() {
        QTemporaryDir dir;
        Settings settings(dir.filePath("settings.json"));
        QHash<QString, QVariantMap> rows;
        QStringList keys;
        for (const QVariant &row : settings.catalog()) {
            keys << row.toMap().value("key").toString();
            rows.insert(keys.last(), row.toMap());
        }
        // Everything the desktop showed before the catalog; nothing that is Android's alone.
        for (const char *key : {"builtInPlayer", "directPlayDefault", "idleDropMinutes", "networkPolicy", "downloadRateKiB",
                                "maxPeers", "antiDpiEnabled", "seedingEnabled", "seedRatioMilli", "seedTimeMinutes",
                                "seedUploadKiB", "seedWiFiOnly", "seedChargingOnly", "pauseOnLowBattery", "ramCacheAuto",
                                "ramCacheMiB", "reducedEffects"})
            QVERIFY2(keys.contains(key), key);
        for (const char *key : {"playbackMethod", "rememberBrightness", "darkTheme", "appTheme", "dynamicColors"})
            QVERIFY2(!keys.contains(key), key);
        QVERIFY(keys.indexOf("networkPolicy") < keys.indexOf("maxPeers"));
        QCOMPARE(rows["ramCacheMiB"].value("steps").toList().size(), 13);
        // Writes from the screen: choosing a memory size turns Auto off.
        settings.set("ramCacheMiB", 256);
        QCOMPARE(settings.ramCacheAuto(), false);
        QCOMPARE(settings.values().value("ramCacheMiB").toInt(), 256);
        settings.set("ramCacheAuto", true);
        QCOMPARE(settings.ramCacheAuto(), true);
        QCOMPARE(settings.values().value("ramCacheMiB").toInt(), settings.ramCacheMiB());
        settings.set("maxPeers", 9999);
        QCOMPARE(settings.maxPeers(), 500);
    }

    // The point of the catalog: settings no C++ knows about, added to policy.json only.
    void newCatalogSettingNeedsNoCode() {
        QTemporaryDir dir;
        QJsonObject root = Policy::instance().root();
        QJsonObject all = root.value("settings").toObject();
        all.insert("madeUpSlots", QJsonObject{
            {"default", 4}, {"visible", true}, {"min", 1}, {"max", 20}, {"unit", "slots"},
            {"category", "connections"}, {"card", "Network"}, {"order", 35}, {"kind", "slider"},
            {"title", "Made-up slots"}, {"summary", "Only in this test."},
            {"engine", QJsonObject{{"route", "/made-up"}, {"field", "slotBytes"}, {"multiply", 1024}}}});
        // "seed..." and another "enabled" field: neither may be taken for the built-in ones.
        all.insert("seedMadeUp", QJsonObject{
            {"default", false}, {"visible", true}, {"kind", "switch"}, {"title", "Made-up switch"}, {"category", "madeUpPage"},
            {"engine", QJsonObject{{"route", "/seed-made-up"}, {"field", "enabled"}}}});
        all.insert("madeUpMode", QJsonObject{
            {"default", "A"}, {"visible", true}, {"options", QJsonArray{"A", "B"}},
            {"engine", QJsonObject{{"route", "/settings"}, {"field", "madeUpMode"}}}});
        all.insert("madeUpPhoneOnly", QJsonObject{{"default", true}, {"visible", true}, {"platforms", QJsonArray{"android"}}});
        root.insert("settings", all);
        QFile file(dir.filePath("policy.json"));
        QVERIFY(file.open(QIODevice::WriteOnly));
        file.write(QJsonDocument(root).toJson());
        file.close();
        const Policy policy = Policy::load(file.fileName());
        QVERIFY2(policy.isValid(), qPrintable(policy.error()));
        const QString path = dir.filePath("settings.json");

        {
            Settings settings(path, policy);
            // In the model, in its place, with what the row needs.
            QHash<QString, QVariantMap> rows;
            QStringList keys;
            for (const QVariant &row : settings.catalog()) {
                keys << row.toMap().value("key").toString();
                rows.insert(keys.last(), row.toMap());
            }
            QCOMPARE(keys.indexOf("madeUpSlots"), keys.indexOf("maxPeers") + 1);
            QCOMPARE(rows["madeUpSlots"].value("kind").toString(), QString("slider"));
            QCOMPARE(rows["madeUpSlots"].value("title").toString(), QString("Made-up slots"));
            QCOMPARE(rows["madeUpSlots"].value("max").toInt(), 20);
            QCOMPARE(rows["madeUpMode"].value("kind").toString(), QString("choice"));  // told from its options
            QCOMPARE(rows["madeUpMode"].value("title").toString(), QString("Made up mode"));
            QVERIFY(!keys.contains("madeUpPhoneOnly"));
            const QVariantMap page = settings.categories().last().toMap();  // a page nobody described
            QVERIFY(QStringList({"madeUpPage", "other"}).contains(page.value("id").toString()));

            // The engine hears it at start, after Android's requests ...
            QList<EngineRequest> sent;
            EngineSettings engineSettings(&settings, [&](const QString &p, const QJsonObject &body, Engine::Reply) {
                sent << EngineRequest{p, body};
            });
            engineSettings.applyAll();
            QCOMPARE(sent.size(), 16 + 3);
            QCOMPARE(sent[15].path, QString("/bypass"));
            QVERIFY(sent.contains(EngineRequest{"/made-up", {{"slotBytes", 4096}}}));
            QVERIFY(sent.contains(EngineRequest{"/seed-made-up", {{"enabled", false}}}));
            QVERIFY(sent.contains(EngineRequest{"/settings", {{"madeUpMode", "A"}}}));
            // ... and on change, clamped to its range.
            sent.clear();
            settings.set("madeUpSlots", 999);
            settings.set("seedMadeUp", true);
            settings.set("madeUpMode", "nonsense");
            QCOMPARE(settings.values().value("madeUpSlots").toInt(), 20);
            QCOMPARE(settings.values().value("madeUpMode").toString(), QString("A"));
            QTRY_COMPARE(sent.size(), 2);
            QVERIFY(sent.contains(EngineRequest{"/made-up", {{"slotBytes", 20480}}}));
            QVERIFY(sent.contains(EngineRequest{"/seed-made-up", {{"enabled", true}}}));
            QVERIFY(settings.save());
        }
        Settings reloaded(path, policy);
        QCOMPARE(reloaded.value("madeUpSlots").toInt(), 20);
        QCOMPARE(reloaded.value("seedMadeUp").toBool(), true);
        // A saved value outside the range comes back inside it.
        QFile saved(path);
        QVERIFY(saved.open(QIODevice::WriteOnly));
        saved.write(R"({"madeUpSlots": -5})");
        saved.close();
        Settings edited(path, policy);
        QCOMPARE(edited.value("madeUpSlots").toInt(), 1);
    }

    void parsesConnectionsSnapshot() {
        const QJsonObject root = QJsonDocument::fromJson(R"({
            "id":"abc","paused":false,
            "peers":[
                {"address":"8.8.8.8:1234","transport":"TCP","client":"Local peer",
                 "downloaded":4096,"uploaded":1024,"country":"US"},
                {"address":"203.0.113.1:6881","transport":"uTP","client":"qBittorrent",
                 "downloaded":100,"uploaded":50,"country":"DE","source":"C",
                 "bittorrentVersion":"v2","downloadRate":2048.5,"peerCompletion":0.42},
                {"address":"2001:db8::1:51413","transport":"TCP","client":"",
                 "downloaded":0,"uploaded":0}
            ]
        })").object();
        QVERIFY(!Connections::parsePaused(root));
        const auto peers = Connections::parsePeers(root);
        QCOMPARE(peers.size(), 3);
        QCOMPARE(peers[0].address, QString("8.8.8.8:1234"));
        QCOMPARE(peers[0].country, QString("US"));
        QCOMPARE(peers[0].downloaded, 4096);
        QCOMPARE(peers[0].uploaded, 1024);
        QCOMPARE(peers[0].downloadRate, -1.0);
        QCOMPARE(peers[0].progress, -1.0);
        QVERIFY(!peers[0].holePunched);
        QCOMPARE(peers[1].transport, QString("uTP"));
        QVERIFY(peers[1].holePunched);
        QCOMPARE(peers[1].bittorrentVersion, QString("v2"));
        QCOMPARE(peers[1].downloadRate, 2048.5);
        QCOMPARE(peers[1].progress, 0.42);
        QCOMPARE(peers[2].client, QString());

        const QHash<QString, QVariantMap> labels{
            {"US", {{"code", "US"}, {"name", "United States"}, {"longitude", -100.0}, {"latitude", 40.0}}},
            {"DE", {{"code", "DE"}, {"name", "Germany"}, {"longitude", 10.0}, {"latitude", 51.0}}},
        };
        const QVariantList countries = Connections::countryCounts(peers, labels);
        QCOMPARE(countries.size(), 2);
        // Equal counts sort by country code.
        QCOMPARE(countries[0].toMap().value("code").toString(), QString("DE"));
        QCOMPARE(countries[0].toMap().value("count").toInt(), 1);
        QCOMPARE(countries[0].toMap().value("name").toString(), QString("Germany"));
        QCOMPARE(countries[1].toMap().value("code").toString(), QString("US"));
        QCOMPARE(countries[1].toMap().value("name").toString(), QString("United States"));

        const QJsonObject paused = QJsonDocument::fromJson(R"({"id":"abc","paused":true,"peers":[]})").object();
        QVERIFY(Connections::parsePaused(paused));
        QVERIFY(Connections::parsePeers(paused).isEmpty());
    }

    void swarmPeerSummaryMatchesAndroid() {
        auto peer = [](const QString &version = {}, const QString &source = {},
                       const QString &transport = QStringLiteral("TCP")) {
            PeerInfo row;
            row.address = QStringLiteral("1.2.3.4:1");
            row.transport = transport;
            row.bittorrentVersion = version;
            row.source = source;
            row.holePunched = source == QLatin1String("C");
            return row;
        };
        {
            QVector<PeerInfo> peers{peer(QStringLiteral("v1")), peer(QStringLiteral("v1"), QStringLiteral("C")),
                                    peer(QStringLiteral("v2")), peer(QStringLiteral("v2"), QStringLiteral("C"))};
            for (int i = 0; i < peers.size(); ++i)
                peers[i].address = QStringLiteral("%1.0.0.1:1").arg(i + 1);
            QCOMPARE(Connections::peerSummary(peers),
                     QStringLiteral("4 peers · BT1 2 · BT2 2 · 2 hole-punched"));
        }
        QCOMPARE(Connections::peerSummary({peer(QStringLiteral("v1"), QStringLiteral("Tr")),
                                           peer(QStringLiteral("v1"), QStringLiteral("X"))}),
                 QStringLiteral("2 peers · BT1 2 · BT2 0 · 0 hole-punched"));
        QCOMPARE(Connections::peerSummary({peer(QStringLiteral("v2"), QStringLiteral("Tr"))}),
                 QStringLiteral("1 peer · BT1 0 · BT2 1 · 0 hole-punched"));
        QCOMPARE(Connections::peerSummary({peer(), peer(), peer()}), QStringLiteral("3 peers"));
        QCOMPARE(Connections::peerSummary({peer(QStringLiteral("v1")), peer()}),
                 QStringLiteral("2 peers · BT1 1 · BT2 0"));
        PeerInfo seed = peer(QStringLiteral("v1"), QStringLiteral("Tr"), QStringLiteral("WebSeed"));
        seed.address = QStringLiteral("seed:80");
        QCOMPARE(Connections::peerSummary({peer(QStringLiteral("v1"), QStringLiteral("C")),
                                           peer(QStringLiteral("v2"), QStringLiteral("Tr")), seed}),
                 QStringLiteral("3 peers · BT1 1 · BT2 1 · 1 hole-punched"));
        QCOMPARE(Connections::peerSummary({seed}), QStringLiteral("1 peer · 0 hole-punched"));

        const QVariantList transports = Connections::transportCounts(
            {peer(QStringLiteral("v1"), {}, QStringLiteral("uTP")),
             peer(QStringLiteral("v1"), {}, QStringLiteral("TCP")),
             peer(QStringLiteral("v1"), {}, QStringLiteral("TCP"))});
        QCOMPARE(transports.size(), 2);
        QCOMPARE(transports[0].toMap().value("name").toString(), QStringLiteral("TCP"));
        QCOMPARE(transports[0].toMap().value("count").toInt(), 2);
        QCOMPARE(transports[1].toMap().value("name").toString(), QStringLiteral("uTP"));
    }

    void peerActivityDetectsReceivingAndSending() {
        PeerInfo before;
        before.address = QStringLiteral("1.2.3.4:5000");
        before.transport = QStringLiteral("TCP");
        before.downloaded = 1000;
        before.uploaded = 500;
        QHash<QString, PeerInfo> previous{{peerConnectionKey(before), before}};

        QVector<PeerInfo> receiving{before};
        receiving[0].downloaded = 1500;
        Connections::applyActivity(&receiving, previous);
        QCOMPARE(receiving[0].activity, QStringLiteral("receiving"));

        QVector<PeerInfo> sending{before};
        sending[0].uploaded = 800;
        Connections::applyActivity(&sending, previous);
        QCOMPARE(sending[0].activity, QStringLiteral("sending"));

        QVector<PeerInfo> idle{before};
        Connections::applyActivity(&idle, previous);
        QVERIFY(idle[0].activity.isEmpty());

        // Download growth wins when both counters move.
        QVector<PeerInfo> both{before};
        both[0].downloaded = 1500;
        both[0].uploaded = 800;
        Connections::applyActivity(&both, previous);
        QCOMPARE(both[0].activity, QStringLiteral("receiving"));
    }

    void loadsWorldMapLabels() {
        QFile file(QStringLiteral(":/world-map.json"));
        QVERIFY2(file.open(QIODevice::ReadOnly), "world-map.json missing from resources");
        const auto labels = Connections::loadMapLabels(file.readAll());
        QVERIFY(labels.contains("US"));
        QCOMPARE(labels.value("DE").value("name").toString(), QString("Germany"));
        QVERIFY(labels.value("FJ").value("longitude").toDouble() != 0);
    }

    void prefetchOffsetFollowsBitrate() {
        const qint64 mib = 1 << 20;
        // Halfway through a 100 MiB file starts 2 MiB before the 50 MiB estimate.
        QCOMPARE(PlaybackControl::prefetchOffset(100 * mib, 60000, 120000), 48 * mib);
        // Near the start never goes below zero; past the end stays inside the file.
        QCOMPARE(PlaybackControl::prefetchOffset(100 * mib, 1000, 120000), qint64(0));
        QCOMPARE(PlaybackControl::prefetchOffset(100 * mib, 999999, 120000), 98 * mib);
        QCOMPARE(PlaybackControl::prefetchOffset(0, 1000, 120000), qint64(0));
        QCOMPARE(PlaybackControl::prefetchOffset(100 * mib, 1000, 0), qint64(0));
        QCOMPARE(PlaybackControl::PrefetchLength, 10 * mib);
    }

    void fileOffsetSumsEarlierFiles() {
        const QJsonArray files{file(2, "c.srt", 50), file(0, "a.nfo", 100), file(1, "b.mkv", 1000)};
        QCOMPARE(PlaybackControl::fileOffset(files, 0), qint64(0));
        QCOMPARE(PlaybackControl::fileOffset(files, 1), qint64(100));
        QCOMPARE(PlaybackControl::fileOffset(files, 2), qint64(1100));
    }

    void piecesMapToFileFractions() {
        // 10 pieces of 100 bytes; the file is bytes 150..950 (pieces 1..9).
        const QJsonObject pieces{
            {"pieceLength", 100},
            {"buckets", QJsonArray{
                QJsonObject{{"start", 0}, {"end", 1}, {"total", 2}, {"verified", 2}},
                QJsonObject{{"start", 2}, {"end", 3}, {"total", 2}, {"verified", 2}},
                QJsonObject{{"start", 4}, {"end", 5}, {"total", 2}, {"verified", 1}},
                QJsonObject{{"start", 6}, {"end", 7}, {"total", 2}, {"verified", 0}},
                QJsonObject{{"start", 8}, {"end", 9}, {"total", 2}, {"verified", 2}}}}};
        const auto spans = PlaybackControl::spansFromPieces(pieces, 150, 800);
        QCOMPARE(spans.size(), 5);
        QCOMPARE(spans[0].from, 0.0);
        QCOMPARE(spans[0].to, 50.0 / 800);
        QCOMPARE(spans[2].done, 0.5);
        QCOMPARE(spans[4].to, 1.0);

        const auto ready = PlaybackControl::mergeReady(spans);
        QCOMPARE(ready.size(), 2);
        QCOMPARE(ready[0].first, 0.0);
        QCOMPARE(ready[0].second, 250.0 / 800);
        QCOMPARE(ready[1].first, 650.0 / 800);
        QCOMPARE(ready[1].second, 1.0);

        QCOMPARE(PlaybackControl::readyAt(spans, 0.1), QVariant(true));
        QCOMPARE(PlaybackControl::readyAt(spans, 0.5), QVariant(false));
        QCOMPARE(PlaybackControl::readyAt(spans, 0.95), QVariant(true));
        QVERIFY(!PlaybackControl::readyAt({}, 0.5).isValid());
        // No piece length: nothing known.
        QVERIFY(PlaybackControl::spansFromPieces(QJsonObject{{"buckets", QJsonArray{}}}, 0, 10).isEmpty());
    }

    void scrubSeeksLiveOnlyWhereReady() {
        // Downloaded spot, last seek long ago: seek now.
        auto step = PlaybackControl::scrubDecision(90000, 60000, 60000, 65000, true, 1000, false);
        QCOMPARE(step.value("action").toString(), QString("seek"));
        QCOMPARE(step.value("label").toString(), QString("1:30  [+0:30]"));
        QCOMPARE(step.value("note").toString(), QString());
        // Within 250 ms of the last live seek, or while mpv is still seeking: wait.
        QCOMPARE(PlaybackControl::scrubDecision(90000, 60000, 60000, 65000, true, 100, false).value("action").toString(), QString("wait"));
        QCOMPARE(PlaybackControl::scrubDecision(90000, 60000, 60000, 65000, true, 1000, true).value("action").toString(), QString("wait"));
        // In mpv's buffer counts as ready even when not downloaded.
        QCOMPARE(PlaybackControl::scrubDecision(62000, 60000, 60000, 65000, false, 1000, false).value("action").toString(), QString("seek"));
        // Not downloaded and not buffered: prefetch, seek on release, say it will buffer.
        step = PlaybackControl::scrubDecision(30000, 3725000, 3725000, 3730000, false, 1000, false);
        QCOMPARE(step.value("action").toString(), QString("prefetch"));
        QCOMPARE(step.value("note").toString(), QString("will buffer"));
        QCOMPARE(step.value("label").toString(), QString("0:30  [-1:01:35]"));
        // Nothing known yet: prefetch, but no "will buffer".
        step = PlaybackControl::scrubDecision(30000, 60000, 60000, 65000, QVariant(), 1000, false);
        QCOMPARE(step.value("action").toString(), QString("prefetch"));
        QCOMPARE(step.value("note").toString(), QString());
    }

    void scrubClickOutsideBufferPrefetchesThenPendingSeekHoldsPlayhead() {
        // Click (press) far past mpv cache on missing data: live scrub must not seek into
        // the buffer; only prefetch. Release then seekTo + pendingSeek (Android).
        const qint64 pos = 60000, cacheEnd = 65000, click = 600000;
        auto press = PlaybackControl::scrubDecision(click, pos, pos, cacheEnd, false, 1000, false);
        QCOMPARE(press.value("action").toString(), QString("prefetch"));
        QCOMPARE(press.value("note").toString(), QString("will buffer"));
        // Same click inside the demuxer cache still seeks live even if not torrent-ready.
        QCOMPARE(PlaybackControl::scrubDecision(62000, pos, pos, cacheEnd, false, 1000, false)
                     .value("action")
                     .toString(),
                 QString("seek"));

        // After release: bar stays on the click target while mpv is still at cache end.
        QCOMPARE(PlaybackControl::shownPlayheadMs(false, click, click, cacheEnd), click);
        QCOMPARE(PlaybackControl::shownPlayheadMs(true, click, -1, cacheEnd), click);
        QCOMPARE(PlaybackControl::shownPlayheadMs(false, click, -1, cacheEnd), cacheEnd);
        // Clear only once position is near the target and not seeking (3 s window).
        QVERIFY(!PlaybackControl::pendingSeekCaughtUp(click, cacheEnd, false));
        QVERIFY(!PlaybackControl::pendingSeekCaughtUp(click, click, true));
        QVERIFY(PlaybackControl::pendingSeekCaughtUp(click, click + 1000, false));
        QCOMPARE(PlaybackControl::PendingSeekTimeoutMs, qint64(4000));
    }

    // ---- Direct Play and play start, as Android's LibrarySession and PlaybackLaunch.kt.

    void resumeByteHintFollowsTheTimeFraction() {
        // Unknown length or duration: no hint.
        QCOMPARE(Library::resumeByteHint(0, 1000, 10000), qint64(-1));
        QCOMPARE(Library::resumeByteHint(1000, 1000, 0), qint64(-1));
        QCOMPARE(Library::resumeByteHint(1000, -1, 10000), qint64(-1));
        QCOMPARE(Library::resumeByteHint(1000, 0, 10000), qint64(0));
        QCOMPARE(Library::resumeByteHint(1000, 2500, 10000), qint64(250));
        // Past the end clamps to the last byte.
        QCOMPARE(Library::resumeByteHint(1000, 20000, 10000), qint64(999));
        QCOMPARE(Library::resumeByteHint(4000000000LL, 5000, 10000), qint64(2000000000LL));
    }

    void savedPositionResetsNearTheEnd() {
        QCOMPARE(Library::savedPosition(97001, 100000), qint64(0));   // within 3 s of the end
        QCOMPARE(Library::savedPosition(97000, 100000), qint64(0));
        QCOMPARE(Library::savedPosition(96999, 100000), qint64(96999));
        QCOMPARE(Library::savedPosition(-5, 100000), qint64(0));
        QCOMPARE(Library::savedPosition(150000, 0), qint64(150000)); // unknown length: kept
        QCOMPARE(Library::savedPosition(42000, -1), qint64(42000));
    }

    void naturalSortOrdersNumbersByValue() {
        QCOMPARE(Links::naturalMediaKey("Ep 007"), QString("ep ") + QString(19, '0') + "7");
        QCOMPARE(Links::naturalMediaKey("a0b"), QString("a") + QString(20, '0') + "b");
        QStringList names{"Show E10.mkv", "show e2.mkv", "Show E1.mkv", "Show E02b.mkv"};
        std::sort(names.begin(), names.end(), [](const QString &a, const QString &b) {
            return Links::naturalMediaKey(a) < Links::naturalMediaKey(b);
        });
        QCOMPARE(names, (QStringList{"Show E1.mkv", "show e2.mkv", "Show E02b.mkv", "Show E10.mkv"}));
        QVERIFY(Links::isExtraVideo("Show/Sample/show.sample.mkv"));
        QVERIFY(Links::isExtraVideo("Behind the Scenes.mp4"));
        QVERIFY(!Links::isExtraVideo("Show S01E01.mkv"));
    }

    void nextEpisodeFollowsNaturalOrder() {
        Library::Entry e;
        e.id = "t";
        e.files = QJsonArray{file(0, "Show/Show S01E10.mkv", 100), file(1, "Show/Show S01E2.mkv", 100),
                             file(2, "Show/Show S01E1.mkv", 100), file(3, "Show/sample.mkv", 10),
                             file(4, "Show/Show S01E3.mkv", 100), file(5, "Show/Show S01E2.srt", 1)};
        e.selected = {0, 1, 2, 3, 5};
        QCOMPARE(Library::nextVideoAfter(e, 2), 1);  // E1 -> E2
        QCOMPARE(Library::nextVideoAfter(e, 1), 0);  // E3 is not selected and not downloaded
        QCOMPARE(Library::nextVideoAfter(e, 0), -1); // last
        // A downloaded unselected file counts.
        e.liveFiles = QJsonArray{QJsonObject{{"index", 4}, {"length", 100}, {"verifiedBytes", 100}}};
        QCOMPARE(Library::nextVideoAfter(e, 1), 4);
        // Warming skips a finished file: nothing left to fetch.
        QCOMPARE(Library::nextEpisodeToWarm(e, 1, true), -1);
        QCOMPARE(Library::nextEpisodeToWarm(e, 2, true), 1);
        QCOMPARE(Library::nextEpisodeToWarm(e, 2, false), -1);
        QCOMPARE(Library::nextEpisodeToWarm(e, 5, true), -1); // a subtitle is not playing
        // Watched to the end already: no next.
        e.durations.insert("1", 60000.0);
        e.positions.insert("1", 58000.0);
        QCOMPARE(Library::nextVideoAfter(e, 2), -1);
    }

    void playBodyCarriesAndroidFlags() {
        Library::Entry e;
        e.id = "t";
        e.files = QJsonArray{file(0, "S01E01.mkv", 1000), file(1, "S01E02.mkv", 1000)};
        e.selected = {0, 1};
        e.positions.insert("0", 30000.0);
        e.durations.insert("0", 60000.0);
        const QJsonObject policy{{"boost", true}, {"fileOnly", true}, {"adaptiveBuffer", true},
                                 {"burstAwareBuffer", false}, {"playNext", true}};
        QJsonObject body = Library::playBody(e, 0, policy);
        QCOMPARE(body.value("id").toString(), QString("t"));
        QCOMPARE(body.value("fileIndex").toInt(), 0);
        QCOMPARE(qint64(body.value("offset").toDouble()), qint64(500));
        QVERIFY(body.value("boost").toBool());
        QVERIFY(body.value("fileOnly").toBool());
        QVERIFY(body.value("adaptiveBuffer").toBool());
        QVERIFY(!body.contains("burstAwareBuffer"));
        QCOMPARE(body.value("nextFileIndex").toInt(), 1);
        // Direct Play never asks for file-only; no duration known, no offset.
        e.directPlay = true;
        body = Library::playBody(e, 1, policy);
        QVERIFY(!body.contains("fileOnly"));
        QVERIFY(!body.contains("offset"));
        QVERIFY(!body.contains("nextFileIndex"));
        // The shared policy's play flags are what the app sends.
        const QJsonObject shared = Policy::instance().play();
        QVERIFY(shared.contains("boost") && shared.contains("preloadStart") && shared.contains("playNext"));
    }

    void idleDropAndActiveTransfers() {
        Library::Entry e;
        e.id = "t";
        e.directPlay = true;
        e.idleDropReady = true;
        QVERIFY(Library::shouldDropIdle(e, 15, false));
        QVERIFY(!Library::shouldDropIdle(e, 0, false));  // off
        QVERIFY(!Library::shouldDropIdle(e, 15, true));  // playing here
        e.playbackReaders = 1;
        QVERIFY(!Library::shouldDropIdle(e, 15, false));
        e.playbackReaders = 0;
        e.directPlay = false;
        QVERIFY(!Library::shouldDropIdle(e, 15, false)); // downloads are never dropped

        Library::Entry running, paused, done, seeding;
        paused.paused = true;
        done.progress = 1;
        seeding.progress = 1;
        seeding.seeding = true;
        QCOMPARE(Library::activeTransfers({}), 1);
        QCOMPARE(Library::activeTransfers({running, paused, done, seeding}), 2);
    }

    // --- piece heat grid (PieceHeatGridModelTest.kt) ---

    void playbackBandsPreserveMixedBucketPositionsAndHighestPriority() {
        using namespace PieceHeat;
        const Bucket bucket = normalize(0, 10, 19, 10, 10, 4, 2);
        const auto bands = playbackBands(bucket, {{8, 11, "U"}, {10, 15, "R"}, {14, 17, "L"}, {30, 40, "U"}});
        auto sum = [&](const QString &p) {
            int n = 0;
            for (const Band &b : bands)
                if (p.isEmpty() || b.priority == p)
                    n += b.pieces;
            return n;
        };
        QCOMPARE(sum({}), 8);
        QCOMPARE(sum("U"), 2);
        QCOMPARE(sum("R"), 4);
        QCOMPARE(sum("L"), 2);
        QVERIFY(qAbs(bands.first().startFraction) < 0.001);
        double fractions = 0;
        for (const Band &b : bands)
            fractions += b.fraction;
        QVERIFY(qAbs(fractions - 0.8) < 0.001);
        QCOMPARE(bucket.selectedVerified, 4); // priorities do not change completion
    }

    void playbackBandsDoNotFillGapsOrExcludedCells() {
        using namespace PieceHeat;
        const Bucket bucket = normalize(0, 0, 9, 10, 10, 0, 0);
        const QList<Range> ranges{{1, 2, "U"}, {7, 8, "L"}};
        const auto bands = playbackBands(bucket, ranges);
        QCOMPARE(bands.size(), 2);
        QCOMPARE(bands[0].pieces + bands[1].pieces, 4);
        QVERIFY(qAbs(bands[0].startFraction - 0.1) < 0.001);
        QVERIFY(qAbs(bands[1].startFraction - 0.7) < 0.001);
        QVERIFY(playbackBands(normalize(0, 0, 9, 10, 0, 0, 0), ranges).isEmpty());
        QVERIFY(playbackBands(bucket, {}).isEmpty());
    }

    void normalizeClampsSelectedAndDisjointCounts() {
        const auto b = PieceHeat::normalize(0, 0, 7, 8, 20, 9, 5);
        QCOMPARE(b.total, 8);
        QCOMPARE(b.selected, 8);
        QCOMPARE(b.selectedVerified, 8);
        QCOMPARE(b.selectedReceiving, 0);
        QCOMPARE(b.missing, 0);
        QCOMPARE(b.excluded, 0);
        QVERIFY(!b.mixedFill());
        QVERIFY(!b.excludedOnly());
    }

    void normalizeMixedFractionsDivideByTotalNotSelected() {
        const auto b = PieceHeat::normalize(2, 16, 23, 8, 6, 3, 2);
        QCOMPARE(b.missing, 1);
        QCOMPARE(b.excluded, 2);
        QCOMPARE(b.verifiedFraction(), 0.375);
        QCOMPARE(b.receivingFraction(), 0.25);
        QCOMPARE(b.missingFraction(), 0.125);
        QCOMPARE(b.excludedFraction(), 0.25);
        QVERIFY(b.mixedFill());
        QCOMPARE(b.verifiedFraction() + b.receivingFraction() + b.missingFraction() + b.excludedFraction(), 1.0);
    }

    void excludedOnlyStaysHollowAndReceivingClampsToRemaining() {
        const auto excluded = PieceHeat::normalize(0, 0, 3, 4, 0, 2, 1);
        QVERIFY(excluded.excludedOnly());
        QCOMPARE(excluded.selectedVerified, 0);
        QCOMPARE(excluded.selectedReceiving, 0);
        QCOMPARE(excluded.excluded, 4);
        QCOMPARE(excluded.excludedFraction(), 1.0);
        const auto partial = PieceHeat::normalize(1, 4, 7, 4, 3, 2, 9);
        QCOMPARE(partial.selectedVerified, 2);
        QCOMPARE(partial.selectedReceiving, 1);
        QCOMPARE(partial.missing, 0);
        QCOMPARE(partial.excluded, 1);
        QVERIFY(partial.mixedFill());
    }

    void summaryTitleUsesSelectedPercentAndZeroSelectedMessage() {
        QLocale::setDefault(QLocale::c());
        const PieceHeat::Summary with{100, 262144, 50, 33, 4, 13, 50};
        QCOMPARE(with.verifiedPercent(), 66);
        QCOMPARE(with.titlePrimary(), QString("66% verified · 4 receiving"));
        QVERIFY(with.titleMeta().contains("100"));
        QCOMPARE(with.titleMeta(), "100 · " + Format::bytes(262144));
        const PieceHeat::Summary none{12, 4096, 0, 0, 0, 0, 12};
        QCOMPARE(none.verifiedPercent(), -1);
        QCOMPARE(none.titlePrimary(), QString("No selected pieces"));
    }

    void layoutBandsForSmallAndLargeBucketCounts() {
        using namespace PieceHeat;
        const Layout tiny = layoutFor(12);
        QCOMPARE(tiny.columns, 16);
        QCOMPARE(tiny.rows, 1);
        QVERIFY(tiny.cellDp <= 8);
        QVERIFY(tiny.heightDp() > 0);
        const Layout mid = layoutFor(100);
        QCOMPARE(mid.columns, 24);
        QCOMPARE(mid.rows, 5);
        const Layout large = layoutFor(256);
        QCOMPARE(large.columns, 32);
        QCOMPARE(large.rows, 8);
        QCOMPARE(large.cellCount, 256);
        QCOMPARE(large.cellDp, 5.0);
        const Layout capped = layoutFor(999);
        QCOMPARE(capped.columns, 32);
        QCOMPARE(capped.cellCount, MaxCells);
        QCOMPARE(layoutFor(0).cellCount, 0);
    }

    void heightFillsWidthWithSquares() {
        using namespace PieceHeat;
        const Layout layout = layoutFor(64);
        const double narrow = heightFor(layout, 200, 2);
        const double wide = heightFor(layout, 1200, 2);
        QVERIFY(narrow > 0);
        QVERIFY(wide > narrow);
        const auto [cell, gap] = squareCell(400, narrow, layout);
        QVERIFY(qAbs(layout.columns * cell + (layout.columns - 1) * gap - 400) < 0.5);
        QVERIFY(wide >= layout.cellDp);
    }

    void hitTestMapsInclusiveCellsAndMissesGaps() {
        using namespace PieceHeat;
        QCOMPARE(layoutFor(8).columns, 16);
        QCOMPARE(layoutFor(8).rows, 1);
        const Layout custom{4, 2, 8, 10, 2};
        const double w = 46, h = 22;
        QCOMPARE(hitTest(1, 1, w, h, custom), 0);
        QCOMPARE(hitTest(40, 1, w, h, custom), 3);
        QCOMPARE(hitTest(1, 13, w, h, custom), 4);
        QCOMPARE(hitTest(40, 13, w, h, custom), 7);
        QCOMPARE(hitTest(11, 1, w, h, custom), -1);  // gap
        QCOMPARE(hitTest(-1, 1, w, h, custom), -1);
        QCOMPARE(hitTest(1, 100, w, h, custom), -1);
        const Layout sparse{4, 2, 5, 10, 2};
        QCOMPARE(hitTest(1, 13, w, h, sparse), 4);
        QCOMPARE(hitTest(40, 13, w, h, sparse), -1);
    }

    void fileBoundariesMarkStartsSharedPieceAndLimitLabels() {
        using namespace PieceHeat;
        QList<Bucket> buckets;
        for (int i = 0; i < 8; ++i)
            buckets.append(normalize(i, i, i, 1, 1, 0, 0));
        const QList<FileSpan> files{{0, "alpha.mkv", 150}, {1, "beta.mkv", 50}, {2, "gamma.mkv", 50},
                                    {3, "delta.mkv", 1},   {4, "epsilon.mkv", 400}};
        const auto limited = fileBoundaryMarkers(files, 100, buckets, 2);
        QCOMPARE(limited.size(), 3);
        QCOMPARE(limited[0].bucketIndex, 0);
        QCOMPARE(limited[1].bucketIndex, 1);
        QCOMPARE(limited[2].bucketIndex, 2);
        QCOMPARE(limited[0].label, QString("alpha.mkv"));
        QCOMPARE(limited[1].label, QString("beta.mkv"));
        QVERIFY(limited[2].shared);
        QVERIFY(limited[2].label.isNull());
        const auto labeled = fileBoundaryMarkers(files, 100, buckets, 3);
        QVERIFY(labeled[2].shared);
        QVERIFY(labeled[2].label.contains("shared"));
        QVERIFY(labeled[2].label.contains("gamma"));
    }

    void peekLineUsesInclusiveRange() {
        QCOMPARE(PieceHeat::peekLine(PieceHeat::normalize(7, 56, 63, 8, 8, 3, 2)),
                 QString("Bucket 7 · pieces 56–63 · 3 verified · 2 receiving · 3 missing"));
    }

    void accessibilityMentionsEmptySelection() {
        const QString text = PieceHeat::accessibleSummary({10, 1024, 0, 0, 0, 0, 10});
        QVERIFY(text.contains("No selected pieces"));
        QVERIFY(text.contains("excluded"));
    }

    void playbackBufferCountsReadyAroundThePlayhead() {
        using namespace PieceHeat;
        // Pieces 100..107: v v s [v] v r m v, playhead at 103.
        const BufferModel m = bufferModel(100, "vvsvvrmv", 103, {{100, 102, "B"}, {103, 104, "U"}, {105, 107, "R"}});
        QCOMPARE(m.readyAhead, 2);
        QCOMPARE(m.readyBehind, 3);
        QCOMPARE(m.tiles.size(), 8);
        QVERIFY(m.tiles[3].playhead);
        QCOMPARE(m.tiles[3].tier, QString("U"));
        QVERIFY(m.tiles[2].savedOnly());
        QCOMPARE(m.tiers.size(), 3);
        QCOMPARE(m.tiers[0].tier, QString("U"));
        QCOMPARE(m.tiers[1].tier, QString("R"));
        QCOMPARE(m.tiers[1].ready, 1);
        QCOMPARE(m.tiers[1].total, 3);
        // Long windows group pieces evenly.
        QCOMPARE(bufferModel(0, QString(1000, 'v'), 0, {}).piecesPerTile, 2);
    }

    void parsesPiecesReply() {
        const QJsonObject json = QJsonDocument::fromJson(R"({"id":"e","totalPieces":20,"pieceLength":1024,
            "buckets":[{"start":0,"end":9,"total":10,"selected":10,"selectedVerified":4,"selectedReceiving":2},
                       {"start":10,"end":19,"total":10,"selected":0}],
            "playback":[{"start":2,"end":5,"priority":"U"},{"start":1,"end":1,"priority":"Z"}],
            "playheads":[3],"playbackDetail":{"start":2,"states":"vvrm","playhead":3}})").object();
        const PieceHeat::Map map = PieceHeat::parse(json);
        QCOMPARE(map.buckets.size(), 2);
        QCOMPARE(map.buckets[0].missing, 4);
        QVERIFY(map.buckets[1].excludedOnly());
        QCOMPARE(map.playback.size(), 1); // unknown tiers dropped
        QCOMPARE(map.playheads, QList<int>{3});
        QVERIFY(map.hasDetail);
        const PieceHeat::Summary s = PieceHeat::summarize(map);
        QCOMPARE(s.selectedVerified, 4);
        QCOMPARE(s.excluded, 10);
        PieceGrid grid;
        grid.setPieces(json.toVariantMap());
        QVERIFY(grid.hasMap());
        QCOMPARE(grid.summary().value("verifiedPercent").toInt(), 40);
        QVERIFY(grid.summary().value("bufferLine").toString().startsWith("Ready ahead"));
    }

    // --- player stats line (PlaybackStatsLineTest.kt, PlayerActivity info line) ---

    void statsLineMatchesAndroid() {
        QLocale::setDefault(QLocale::c());
        QCOMPARE(PlayerStats::fileLine(0, 0, 0), QString()); // empty until there is something to show
        QCOMPARE(PlayerStats::line(false, -1, -1, 0), QString());
        QCOMPARE(PlayerStats::line(true, 0.5, 3, 0), QString("Direct Play · streaming from RAM  ·  3 peers · 0 B/s"));
        QCOMPARE(PlayerStats::line(false, 0.426, -1, 0), QString("42% downloaded"));
        QCOMPARE(PlayerStats::buffered(1000, 1500), QString());
        QCOMPARE(PlayerStats::buffered(1000, 84000), QString("buffered 1:23"));
        QVERIFY(PlayerStats::fileLine(0.5, 2048, 0).startsWith("File 50% · "));
        QVERIFY(PlayerStats::fileLine(0.5, 2048, 100).contains("↑"));
    }

    // --- series (Series.kt, PlaybackLaunch.kt, NextEpisodeWarmTest.kt) ---

    void episodeTitlesReadLikeAndroid() {
        QCOMPARE(Series::episodeTitle("Show.Name.S01E03.1080p.WEB-DL.mkv"), QString("S01E03 · Show Name"));
        QCOMPARE(Series::episodeTitle("Pack/Show.Name.S1E3E4.mkv"), QString("S01E03-E04 · Show Name"));
        QCOMPARE(Series::episodeTitle("[Group] Show 2x05 720p.mp4"), QString("S02E05 · Show"));
        QCOMPARE(Series::episodeTitle("Sintel.2010.1080p.mkv"), QString("Sintel 2010"));
        QCOMPARE(Series::episodeTitle("S03E10.mkv"), QString("S03E10"));
        QCOMPARE(Series::seasonOf("Show/Show.S02E01.mkv"), 2);
        QCOMPARE(Series::seasonOf("Show/Season 3/Episode 1.mkv"), 3);
        QCOMPARE(Series::seasonOf("Sintel.mkv"), -1);
    }

    void seriesResumePicksLikeAndroid() {
        auto video = [](int index, const QString &path, qint64 pos = 0, qint64 dur = 0, qint64 at = 0) {
            Series::File f;
            f.index = index;
            f.name = path.section('/', -1);
            f.path = path;
            f.length = 100;
            f.video = true;
            f.selected = true;
            f.positionMs = pos;
            f.durationMs = dur;
            f.watchedAt = at;
            return f;
        };
        // Nothing watched: the first episode in natural order, not the largest.
        QList<Series::File> show{video(0, "S/Ep 10.mkv"), video(1, "S/Ep 2.mkv"), video(2, "S/Ep 1.mkv"),
                                 video(3, "S/Sample/Ep 0 sample.mkv")};
        QCOMPARE(Series::resumeIndex(show), 2);
        // Last watched part way: that one.
        show[1] = video(1, "S/Ep 2.mkv", 5000, 60000, 200);
        QCOMPARE(Series::continueIndex(show), 1);
        // Watched to the end: the next one.
        show[1] = video(1, "S/Ep 2.mkv", 0, 60000, 200);
        QCOMPARE(Series::continueIndex(show), 0);
        QCOMPARE(Series::resumeIndex(show), 0);
        // The last one finished: nothing to continue; an older bookmark is resumed.
        show[0] = video(0, "S/Ep 10.mkv", 0, 60000, 300);
        show[2] = video(2, "S/Ep 1.mkv", 7000, 60000, 100);
        QCOMPARE(Series::continueIndex(show), -1);
        QCOMPARE(Series::resumeFile(show), 2);
        QCOMPARE(Series::resumeIndex(show), 2);
        // A single movie: the largest file.
        Series::File movie = video(0, "M/movie.mkv");
        movie.length = 1000;
        QCOMPARE(Series::pickPlayIndex({video(1, "M/Sample/sample.mkv"), movie}), 0);
    }

    void upNextLabelsOnlyTheUpcomingRow() {
        const QJsonObject planned{{"fileIndex", 1}, {"active", false}, {"ready", false}};
        QCOMPARE(Series::upNextLabel({}, 1), QString());
        QCOMPARE(Series::upNextLabel(planned, 0), QString());
        QCOMPARE(Series::upNextLabel(planned, 1), QString("Up next · loads near the end"));
        QJsonObject active = planned;
        active["active"] = true;
        QCOMPARE(Series::upNextLabel(active, 1), QString("Up next · loading start"));
        active["ready"] = true;
        QCOMPARE(Series::upNextLabel(active, 1), QString("Up next · start loaded"));
    }

    void torrentPageGroupsBySeasonWithExtrasLast() {
        auto f = [](int index, const QString &path, bool video = true) {
            Series::File file;
            file.index = index;
            file.name = path.section('/', -1);
            file.path = path;
            file.video = video;
            return file;
        };
        const QList<Series::File> files{f(0, "Show/Featurettes/Making Of.mkv"), f(1, "Show/Show.S02E01.mkv"),
                                        f(2, "Show/Show.S01E10.mkv"), f(3, "Show/Show.S01E02.mkv"),
                                        f(4, "Show/readme.txt", false), f(5, "Show/Show.S01E02.en.srt", false)};
        QCOMPARE(Series::displayOrder(files), (QList<int>{5, 3, 2, 1, 4, 0}));
        QCOMPARE(Series::groupOf(files[0]), QString("x"));
        QCOMPARE(Series::groupOf(files[1]), QString("s2"));
        QCOMPARE(Series::groupOf(files[4]), QString());
    }

    void playlistIsTheNaturalEpisodeRun() {
        Library::Entry e;
        e.files = QJsonArray{file(0, "S/Episode 2.mkv", 100), file(1, "S/Episode 10.mkv", 100),
                             file(2, "S/Episode 1.mkv", 100), file(3, "S/notes.txt", 1),
                             file(4, "S/Sample.mkv", 10), file(5, "S/Episode 3.mkv", 100)};
        e.selected = {0, 1, 2, 3, 4};
        QCOMPARE(Library::playlist(e, 0), (QList<int>{2, 0, 1}));
        QCOMPARE(Library::playlist(e, 4), QList<int>{4}); // a sample plays alone
        // NextEpisodeWarmTest: the natural next episode, only with Play next.
        QCOMPARE(Library::nextEpisodeToWarm(e, 2, true), 0);
        QCOMPARE(Library::nextEpisodeToWarm(e, 0, true), 1);
        QCOMPARE(Library::nextEpisodeToWarm(e, 1, true), -1);
        QCOMPARE(Library::nextEpisodeToWarm(e, 2, false), -1);
        QCOMPARE(Library::nextEpisodeToWarm(e, 3, true), -1);
        // Continue watching follows the saved watch times.
        e.positions = {{"0", 0.0}};
        e.durations = {{"0", 60000.0}};
        e.watchedAt = {{"0", 5.0}};
        QCOMPARE(Series::resumeIndex(Library::seriesFiles(e)), 1);
        const Library::Entry back = Library::fromJson(Library::toJson(e));
        QCOMPARE(back.watchedAt.value("0").toDouble(), 5.0);
    }

    void directPlayIsSavedAndStartsDropped() {
        Library::Entry e;
        e.key = "dp";
        e.directPlay = true;
        e.durations = {{"0", 60000.0}};
        const Library::Entry back = Library::fromJson(Library::toJson(e));
        QVERIFY(back.directPlay);
        QCOMPARE(back.durations.value("0").toDouble(), 60000.0);
        QVERIFY(!Library::fromJson(QJsonObject{{"key", "old"}}).directPlay);

        QTemporaryDir dir;
        Engine engine(dir.filePath("engine"));
        {
            Library library(&engine, dir.filePath("data"), dir.filePath("save"));
            library.adopt("id", "hash2", "magnet:?xt=urn:btih:hash2", "Movie", QJsonArray{file(0, "Movie.mkv", 10)},
                          {0}, {}, true);
            QVERIFY(library.entry("hash2")->directPlay);
            QVERIFY(library.details("hash2").value("directPlay").toBool());
            library.savePosition("hash2", 0, 59000, 60000); // within 3 s of the end
            QCOMPARE(library.entry("hash2")->positions.value("0").toDouble(), 0.0);
            library.savePosition("hash2", 0, 20000);       // keeps the known length
            QCOMPARE(library.entry("hash2")->durations.value("0").toDouble(), 60000.0);
            QCOMPARE(library.entry("hash2")->positions.value("0").toDouble(), 20000.0);
        }
        Library reloaded(&engine, dir.filePath("data"), dir.filePath("save"));
        QVERIFY(reloaded.entry("hash2")->directPlay);
        QVERIFY(reloaded.entry("hash2")->paused); // dropped until played, like Android
    }

    void autostartWritesDesktopFile() {
        QTemporaryDir dir;
        Autostart autostart(dir.path());
        QVERIFY(!autostart.enabled());
        autostart.setEnabled(true);
        QVERIFY(autostart.enabled());
        QFile file(autostart.desktopFilePath());
        QVERIFY(file.open(QIODevice::ReadOnly));
        const QString body = QString::fromUtf8(file.readAll());
#ifdef Q_OS_MACOS
        QVERIFY(body.contains("<string>--background</string>"));
        QVERIFY(body.contains("<key>RunAtLoad</key>"));
#else
        QVERIFY(body.contains("Exec=torrentplayer --background"));
        QVERIFY(body.contains("X-GNOME-Autostart-enabled=true"));
#endif
        QCOMPARE(Autostart::desktopFileContents().contains("torrentplayer --background"), true);
        autostart.setEnabled(false);
        QVERIFY(!autostart.enabled());
        QVERIFY(!QFile::exists(autostart.desktopFilePath()));
    }

    void autostartMacAndWindowsEntries() {
        const QString plist = Autostart::launchAgentContents("/Applications/Torrent Player.app/Contents/MacOS/a&b");
        QVERIFY(plist.contains("<string>app.torrentplayer.desktop</string>"));
        QVERIFY(plist.contains("<string>/Applications/Torrent Player.app/Contents/MacOS/a&amp;b</string>"));
        QVERIFY(plist.contains("<string>--background</string>"));
        QVERIFY(plist.contains("<key>RunAtLoad</key>\n    <true/>"));
        const QString run = Autostart::windowsRunCommand("C:/Users/A B/AppData/Local/Programs/Torrent Player/torrentplayer.exe");
#ifdef Q_OS_WIN
        QCOMPARE(run, QString("\"C:\\Users\\A B\\AppData\\Local\\Programs\\Torrent Player\\torrentplayer.exe\" --background"));
#else
        QVERIFY(run.startsWith('"'));
        QVERIFY(run.endsWith("torrentplayer.exe\" --background"));
#endif
    }

    void platformEngineCandidates() {
        using Platform::Os;
        QCOMPARE(Platform::engineBinaryName(Os::Windows), QString("engine-host.exe"));
        QCOMPARE(Platform::engineBinaryName(Os::MacOS), QString("engine-host"));
        QCOMPARE(Platform::engineCandidates(Os::Linux, "/usr/bin", ""),
                 QStringList({"/usr/bin/engine-host", "/usr/bin/../lib/torrentplayer/engine-host",
                              "/usr/lib/torrentplayer/engine-host"}));
        QCOMPARE(Platform::engineCandidates(Os::Linux, "/app", "/x/engine-host").first(), QString("/x/engine-host"));
        QCOMPARE(Platform::engineCandidates(Os::Windows, "C:/TP", ""),
                 QStringList({"C:/TP/engine-host.exe", "C:/TP/../lib/torrentplayer/engine-host.exe"}));
        QCOMPARE(Platform::engineCandidates(Os::MacOS, "/A.app/Contents/MacOS", "").first(),
                 QString("/A.app/Contents/MacOS/engine-host"));
    }

    void platformGeoipDirectories() {
        using Platform::Os;
        QCOMPARE(Platform::geoipDirectories(Os::Linux, "/usr/bin", "/geo"),
                 QStringList({"/geo", "/usr/bin", "/usr/bin/../share/torrentplayer", "/usr/share/torrentplayer",
                              "/usr/bin/../../android/app/src/main/assets"}));
        const QStringList mac = Platform::geoipDirectories(Os::MacOS, "/A.app/Contents/MacOS", "");
        QCOMPARE(mac.value(0), QString("/A.app/Contents/MacOS"));
        QVERIFY(mac.contains("/A.app/Contents/MacOS/../Resources"));
        const QStringList windows = Platform::geoipDirectories(Os::Windows, "C:/TP", "");
        QCOMPARE(windows.first(), QString("C:/TP"));
        QVERIFY(!windows.contains("/usr/share/torrentplayer"));
        QVERIFY(!windows.contains("C:/TP/../Resources"));
        QVERIFY(Platform::geoipCopiesFile(Os::Windows));
        QVERIFY(!Platform::geoipCopiesFile(Os::Linux));
        QVERIFY(!Platform::geoipCopiesFile(Os::MacOS));
    }

    void platformExternalMpv() {
        using Platform::Os;
        QCOMPARE(Platform::externalMpvCandidates(Os::Linux, "/usr/bin/mpv"), QStringList({"mpv"}));
        QCOMPARE(Platform::externalMpvCandidates(Os::Windows, ""), QStringList({"mpv.exe"}));
        QCOMPARE(Platform::externalMpvCandidates(Os::Windows, "C:/mpv/mpv.exe").first(), QString("C:/mpv/mpv.exe"));
        const QStringList mac = Platform::externalMpvCandidates(Os::MacOS, "");
        QCOMPARE(mac.value(0), QString("/Applications/mpv.app/Contents/MacOS/mpv"));
        QVERIFY(mac.contains("/opt/homebrew/bin/mpv"));
        QCOMPARE(Platform::instanceServerName("kar"), QString("torrentplayer-kar"));
        QCOMPARE(Platform::instanceServerName(""), QString("torrentplayer-user"));
    }

    void nativePickerFilters() {
        QVERIFY(NativeFilePicker::nameFilters("directory").isEmpty());
        QVERIFY(NativeFilePicker::nameFilters("torrent").first().contains("*.torrent"));
        QVERIFY(NativeFilePicker::nameFilters("subtitle").first().contains("*.srt"));
        QVERIFY(NativeFilePicker::nameFilters("subtitle").first().contains("*.vtt"));
    }

    void idleInhibitShouldHoldWhilePlaying() {
        // Playing: hold. Paused or ended (still frame): release for screensaver / OLED.
        QVERIFY(IdleInhibit::shouldHold(true, false, false));
        QVERIFY(!IdleInhibit::shouldHold(true, true, false));   // paused → screen may blank
        QVERIFY(!IdleInhibit::shouldHold(true, false, true));   // ended → screen may blank
        QVERIFY(!IdleInhibit::shouldHold(false, false, false));
        QVERIFY(!IdleInhibit::shouldHold(false, true, true));

        IdleInhibit inhibit;
        QVERIFY(!inhibit.active());
        inhibit.hold("page");
        QVERIFY(inhibit.active());
        inhibit.hold("page"); // same id stays one holder
        QVERIFY(inhibit.active());
        inhibit.hold("inline");
        QVERIFY(inhibit.active());
        inhibit.release("page");
        QVERIFY(inhibit.active());
        inhibit.release("inline");
        QVERIFY(!inhibit.active());
        inhibit.release("missing"); // no-op
        QVERIFY(!inhibit.active());
        inhibit.hold("");
        QVERIFY(!inhibit.active());
    }

    void windowsAndMacPower() {
        // Laptop on battery at 40%, then plugged in.
        auto p = DeviceStatus::windowsPower(0, 0, 40);
        QVERIFY(p.hasBattery && p.onBattery);
        QCOMPARE(p.percent, 40);
        p = DeviceStatus::windowsPower(1, 8, 40);
        QVERIFY(p.hasBattery && !p.onBattery);
        // Desktop: no system battery (128), or unknown (255).
        QVERIFY(!DeviceStatus::windowsPower(1, 128, 255).hasBattery);
        QCOMPARE(DeviceStatus::windowsPower(1, 128, 255).percent, -1);
        QVERIFY(!DeviceStatus::windowsPower(255, 255, 255).hasBattery);
        QVERIFY(!DeviceStatus::windowsPower(0, 1, 255).hasBattery);

        auto m = DeviceStatus::macPower(true, false, 1500, 5000);
        QVERIFY(m.hasBattery && m.onBattery);
        QCOMPARE(m.percent, 30);
        QCOMPARE(DeviceStatus::macPower(true, true, 100, 100).percent, 100);
        QVERIFY(!DeviceStatus::macPower(true, true, 100, 100).onBattery);
        QVERIFY(!DeviceStatus::macPower(false, false, 0, 0).hasBattery);
    }

    void networkInformationConditions() {
        using R = QNetworkInformation::Reachability;
        using T = QNetworkInformation::TransportMedium;
        auto none = DeviceStatus::networkFrom(-1, 0, true);
        QVERIFY(none.connected && none.wifi && !none.metered);
        auto wifi = DeviceStatus::networkFrom(int(R::Online), int(T::WiFi), false);
        QVERIFY(wifi.connected && wifi.wifi && !wifi.metered);
        QVERIFY(DeviceStatus::networkFrom(int(R::Online), int(T::Ethernet), false).wifi);
        QVERIFY(DeviceStatus::networkFrom(int(R::Unknown), int(T::Unknown), false).connected);
        auto cell = DeviceStatus::networkFrom(int(R::Online), int(T::Cellular), true);
        QVERIFY(cell.connected && !cell.wifi && cell.metered);
        auto off = DeviceStatus::networkFrom(int(R::Disconnected), int(T::Cellular), false);
        QVERIFY(!off.connected && off.wifi);
    }

    void batteryThresholdPausesWhenLow() {
        QVERIFY(DeviceStatus::shouldPauseTransfers(true, 10, false, 15));
        QVERIFY(DeviceStatus::shouldPauseTransfers(true, 15, false, 15));
        QVERIFY(!DeviceStatus::shouldPauseTransfers(true, 16, false, 15));
        QVERIFY(!DeviceStatus::shouldPauseTransfers(true, 10, true, 15));
        QVERIFY(!DeviceStatus::shouldPauseTransfers(false, 5, false, 15));
        // No battery (percent < 0): never pause.
        QVERIFY(!DeviceStatus::shouldPauseTransfers(true, -1, false, 15));
        QVERIFY(!DeviceStatus::shouldPauseTransfers(true, -1, true, 15));

        QTemporaryDir dir;
        Settings settings(dir.filePath("settings.json"));
        settings.setPauseOnLowBattery(true);
        DeviceConditions low = DeviceStatus::conditionsFrom(true, true, false, false, 10, false);
        QVERIFY(EngineSettings::batteryPaused(settings, low));
        DeviceConditions charging = DeviceStatus::conditionsFrom(true, true, false, true, 10, false);
        QVERIFY(!EngineSettings::batteryPaused(settings, charging));
        DeviceConditions none = DeviceStatus::conditionsFrom(true, true, false, true, -1, false);
        QVERIFY(!EngineSettings::batteryPaused(settings, none));
    }

    void orphanBoundaryKeysSkipLibraryTorrents() {
        const QStringList onDisk{"aaa", "bbb", "ccc"};
        const QStringList library{"bbb", "ddd"};
        QCOMPARE(orphanBoundaryKeys(onDisk, library), QStringList({"aaa", "ccc"}));
        QVERIFY(orphanBoundaryKeys(onDisk, onDisk).isEmpty());
        QVERIFY(orphanBoundaryKeys({}, library).isEmpty());
        QCOMPARE(orphanBoundaryKeys({"xyz"}, {}), QStringList({"xyz"}));
    }

    // --- picture-in-picture ---

    void pipSizeKeepsTheVideoShape() {
        QCOMPARE(PipWindow::pipSize(16.0 / 9.0), QSize(480, 270));
        QCOMPARE(PipWindow::pipSize(0), QSize(480, 270));
        QCOMPARE(PipWindow::pipSize(-1), QSize(480, 270));
        QCOMPARE(PipWindow::pipSize(4.0 / 3.0), QSize(360, 270));
        QCOMPARE(PipWindow::pipSize(2.39), QSize(480, 201));
        // Odd metadata is held to a sensible shape.
        QCOMPARE(PipWindow::pipSize(100.0), QSize(480, 160));
    }

    void pipCornerIsBottomRightWithMargin() {
        QCOMPARE(PipWindow::cornerPosition(QRect(0, 24, 1536, 840), QSize(480, 270)), QPoint(1032, 570));
        QCOMPARE(PipWindow::cornerPosition(QRect(1920, 0, 2560, 1440), QSize(480, 270), 10), QPoint(3990, 1160));
        // A monitor smaller than the window keeps it on the monitor.
        QCOMPARE(PipWindow::cornerPosition(QRect(0, 0, 300, 200), QSize(480, 270)), QPoint(0, 0));
    }

    void pipFindsThisAppInHyprctlClients() {
        const QByteArray clients = R"([
            {"address":"0x1","mapped":true,"hidden":false,"at":[0,0],"size":[10,10],"pid":7,"floating":false},
            {"address":"0x2","mapped":false,"hidden":false,"at":[0,0],"size":[10,10],"pid":42},
            {"address":"0x3","mapped":true,"hidden":false,"at":[12,451],"size":[1512,401],"pid":42,
             "floating":false,"pinned":false,"monitor":1,"fullscreen":0}])";
        const PipWindow::HyprClient c = PipWindow::findClient(clients, 42);
        QCOMPARE(c.address, QString("0x3"));
        QCOMPARE(c.geometry, QRect(12, 451, 1512, 401));
        QCOMPARE(c.monitor, 1);
        QVERIFY(!c.floating);
        QVERIFY(!PipWindow::findClient(clients, 99).isValid());
        QVERIFY(!PipWindow::findClient("not json", 42).isValid());
    }

    void pipMonitorAreaIsLogicalMinusReserved() {
        const QByteArray monitors = R"([
            {"id":0,"x":0,"y":0,"width":1920,"height":1080,"scale":1.25,"transform":0,"reserved":[0,24,0,0],"focused":false},
            {"id":1,"x":1536,"y":0,"width":1080,"height":1920,"scale":1,"transform":1,"reserved":[0,0,0,30],"focused":true}])";
        QCOMPARE(PipWindow::monitorArea(monitors, 0), QRect(0, 24, 1536, 840));
        // Rotated: width and height swap.
        QCOMPARE(PipWindow::monitorArea(monitors, 1), QRect(1536, 0, 1920, 1050));
        // Unknown id: the focused monitor.
        QCOMPARE(PipWindow::monitorArea(monitors, 5), QRect(1536, 0, 1920, 1050));
        QVERIFY(PipWindow::monitorArea("[]", 0).isNull());
    }

    void pipHyprctlCommands() {
        PipWindow::HyprClient tiled;
        tiled.address = "0xabc";
        tiled.geometry = QRect(12, 451, 1512, 401);
        const QStringList enter = PipWindow::enterCommands(tiled, QSize(480, 270), QPoint(1032, 570));
        QCOMPARE(enter, QStringList({
            "hl.dsp.window.float({ action = \"set\", window = \"address:0xabc\" })",
            "hl.dsp.window.set_prop({ window = \"address:0xabc\", prop = \"hyprbars:no_bar\", value = true })",
            "hl.dsp.window.set_prop({ window = \"address:0xabc\", prop = \"decorate\", value = false })",
            "hl.dsp.window.resize({ x = 480, y = 270, relative = false, window = \"address:0xabc\" })",
            "hl.dsp.window.move({ x = 1032, y = 570, relative = false, window = \"address:0xabc\" })",
            "hl.dsp.window.pin({ action = \"set\", window = \"address:0xabc\" })"}));
        QCOMPARE(PipWindow::batch(enter.mid(0, 2)),
                 QString("hl.dispatch(hl.dsp.window.float({ action = \"set\", window = \"address:0xabc\" }))\n"
                         "hl.dispatch(hl.dsp.window.set_prop({ window = \"address:0xabc\", prop = \"hyprbars:no_bar\", value = true }))"));

        PipWindow::HyprClient now = tiled;
        now.floating = true;
        now.pinned = true;
        QCOMPARE(PipWindow::leaveCommands(tiled, now),
                 QStringList({"hl.dsp.window.set_prop({ window = \"address:0xabc\", prop = \"hyprbars:no_bar\", value = false })",
                              "hl.dsp.window.set_prop({ window = \"address:0xabc\", prop = \"decorate\", value = true })",
                              "hl.dsp.window.pin({ action = \"unset\", window = \"address:0xabc\" })",
                              "hl.dsp.window.float({ action = \"unset\", window = \"address:0xabc\" })"}));
        // Unpinned already (by the user): do not send pin again.
        now.pinned = false;
        QCOMPARE(PipWindow::leaveCommands(tiled, now),
                 QStringList({"hl.dsp.window.set_prop({ window = \"address:0xabc\", prop = \"hyprbars:no_bar\", value = false })",
                              "hl.dsp.window.set_prop({ window = \"address:0xabc\", prop = \"decorate\", value = true })",
                              "hl.dsp.window.float({ action = \"unset\", window = \"address:0xabc\" })"}));

        // A window that was floating and full screen goes back to its own place.
        PipWindow::HyprClient floating = tiled;
        floating.floating = true;
        floating.fullscreen = 1;
        floating.geometry = QRect(100, 80, 900, 600);
        QCOMPARE(PipWindow::enterCommands(floating, QSize(480, 270), QPoint(1, 2)).first(),
                 QString("hl.dsp.window.fullscreen_state({ internal = 0, client = 0, window = \"address:0xabc\" })"));
        now = floating;
        now.pinned = true;
        QCOMPARE(PipWindow::leaveCommands(floating, now),
                 QStringList({"hl.dsp.window.set_prop({ window = \"address:0xabc\", prop = \"hyprbars:no_bar\", value = false })",
                              "hl.dsp.window.set_prop({ window = \"address:0xabc\", prop = \"decorate\", value = true })",
                              "hl.dsp.window.pin({ action = \"unset\", window = \"address:0xabc\" })",
                              "hl.dsp.window.resize({ x = 900, y = 600, relative = false, window = \"address:0xabc\" })",
                              "hl.dsp.window.move({ x = 100, y = 80, relative = false, window = \"address:0xabc\" })"}));
        QVERIFY(PipWindow::enterCommands({}, QSize(480, 270), QPoint()).isEmpty());
        QVERIFY(PipWindow::leaveCommands(tiled, {}).isEmpty());
    }

    void libraryProxyMatchesAndroidFilters() {
        QVERIFY(LibraryProxyModel::matchesKind("downloading", false, 0.2, "active"));
        QVERIFY(LibraryProxyModel::matchesKind("fetching", false, 0, "active"));
        QVERIFY(LibraryProxyModel::matchesKind("checking", false, 0.5, "active"));
        QVERIFY(!LibraryProxyModel::matchesKind("paused", false, 0.2, "active"));
        QVERIFY(!LibraryProxyModel::matchesKind("done", false, 1, "active"));
        QVERIFY(!LibraryProxyModel::matchesKind("error", false, 0, "active"));

        QVERIFY(LibraryProxyModel::matchesKind("done", false, 1, "ready"));
        QVERIFY(LibraryProxyModel::matchesKind("downloading", true, 0.1, "ready"));
        QVERIFY(!LibraryProxyModel::matchesKind("downloading", true, 0, "ready"));
        QVERIFY(!LibraryProxyModel::matchesKind("paused", false, 0.5, "ready"));

        QVERIFY(LibraryProxyModel::matchesKind("error", false, 0, "attention"));
        QVERIFY(!LibraryProxyModel::matchesKind("paused", false, 0, "attention"));

        QVERIFY(LibraryProxyModel::matchesKind("paused", false, 0, "all"));
        QVERIFY(LibraryProxyModel::nameMatches("Sintel", "sin"));
        QVERIFY(LibraryProxyModel::nameMatches("Sintel", ""));
        QVERIFY(!LibraryProxyModel::nameMatches("Sintel", "tears"));
    }

    void libraryProxyCountsFollowTheLibrary() {
        QTemporaryDir dir;
        Engine engine(dir.filePath("engine"));
        Library library(&engine, dir.filePath("data"), dir.filePath("save"));
        LibraryProxyModel proxy;
        proxy.setSourceModel(&library);
        QCOMPARE(proxy.counts().value("all").toInt(), 0);
        QSignalSpy changed(&proxy, &LibraryProxyModel::countsChanged);
        library.adopt("id1", "hash1", "m1", "Sintel", {file(0, "Sintel.mkv", 10)}, {0}, {});
        library.adopt("id2", "hash2", "m2", "Tears of Steel", {file(0, "Tears.mkv", 10)}, {0}, {});
        QTRY_COMPARE(proxy.counts().value("all").toInt(), 2);
        // No engine here, so both end up needing attention, without being asked again.
        QTRY_COMPARE(proxy.counts().value("attention").toInt(), 2);
        QCOMPARE(proxy.counts().value("active").toInt(), 0);
        QVERIFY(changed.count() >= 1);
        proxy.setNameFilter("sintel");
        QCOMPARE(proxy.counts().value("all").toInt(), 1);
        QCOMPARE(proxy.counts().value("attention").toInt(), 1);
        proxy.setNameFilter({});
        library.remove("hash1", false);
        QTRY_COMPARE(proxy.counts().value("all").toInt(), 1);
    }

    void continueWatchingListsUnfinishedVideosNewestFirst() {
        auto entry = [](const QString &key, const QJsonArray &files, const QList<int> &selected) {
            Library::Entry e;
            e.key = key;
            e.name = key;
            e.files = files;
            e.selected = selected;
            return e;
        };
        // A film part way through.
        Library::Entry film = entry("film", {file(0, "Film/Film.2010.1080p.mkv", 100)}, {0});
        film.positions = {{"0", 600000.0}};
        film.durations = {{"0", 2400000.0}};
        film.watchedAt = {{"0", 100.0}};
        film.thumbnail = "/tmp/film.jpg";
        // A series: only the episode watched last, not the finished one or the older one.
        Library::Entry show = entry("show", {file(0, "Show/Show.S01E01.mkv", 100), file(1, "Show/Show.S01E02.mkv", 100),
                                             file(2, "Show/Show.S01E03.mkv", 100)}, {0, 1, 2});
        show.positions = {{"0", 5000.0}, {"1", 7000.0}, {"2", 0.0}};
        show.durations = {{"0", 60000.0}, {"2", 60000.0}};
        show.watchedAt = {{"0", 150.0}, {"1", 200.0}, {"2", 300.0}};
        // Left out: never played, at its end, not a video, a file no longer selected.
        const Library::Entry fresh = entry("fresh", {file(0, "New.mkv", 100)}, {0});
        Library::Entry ended = entry("ended", {file(0, "Ended.mkv", 100)}, {0});
        ended.positions = {{"0", 59000.0}};
        ended.durations = {{"0", 60000.0}};
        ended.watchedAt = {{"0", 900.0}};
        Library::Entry text = entry("text", {file(0, "Notes.txt", 100)}, {0});
        text.positions = {{"0", 5000.0}};
        Library::Entry gone = entry("gone", {file(0, "Gone.mkv", 100)}, {});
        gone.positions = {{"0", 5000.0}};
        // Saved before watch times were kept: last in the row.
        Library::Entry old = entry("old", {file(0, "Old.mkv", 100)}, {0});
        old.positions = {{"0", 5000.0}};
        old.lastFile = 0;

        const QList<Library::Entry> all{old, film, fresh, ended, text, gone, show};
        const QVariantList items = Library::continueWatchingItems(all);
        QCOMPARE(items.size(), 3);
        const QVariantMap first = items.at(0).toMap(), second = items.at(1).toMap();
        QCOMPARE(first.value("key").toString(), QString("show"));
        QCOMPARE(first.value("fileIndex").toInt(), 1);
        QCOMPARE(first.value("name").toString(), QString("S01E02 · Show"));
        QCOMPARE(first.value("leftMs").toDouble(), -1.0); // length unknown
        QCOMPARE(second.value("key").toString(), QString("film"));
        QCOMPARE(second.value("progress").toDouble(), 0.25);
        QCOMPARE(second.value("leftMs").toDouble(), 1800000.0);
        QCOMPARE(second.value("thumbnail").toString(), QUrl::fromLocalFile("/tmp/film.jpg").toString());
        QCOMPARE(items.at(2).toMap().value("key").toString(), QString("old"));
        QCOMPARE(Library::continueWatchingItems(all, 1).size(), 1);
    }

    void continueWatchingFollowsThePlayer() {
        QTemporaryDir dir;
        Engine engine(dir.filePath("engine"));
        Library library(&engine, dir.filePath("data"), dir.filePath("save"));
        library.adopt("id1", "hash1", "m1", "Sintel", {file(0, "Sintel.mkv", 10)}, {0}, {});
        QVERIFY(library.continueWatching().isEmpty());
        QSignalSpy changed(&library, &Library::continueWatchingChanged);
        library.savePosition("hash1", 0, 30000, 60000);
        QCOMPARE(changed.count(), 1);
        QCOMPARE(library.continueWatching().size(), 1);
        // Kept across a restart, and gone once watched to the end.
        Library reloaded(&engine, dir.filePath("data"), dir.filePath("save"));
        QCOMPARE(reloaded.continueWatching().size(), 1);
        library.savePosition("hash1", 0, 60000, 60000);
        QVERIFY(library.continueWatching().isEmpty());
    }

    void libraryProxySortOrders() {
        // Recent: newer addedAt first.
        QCOMPARE(LibraryProxyModel::compare("a", 200, 0, "paused", "a",
                                            "b", 100, 0, "paused", "b", "recent"), -1);
        // Name: alphabetical, case-insensitive.
        QCOMPARE(LibraryProxyModel::compare("Beta", 1, 0, "paused", "b",
                                            "alpha", 2, 0, "paused", "a", "name"), 1);
        // Progress: higher first.
        QCOMPARE(LibraryProxyModel::compare("a", 1, 0.9, "downloading", "a",
                                            "b", 2, 0.2, "downloading", "b", "progress"), -1);
        // Status: by state string, then recent.
        QCOMPARE(LibraryProxyModel::compare("a", 1, 0, "done", "a",
                                            "b", 2, 0, "error", "b", "status"), -1);
        // Stable tie-break on key.
        QCOMPARE(LibraryProxyModel::compare("same", 10, 0.5, "paused", "aaa",
                                            "same", 10, 0.5, "paused", "bbb", "recent"), -1);
    }

    // --- desktop shell: settings persistence, window placement, tray, theme ---

    void reducedEffectsPersistsOnDesktop() {
        // policy.json marks Reduce motion Android-only; the desktop keeps it anyway.
        QTemporaryDir dir;
        const QString path = dir.filePath("settings.json");
        {
            Settings settings(path);
            QVERIFY(settings.keys().contains("reducedEffects"));
            QCOMPARE(settings.reducedEffects(), false);
            settings.setReducedEffects(true);
            QCOMPARE(settings.reducedEffects(), true);
            settings.setWindowState(10, 20, 900, 600, true);
            QVERIFY(settings.save());
        }
        Settings settings(path);
        QCOMPARE(settings.reducedEffects(), true);
        const QVariantMap window = settings.windowState();
        QCOMPARE(window.value("width").toInt(), 900);
        QCOMPARE(window.value("height").toInt(), 600);
        QCOMPARE(window.value("x").toInt(), 10);
        QCOMPARE(window.value("maximized").toBool(), true);
        settings.reset();
        QCOMPARE(settings.reducedEffects(), false);
    }

    void windowStateWithoutPosition() {
        QTemporaryDir dir;
        Settings settings(dir.filePath("settings.json"));
        QVERIFY(settings.windowState().isEmpty());
        QVERIFY(settings.restoredWindowState({}, 360, 240).isEmpty());
        settings.setWindowState(0, 0, 1000, 700, false, false);
        QVERIFY(!settings.windowState().contains("x"));
        const QVariantMap screen{{"x", 0}, {"y", 0}, {"width", 1920}, {"height", 1080}};
        const QVariantMap restored = settings.restoredWindowState({screen}, 360, 240);
        QCOMPARE(restored.value("width").toInt(), 1000);
        QVERIFY(!restored.contains("x"));
        settings.setWindowState(0, 0, 0, 700, false);  // ignored
        QCOMPARE(settings.windowState().value("width").toInt(), 1000);
    }

    void fitWindowGeometryKeepsWindowReachable() {
        const QList<QRect> screens{QRect(0, 0, 1920, 1080), QRect(1920, 0, 2560, 1440)};
        const QSize minimum(360, 240);
        // On a screen: unchanged.
        QCOMPARE(Settings::fitWindowGeometry(QRect(100, 100, 800, 600), true, screens, minimum), QRect(100, 100, 800, 600));
        // On the second monitor: stays there.
        QCOMPARE(Settings::fitWindowGeometry(QRect(2000, 50, 800, 600), true, screens, minimum), QRect(2000, 50, 800, 600));
        // That monitor is gone: centred on the first.
        QCOMPARE(Settings::fitWindowGeometry(QRect(2000, 50, 800, 600), true, {screens.first()}, minimum),
                 QRect(560, 240, 800, 600));
        // Bigger than any screen: shrunk to the largest.
        QCOMPARE(Settings::fitWindowGeometry(QRect(0, 0, 5000, 3000), true, screens, minimum).size(), QSize(2560, 1440));
        // Smaller than the minimum: grown to it.
        QCOMPARE(Settings::fitWindowGeometry(QRect(0, 0, 100, 50), true, screens, minimum).size(), minimum);
        // Hanging off the right edge with the title bar still reachable: pulled inside.
        QCOMPARE(Settings::fitWindowGeometry(QRect(1700, 100, 800, 600), true, {screens.first()}, minimum),
                 QRect(1120, 100, 800, 600));
        // Title bar above the screen: centred.
        QCOMPARE(Settings::fitWindowGeometry(QRect(100, -500, 800, 600), true, {screens.first()}, minimum),
                 QRect(560, 240, 800, 600));
        // Position unknown (Wayland): size only.
        QCOMPARE(Settings::fitWindowGeometry(QRect(0, 0, 800, 600), false, screens, minimum), QRect(-1, -1, 800, 600));
    }

    void bypassStatusFromEngine() {
        QTemporaryDir dir;
        Settings settings(dir.filePath("settings.json"));
        QList<EngineRequest> sent;
        QList<Engine::Reply> replies;
        EngineSettings engineSettings(&settings, [&](const QString &path, const QJsonObject &body, Engine::Reply reply) {
            sent << EngineRequest{path, body};
            replies << reply;
        });
        QVERIFY(!settings.bypassKnown());
        settings.setAntiDpiEnabled(true);
        QTRY_VERIFY(!sent.isEmpty());
        QCOMPARE(sent.last().path, QString("/bypass"));
        QSignalSpy spy(&settings, &Settings::bypassStatusChanged);
        QVERIFY(replies.last());
        replies.last()(QJsonObject{{"enabled", true}, {"active", false}, {"error", "Anti-DPI is not available in this version"}}, 200);
        QCOMPARE(spy.count(), 1);
        QVERIFY(settings.bypassKnown());
        QVERIFY(!settings.bypassActive());
        QCOMPARE(settings.bypassError(), QString("Anti-DPI is not available in this version"));
        replies.last()(QJsonObject{{"enabled", true}, {"active", true}}, 200);
        QVERIFY(settings.bypassActive());
        QVERIFY(settings.bypassError().isEmpty());
        // No engine: not running, with a reason.
        replies.last()(QJsonObject{}, 0);
        QVERIFY(!settings.bypassActive());
        QVERIFY(!settings.bypassError().isEmpty());
    }

    void defaultDownloadFolder() {
        QTemporaryDir dir;
        Settings settings(dir.filePath("settings.json"));
        QVERIFY(Settings::defaultDownloadFolder().endsWith("/Torrent Player"));
        QCOMPARE(settings.effectiveDownloadFolder(), Settings::defaultDownloadFolder());
        settings.setDownloadFolder(dir.filePath("mine"));
        QCOMPARE(settings.effectiveDownloadFolder(), dir.filePath("mine"));
    }

    void trayTooltipAndActions() {
        TraySummary empty;
        QCOMPARE(trayTooltip(empty), QString("Torrent Player"));
        QVERIFY(!trayCanPauseAll(empty));
        QVERIFY(!trayCanResumeAll(empty));

        TraySummary running;
        running.total = 3;
        running.downloading = 2;
        running.paused = 1;
        running.downloadSpeed = 2 * 1024 * 1024;
        running.uploadSpeed = 1000;
        const QString tip = trayTooltip(running);
        QVERIFY(tip.startsWith("Torrent Player\n↓ "));
        QVERIFY(tip.contains(Format::speed(running.downloadSpeed)));
        QVERIFY(tip.contains(Format::speed(running.uploadSpeed)));
        QVERIFY(tip.endsWith("2 downloading"));
        QVERIFY(trayCanPauseAll(running));
        QVERIFY(trayCanResumeAll(running));

        TraySummary paused;
        paused.total = paused.paused = 2;
        QVERIFY(trayTooltip(paused).endsWith("All paused"));
        QVERIFY(!trayCanPauseAll(paused));
        QVERIFY(trayCanResumeAll(paused));

        TraySummary seeding;
        seeding.total = 1;
        seeding.uploadSpeed = 5000;
        QVERIFY(trayTooltip(seeding).endsWith("Nothing downloading"));
    }

    void themeFollowsOmarchyLive() {
        // omarchy-theme-set stages next-theme and moves it over theme.
        QTemporaryDir dir;
        auto writeTheme = [&](const QString &folder, const QByteArray &accent) {
            QDir(dir.path()).mkpath(folder);
            QFile colors(dir.path() + "/" + folder + "/colors.toml");
            QVERIFY(colors.open(QIODevice::WriteOnly));
            colors.write("background = \"#000000\"\naccent = \"" + accent + "\"\n");
        };
        writeTheme("theme", "#112233");
        Theme theme(dir.path());
        QCOMPARE(theme.accent(), QString("#112233"));
        writeTheme("next-theme", "#e68e0d");
        QVERIFY(QDir(dir.path() + "/theme").removeRecursively());
        QVERIFY(QDir(dir.path()).rename("next-theme", "theme"));
        QTRY_COMPARE(theme.accent(), QString("#e68e0d"));
        // Edited in place.
        writeTheme("theme", "#445566");
        QTRY_COMPARE(theme.accent(), QString("#445566"));
        // Omarchy gone: back to the default accent.
        QVERIFY(QDir(dir.path() + "/theme").removeRecursively());
        QTRY_COMPARE(theme.accent(), QString("#FFD60A"));
        // And back again without a restart.
        writeTheme("theme", "#778899");
        QTRY_COMPARE(theme.accent(), QString("#778899"));
    }

    // ---- player (PlayerStats helpers and remembered preferences) ----

    void playerSpeedSteps() {
        QCOMPARE(PlayerStats::stepSpeed(1.0, 1), 1.25);
        QCOMPARE(PlayerStats::stepSpeed(1.0, -1), 0.75);
        QCOMPARE(PlayerStats::stepSpeed(4.0, 1), 4.0);
        QCOMPARE(PlayerStats::stepSpeed(0.25, -1), 0.25);
        // Off-step speeds (the 2x hold) go to the nearest step in that direction.
        QCOMPARE(PlayerStats::stepSpeed(1.1, 1), 1.25);
        QCOMPARE(PlayerStats::stepSpeed(1.1, -1), 1.0);
        QCOMPARE(PlayerStats::speedLabel(1.5), QString("1.5×"));
        QCOMPARE(PlayerStats::speedLabel(2.0), QString("2×"));
        QCOMPARE(PlayerStats::speedLabel(0.25), QString("0.25×"));
    }

    void playerDelayAndScale() {
        QCOMPARE(PlayerStats::delayLabel(0), QString("0 s"));
        QCOMPARE(PlayerStats::delayLabel(100), QString("+0.1 s"));
        QCOMPARE(PlayerStats::delayLabel(-1500), QString("−1.5 s"));
        QCOMPARE(PlayerStats::delayLabel(250), QString("+0.25 s"));
        QCOMPARE(PlayerStats::clampSubtitleScale(0.1), 0.5);
        QCOMPARE(PlayerStats::clampSubtitleScale(9), 3.0);
        QCOMPARE(PlayerStats::clampSubtitleScale(qQNaN()), 1.0);
        QCOMPARE(PlayerStats::clampSubtitleScale(1.2), 1.2);
    }

    void playerAspectProperties() {
        QCOMPARE(PlayerStats::aspectProperties("fit"),
                 QVariantMap({{"keepaspect", "yes"}, {"panscan", "0.0"}, {"video-aspect-override", "no"}}));
        QCOMPARE(PlayerStats::aspectProperties("crop").value("panscan").toString(), QString("1.0"));
        QCOMPARE(PlayerStats::aspectProperties("stretch").value("keepaspect").toString(), QString("no"));
        QCOMPARE(PlayerStats::aspectProperties("4:3").value("video-aspect-override").toString(), QString("4:3"));
        QCOMPARE(PlayerStats::aspectLabel("nonsense"), QString("Best fit"));
        QCOMPARE(PlayerStats::aspectModes().size(), 5);
    }

    void playerChapters() {
        const QVariantList chapters{QVariantMap{{"time", 0}, {"title", "Intro"}},
                                    QVariantMap{{"time", 60000}, {"title", ""}},
                                    QVariantMap{{"time", 120000}, {"title", "End"}}};
        QCOMPARE(PlayerStats::chapterAt(chapters, 0), 0);
        QCOMPARE(PlayerStats::chapterAt(chapters, 59999), 0);
        QCOMPARE(PlayerStats::chapterAt(chapters, 60000), 1);
        QCOMPARE(PlayerStats::chapterAt(chapters, 500000), 2);
        QCOMPARE(PlayerStats::chapterAt({}, 500), -1);
        QCOMPARE(PlayerStats::chapterAt({QVariantMap{{"time", 1000}}}, 500), -1);
        QCOMPARE(PlayerStats::chapterTitle(chapters, 0), QString("Intro"));
        QCOMPARE(PlayerStats::chapterTitle(chapters, 1), QString("Chapter 2"));
        QCOMPARE(PlayerStats::chapterTitle(chapters, 7), QString());
        // Well into a chapter: back to its start; just after it began: the one before.
        QCOMPARE(PlayerStats::previousChapter(chapters, 90000), 1);
        QCOMPARE(PlayerStats::previousChapter(chapters, 61000), 0);
        QCOMPARE(PlayerStats::previousChapter(chapters, 1000), -1);
    }

    void playerPrefsAreRemembered() {
        QTemporaryDir dir;
        const QString path = dir.filePath("player.ini");
        PlayerStats::setPrefsPath(path);
        {
            PlayerStats prefs;
            QCOMPARE(prefs.volume(), 1.0);
            QCOMPARE(prefs.aspect(), QString("fit"));
            QSignalSpy changed(&prefs, &PlayerStats::prefsChanged);
            prefs.setVolume(0.4);
            prefs.setVolume(0.4);
            prefs.setVolume(2.0); // clamped to 1
            prefs.setVolume(0.0);
            prefs.setSubtitleScale(1.5);
            prefs.setAspect("crop");
            prefs.setAspect("bogus"); // back to fit
            prefs.setAspect("16:9");
            QCOMPARE(changed.count(), 7);
        }
        // A fresh load (as the next run of the app) reads the file back.
        PlayerStats::setPrefsPath(path);
        PlayerStats again;
        QCOMPARE(again.volume(), 0.0);
        QCOMPARE(again.subtitleScale(), 1.5);
        QCOMPARE(again.aspect(), QString("16:9"));
        // Speed lasts for the run, not in the file.
        again.setSpeed(1.25);
        QCOMPARE(again.speed(), 1.25);
        QFile saved(path);
        QVERIFY(saved.open(QIODevice::ReadOnly));
        QVERIFY(!saved.readAll().contains("speed"));
        again.setSpeed(1.0);
        PlayerStats::setPrefsPath(QString());
    }

    // --- piece grid / world map performance ---

    void pieceGridSkipsRebuildWhenMapUnchanged() {
        const QJsonObject json = QJsonDocument::fromJson(R"({
            "id":"t1","totalPieces":20,"pieceLength":16384,
            "buckets":[{"start":0,"end":9,"total":10,"selected":10,"selectedVerified":4,"selectedReceiving":2},
                       {"start":10,"end":19,"total":10,"selected":10,"selectedVerified":10,"selectedReceiving":0}],
            "playback":[{"start":0,"end":3,"priority":"U"}],
            "playheads":[1]
        })").object();
        PieceGrid grid;
        QSignalSpy spy(&grid, &PieceGrid::mapChanged);
        grid.setPieces(json.toVariantMap());
        QCOMPARE(spy.count(), 1);
        QVERIFY(grid.hasMap());
        QCOMPARE(grid.summary().value("getting").toInt(), 2);
        // Identical poll: no mapChanged, no work.
        grid.setPieces(json.toVariantMap());
        QCOMPARE(spy.count(), 1);
        // Generation-only change still same content.
        QJsonObject again = json;
        again.insert("generation", 99);
        grid.setPieces(again.toVariantMap());
        QCOMPARE(spy.count(), 1);
        // Real change: receiving finished.
        QJsonObject done = json;
        QJsonArray buckets = done.value("buckets").toArray();
        QJsonObject b0 = buckets.at(0).toObject();
        b0.insert("selectedVerified", 6);
        b0.insert("selectedReceiving", 0);
        buckets.replace(0, b0);
        done.insert("buckets", buckets);
        grid.setPieces(done.toVariantMap());
        QCOMPARE(spy.count(), 2);
        QCOMPARE(grid.summary().value("getting").toInt(), 0);
    }

    void pieceHeatSameContentIgnoresGeneration() {
        PieceHeat::Map a = PieceHeat::parse(QJsonDocument::fromJson(R"({
            "id":"x","generation":1,"totalPieces":2,"pieceLength":16,
            "buckets":[{"start":0,"end":1,"total":2,"selected":2,"selectedVerified":1,"selectedReceiving":0}]
        })").object());
        PieceHeat::Map b = a;
        b.generation = 42;
        QVERIFY(a.sameContent(b));
        b.buckets[0].selectedVerified = 2;
        QVERIFY(!a.sameContent(b));
    }

    void worldMapCachesLandBetweenPeerCountTicks() {
        WorldMap map;
        map.setSize(QSizeF(600, 300));
        map.setCountries({countryRow("US", 2, "United States", -98, 39), countryRow("DE", 1, "Germany", 10, 51)});
        QImage img(600, 300, QImage::Format_ARGB32_Premultiplied);
        img.fill(Qt::black);
        {
            QPainter p(&img);
            map.paint(&p);
        }
        const int afterFirst = map.landRebuilds();
        QVERIFY(afterFirst >= 1);
        // Same countries, higher counts: land layer must stay cached (dots only).
        map.setCountries({countryRow("US", 5, "United States", -98, 39), countryRow("DE", 3, "Germany", 10, 51)});
        {
            QPainter p(&img);
            map.paint(&p);
        }
        QCOMPARE(map.landRebuilds(), afterFirst);
        // New active country forces a land rebuild.
        map.setCountries({countryRow("US", 5, "United States", -98, 39), countryRow("DE", 3, "Germany", 10, 51),
                          countryRow("JP", 1, "Japan", 138, 36)});
        {
            QPainter p(&img);
            map.paint(&p);
        }
        QVERIFY(map.landRebuilds() > afterFirst);
    }

    void worldMapLandCacheBeatsFullRedraw() {
        WorldMap map;
        map.setSize(QSizeF(900, 450));
        map.setCountries({countryRow("US", 4, "United States", -98, 39), countryRow("GB", 2, "United Kingdom", -2, 54)});
        QImage img(900, 450, QImage::Format_ARGB32_Premultiplied);
        // Warm geometry + land cache.
        {
            QPainter p(&img);
            map.paint(&p);
        }
        const int warmRebuilds = map.landRebuilds();
        QElapsedTimer timer;
        timer.start();
        for (int i = 0; i < 30; ++i) {
            QPainter p(&img);
            map.paint(&p);
        }
        const qint64 cachedNs = timer.nsecsElapsed();
        QCOMPARE(map.landRebuilds(), warmRebuilds);
        // Force a full land redraw each pass (size bump) — the pre-cache cost.
        timer.restart();
        for (int i = 0; i < 30; ++i) {
            map.setSize(QSizeF(900 + (i % 2), 450));
            QPainter p(&img);
            map.paint(&p);
        }
        const qint64 fullNs = timer.nsecsElapsed();
        QVERIFY2(cachedNs < fullNs,
                 qPrintable(QString("cached %1 ns should beat full redraw %2 ns").arg(cachedNs).arg(fullNs)));
        // Keep the numbers in the test log for the performance report.
        qDebug("worldmap paint: cached 30x %lld us, full-redraw 30x %lld us (%.1fx)",
               cachedNs / 1000, fullNs / 1000, double(fullNs) / double(qMax<qint64>(1, cachedNs)));
    }

    void worldMapSkipsRepaintWhenCountsUnchanged() {
        WorldMap map;
        QSignalSpy spy(&map, &WorldMap::summaryChanged);
        const QVariantList countries{countryRow("FR", 1, "France", 2, 46)};
        map.setCountries(countries);
        QVERIFY(spy.count() >= 1);
        const int after = spy.count();
        // New list object, same counts: countriesChanged may fire, summary stays put.
        map.setCountries({countryRow("FR", 1, "France", 2, 46)});
        QCOMPARE(spy.count(), after);
    }

    // --- engine recovery / library completion / notifications (desktop-core) ---

    void engineRestartDelayBackoff() {
        QCOMPARE(Engine::restartDelayMs(1), 1000);
        QCOMPARE(Engine::restartDelayMs(2), 3000);
        QCOMPARE(Engine::restartDelayMs(3), 10000);
        QCOMPARE(Engine::restartDelayMs(4), -1);
        QCOMPARE(Engine::restartDelayMs(0), -1);
        QCOMPARE(Engine::restartDelayMs(99), -1);
    }

    void libraryIsCompleteMatchesAndroidVerifiedSelected() {
        Library::Entry e;
        e.directPlay = false;
        e.ready = true;
        e.checking = false;
        e.selected = {0, 1};
        e.liveFiles = QJsonArray{
            QJsonObject{{"index", 0}, {"length", 100.0}, {"verifiedBytes", 100.0}},
            QJsonObject{{"index", 1}, {"length", 50.0}, {"verifiedBytes", 50.0}},
        };
        QVERIFY(Library::isComplete(e));

        e.liveFiles = QJsonArray{
            QJsonObject{{"index", 0}, {"length", 100.0}, {"verifiedBytes", 99.0}},
            QJsonObject{{"index", 1}, {"length", 50.0}, {"verifiedBytes", 50.0}},
        };
        QVERIFY(!Library::isComplete(e));

        e.directPlay = true;
        e.liveFiles = QJsonArray{
            QJsonObject{{"index", 0}, {"length", 100.0}, {"verifiedBytes", 100.0}},
            QJsonObject{{"index", 1}, {"length", 50.0}, {"verifiedBytes", 50.0}},
        };
        QVERIFY(!Library::isComplete(e)); // Direct Play never "completes" a download

        e.directPlay = false;
        e.checking = true;
        QVERIFY(!Library::isComplete(e));
        e.checking = false;
        e.ready = false;
        QVERIFY(!Library::isComplete(e));
        e.ready = true;
        e.selected = {};
        QVERIFY(!Library::isComplete(e));
    }

    void libraryCompletedFlagRoundTripsAndDefaultsFromProgress() {
        // Older library.json without "completed": treat finished downloads as already notified.
        const Library::Entry fromLegacy =
            Library::fromJson(QJsonObject{{"key", "done"}, {"progress", 1.0}, {"directPlay", false}});
        QVERIFY(fromLegacy.completed);
        Library::Entry e;
        e.key = "done";
        e.completed = true;
        QVERIFY(Library::fromJson(Library::toJson(e)).completed);
        e.completed = false;
        e.progress = 0.5;
        QVERIFY(!Library::fromJson(Library::toJson(e)).completed);
        // Direct Play at progress 1 must not look completed for notifications.
        QVERIFY(!Library::fromJson(QJsonObject{{"key", "dp"}, {"progress", 1.0}, {"directPlay", true}}).completed);
    }

    void deleteExportedRemovesEmptyParentsUpToSaveRoot() {
        QTemporaryDir dir;
        const QString save = dir.filePath("Downloads/Torrent Player");
        const QString nested = save + "/Show/Season 1";
        QVERIFY(QDir().mkpath(nested));
        const QString filePath = nested + "/ep.mkv";
        {
            QFile f(filePath);
            QVERIFY(f.open(QIODevice::WriteOnly));
            f.write("x");
        }
        // Sibling keeps the season folder when only one file is deleted.
        {
            QFile f(nested + "/other.mkv");
            QVERIFY(f.open(QIODevice::WriteOnly));
            f.write("y");
        }
        Library::deleteExported({filePath}, save);
        QVERIFY(!QFile::exists(filePath));
        QVERIFY(QFile::exists(nested + "/other.mkv"));
        QVERIFY(QDir(nested).exists());

        Library::deleteExported({nested + "/other.mkv"}, save);
        QVERIFY(!QDir(nested).exists());
        QVERIFY(!QDir(save + "/Show").exists());
        QVERIFY(QDir(save).exists()); // save root stays
    }

    void notifierSettingDefaultsOnAndPersists() {
        QTemporaryDir dir;
        const QString path = dir.filePath("notifications.json");
        {
            Notifier n(path);
            QVERIFY(n.enabled());
            QCOMPARE(Notifier::title(false), QString("Download finished"));
            QCOMPARE(Notifier::title(true), QString("Download failed"));
            QCOMPARE(Notifier::body("Sintel", {}), QString("Sintel"));
            QCOMPARE(Notifier::body("Sintel", "disk full"), QString("Sintel\ndisk full"));
            n.setEnabled(false);
            QVERIFY(!n.enabled());
        }
        Notifier reloaded(path);
        QVERIFY(!reloaded.enabled());
        reloaded.setEnabled(true);
        QVERIFY(reloaded.enabled());
        QFile file(path);
        QVERIFY(file.open(QIODevice::ReadOnly));
        const QJsonObject json = QJsonDocument::fromJson(file.readAll()).object();
        QCOMPARE(json.value("notifyDownloads").toBool(), true);
    }

    void trackPrefsRememberLanguageAcrossEpisodes() {
        // Same rules as Android TrackPrefs: exact lang+title+external, then lang.
        const QVariantList tracks{
            QVariantMap{{"id", 1}, {"lang", "eng"}, {"title", "English"}, {"external", false}},
            QVariantMap{{"id", 2}, {"lang", "jpn"}, {"title", "Japanese"}, {"external", false}},
            QVariantMap{{"id", 3}, {"lang", "eng"}, {"title", "Signs"}, {"external", true}},
        };
        TrackPrefs::Pref ja = TrackPrefs::fromTrack(tracks[1].toMap());
        QCOMPARE(TrackPrefs::matchTrack(ja, tracks), 2);
        TrackPrefs::Pref engSigns;
        engSigns.valid = true;
        engSigns.lang = "eng";
        engSigns.title = "Signs";
        engSigns.external = true;
        QCOMPARE(TrackPrefs::matchTrack(engSigns, tracks), 3);
        TrackPrefs::Pref engAny;
        engAny.valid = true;
        engAny.lang = "eng";
        engAny.title = "Other";
        QCOMPARE(TrackPrefs::matchTrack(engAny, tracks), 1); // lang fallback
        TrackPrefs::Pref off;
        off.valid = true;
        off.off = true;
        QCOMPARE(TrackPrefs::matchTrack(off, tracks), -1);
        QCOMPARE(TrackPrefs::matchTrack(TrackPrefs::Pref{}, tracks), -2);

        QTemporaryDir dir;
        const QString path = dir.filePath("track-prefs.json");
        {
            TrackPrefs prefs(path);
            prefs.save("show", "audio", false, "jpn", "Japanese", false);
            prefs.save("show", "sub", true, "", "", false);
            QCOMPARE(prefs.matchId("show", "audio", tracks), 2);
            QCOMPARE(prefs.matchId("show", "sub", tracks), -1);
            QCOMPARE(prefs.matchId("other", "audio", tracks), -2);
        }
        TrackPrefs reloaded(path);
        QCOMPARE(reloaded.matchId("show", "audio", tracks), 2);
        QCOMPARE(reloaded.matchId("show", "sub", tracks), -1);
        // Next episode of the same show still gets Japanese audio and subs off.
        const QVariantList episode2{
            QVariantMap{{"id", 10}, {"lang", "eng"}, {"title", "English"}, {"external", false}},
            QVariantMap{{"id", 11}, {"lang", "jpn"}, {"title", "日本語"}, {"external", false}},
        };
        QCOMPARE(reloaded.matchId("show", "audio", episode2), 11); // same lang, new title
    }

    void wheelScrollLoadsAndTunesFlickable() {
        QQmlEngine engine;
        QQmlComponent component(&engine);
        component.setData(
            "import QtQuick\n"
            "Flickable {\n"
            "    id: f\n"
            "    width: 400; height: 400; contentHeight: 2000\n"
            "    WheelScroll { id: ws; flickable: f }\n"
            "}\n",
            QUrl("qrc:/test_ws.qml"));
        QVERIFY2(!component.isError(), qPrintable(component.errorString()));
        QScopedPointer<QObject> root(component.create());
        QVERIFY(root);
        auto *flick = qobject_cast<QQuickItem *>(root.data());
        QVERIFY(flick);
        // boundsBehavior: StopAtBounds is 0 — compositor owns inertia, no custom flick coast
        QCOMPARE(flick->property("boundsBehavior").toInt(), 0);
        QCOMPARE(flick->property("pixelAligned").toBool(), false);
        QCOMPARE(flick->property("flickDeceleration").toDouble(), 1500.0);
    }

    void fileListShowsVideosFirstWithoutTheSharedFolder() {
        QVariantList files{QVariantMap{{"index", 0}, {"path", "Movie/a.srt"}, {"video", false}},
                           QVariantMap{{"index", 1}, {"path", "Movie/Extras/b.mkv"}, {"video", true}},
                           QVariantMap{{"index", 2}, {"path", "Movie/c.mkv"}, {"video", true}}};
        AddSession::arrangeFiles(files);
        QStringList paths;
        QList<int> indexes;
        for (const auto &f : files) {
            paths << f.toMap().value("path").toString();
            indexes << f.toMap().value("index").toInt();
        }
        QCOMPARE(paths, (QStringList{"Extras/b.mkv", "c.mkv", "a.srt"}));
        QCOMPARE(indexes, (QList<int>{1, 2, 0}));

        QVariantList mixed{QVariantMap{{"path", "A/x.mkv"}}, QVariantMap{{"path", "B/y.mkv"}}};
        AddSession::arrangeFiles(mixed);
        QCOMPARE(mixed.first().toMap().value("path").toString(), QString("A/x.mkv"));
    }

    void updaterReadsGitHubsAnswer() {
        QVERIFY(Updater::isNewer("2.10.0", "2.9.4"));
        QVERIFY(!Updater::isNewer("2.8.4", "2.8.4"));
        QVERIFY(!Updater::isNewer("", "2.8.4"));
        const auto asset = [](const char *name, const QJsonValue &digest, const char *url, int size) {
            return QJsonObject{{"name", name}, {"digest", digest}, {"browser_download_url", url}, {"size", size}};
        };
        const QJsonObject json{{"tag_name", "v2.9.0"}, {"html_url", "https://example.org/r"}, {"assets", QJsonArray{
            asset("TorrentPlayer-2.9.0-linux-x86_64.AppImage.zsync", "sha256:cc", "https://e.org/z", 1),
            asset("TorrentPlayer-2.9.0-linux-x86_64.AppImage", "sha256:AB", "https://e.org/a", 60),
            asset("TorrentPlayer-2.9.0-linux-aarch64.AppImage", "sha256:AC", "https://e.org/aa", 61),
            asset("TorrentPlayer-2.9.0-windows-arm64-setup.exe", "sha256:AD", "https://e.org/wa", 28),
            asset("TorrentPlayer-2.9.0-windows-x64-setup.exe", QJsonValue(), "https://e.org/w", 27)}}};
        const auto image = Updater::parse(json, Updater::Kind::AppImage, "x86_64");
        QCOMPARE(image.version, QString("2.9.0"));
        QCOMPARE(image.url, QUrl("https://e.org/a"));
        QCOMPARE(image.sha256, QString("ab"));
        QCOMPARE(image.size, qint64(60));
        QCOMPARE(Updater::parse(json, Updater::Kind::AppImage, "arm64").url, QUrl("https://e.org/aa"));
        QCOMPARE(Updater::parse(json, Updater::Kind::Installer, "arm64").url, QUrl("https://e.org/wa"));
        // No checksum: nothing is offered for download.
        QVERIFY(!Updater::parse(json, Updater::Kind::Installer, "x86_64").url.isValid());
        QVERIFY(!Updater::parse(json, Updater::Kind::Page).url.isValid());
    }
};

QTEST_MAIN(TorrentPlayerTests)
#include "torrentplayer_tests.moc"
