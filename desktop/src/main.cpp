// torrentplayer — stream and download torrents on the desktop, with the
// Torrent Player engine from the Android app.

#include <QApplication>
#include <QDir>
#include <QEvent>
#include <QFileInfo>
#include <QFileOpenEvent>
#include <QIcon>
#include <QLocalServer>
#include <QLocalSocket>
#include <QQmlApplicationEngine>
#include <QQmlContext>
#include <QQmlEngine>
#include <QQuickStyle>
#include <QQuickWindow>
#include <QSGRendererInterface>
#include <QSortFilterProxyModel>
#include <QStandardPaths>
#include <QSurfaceFormat>
#include <QTimer>
#include <QUrl>
#include <clocale>
#include <cstdio>
#include <functional>

#include "addsession.h"
#include "autostart.h"
#include "battery.h"
#include "connections.h"
#include "engine.h"
#include "format.h"
#include "library.h"
#include "mpvitem.h"
#include "notifier.h"
#include "pipwindow.h"
#include "trackprefs.h"
#include "playback.h"
#include "nativefilepicker.h"
#include "platform.h"
#if TORRENTPLAYER_FREEDESKTOP
#include "portalfilepicker.h"
#endif
#include "settings.h"
#include "subtitles.h"
#include "theme.h"
#include "translator.h"
#include "tray.h"
#include "idleinhibit.h"
#include "updater.h"
#include "worldmap.h"

// Written by desktop/bin/build from Android versionName into build/app_version.h.
#if __has_include("app_version.h")
#include "app_version.h"
#endif
#ifndef APP_VERSION
#define APP_VERSION "0.0.0"
#endif

// Before 2.6.1 the socket's name was relative, which Qt puts in $TMPDIR: a launch with
// another TMPDIR (a browser's sandbox, a terminal) missed the running app and started a
// second one on the same engine folder. Linux now keeps it in the session's runtime folder.
static QString legacyServerName() {
    return Platform::instanceServerName(qEnvironmentVariable("USER", qEnvironmentVariable("USERNAME")));
}

static QString serverName() {
#if TORRENTPLAYER_FREEDESKTOP
    const QString runtime = qEnvironmentVariable("XDG_RUNTIME_DIR");
    if (!runtime.isEmpty() && QFileInfo(runtime).isDir())
        return runtime + "/" + legacyServerName();
#endif
    return legacyServerName();
}

// What a launch sends to the running app: a line with the Wayland activation token (the
// launcher's permission to raise a window), then the link line (empty: just show it).
static const QString TokenPrefix = QStringLiteral("xdg-activation-token:");

// macOS hands magnet links and .torrent files opened from Finder or the browser to
// the running app as QFileOpenEvent, not as arguments, and signals Dock icon clicks
// on a hidden window with QEvent::ApplicationActivate.
class FileOpenFilter : public QObject {
public:
    FileOpenFilter(std::function<void(const QString &)> open, std::function<void()> activate = {},
                   bool ignoreInitialActivate = false, QObject *parent = nullptr)
        : QObject(parent), m_open(std::move(open)), m_activate(std::move(activate)),
          m_ignoreInitialActivate(ignoreInitialActivate) {
        if (m_ignoreInitialActivate) {
            // Stop ignoring once startup settles so a later Dock click is never swallowed
            // if macOS launched the app unfocused without an initial ApplicationActivate.
            QTimer::singleShot(2000, this, [this] { m_ignoreInitialActivate = false; });
        }
    }

protected:
    bool eventFilter(QObject *watched, QEvent *event) override {
        if (event->type() == QEvent::FileOpen) {
            m_ignoreInitialActivate = false;
            auto *open = static_cast<QFileOpenEvent *>(event);
            const QString link = open->url().isLocalFile() ? open->file() : open->url().toString();
            if (!link.isEmpty())
                m_open(link);
            return true;
        }
        if (event->type() == QEvent::ApplicationActivate && m_activate) {
            if (m_ignoreInitialActivate) {
                m_ignoreInitialActivate = false;
                return false;
            }
            m_activate();
            return false;
        }
        return QObject::eventFilter(watched, event);
    }

private:
    std::function<void(const QString &)> m_open;
    std::function<void()> m_activate;
    bool m_ignoreInitialActivate = false;
};

// Graphics setup that must happen before the application object exists. mpv draws
// through OpenGL: macOS only offers a modern context as a 3.2+ core profile, and
// Windows must not fall back to ANGLE or software GL.
static void prepareOpenGL() {
#if defined(Q_OS_MACOS)
    QSurfaceFormat format = QSurfaceFormat::defaultFormat();
    format.setRenderableType(QSurfaceFormat::OpenGL);
    format.setVersion(3, 2);
    format.setProfile(QSurfaceFormat::CoreProfile);
    QSurfaceFormat::setDefaultFormat(format);
#elif defined(Q_OS_WIN)
    QCoreApplication::setAttribute(Qt::AA_UseDesktopOpenGL);
#endif
}

// One window and one engine per user: a second launch (a magnet clicked in
// the browser, a .torrent opened from the file manager) hands its link to the
// running app and exits.
static bool forwardToRunningApp(const QString &link, int timeoutMs) {
    QStringList names{serverName()};
    if (names.first() != legacyServerName())
        names << legacyServerName(); // an older version still running
    for (const QString &name : names) {
        QLocalSocket socket;
        socket.connectToServer(name);
        if (!socket.waitForConnected(timeoutMs))
            continue;
        QByteArray message;
        // Only the current protocol knows the token line; an older app would add it as a link.
        const QString token = qEnvironmentVariable("XDG_ACTIVATION_TOKEN");
        if (name == serverName() && !token.isEmpty())
            message += (TokenPrefix + token + "\n").toUtf8();
        message += (link + "\n").toUtf8();
        socket.write(message);
        socket.waitForBytesWritten(2000);
        socket.disconnectFromServer();
        if (socket.state() != QLocalSocket::UnconnectedState)
            socket.waitForDisconnected(1000);
        return true;
    }
    return false;
}

int main(int argc, char *argv[]) {
    prepareOpenGL();
    QApplication app(argc, argv);
    // libmpv refuses to start unless numbers parse the C way; set once here after
    // QApplication initializes the platform locale and before worker threads start.
    std::setlocale(LC_NUMERIC, "C");
    app.setApplicationName("torrentplayer");
    app.setApplicationVersion(QLatin1String(APP_VERSION));
    app.setDesktopFileName("torrentplayer");
    // The theme's icon on Linux; the built-in one where there is none (Windows, macOS).
    app.setWindowIcon(QIcon::fromTheme("torrentplayer", QIcon(":/icons/torrentplayer.png")));
    app.setQuitOnLastWindowClosed(false);

    QString link;
    bool startBackground = false;
    for (const QString &argument : app.arguments().mid(1)) {
        if (argument == "--help" || argument == "-h") {
            std::printf("Usage: torrentplayer [--background] [magnet link | torrent URL | file.torrent]\n");
            return 0;
        }
        if (argument == "--version") {
            std::printf("torrentplayer %s\n", APP_VERSION);
            return 0;
        }
        if (argument == "--background") {
            startBackground = true;
            continue;
        }
        if (!argument.startsWith("-"))
            link = argument.startsWith("file:") ? QUrl(argument).toLocalFile() : argument;
    }
    if (!link.isEmpty() && !link.startsWith("magnet:") && !link.contains("://"))
        link = QDir::current().absoluteFilePath(link);
    if (forwardToRunningApp(link, 500))
        return 0;

    QLocalServer server;
    server.setSocketOptions(QLocalServer::UserAccessOption);
    if (!server.listen(serverName()) && server.serverError() == QAbstractSocket::AddressInUseError) {
        // Taken: the running app may just be busy (or starting at this moment), so ask it
        // again with more patience before taking a socket a crashed app left behind.
        if (forwardToRunningApp(link, 3000))
            return 0;
        QLocalServer::removeServer(serverName());
        if (!server.listen(serverName()))
            qWarning("single instance: %s", qPrintable(server.errorString()));
    }

    QQuickStyle::setStyle("Material");
    qmlRegisterType<Connections>("Webtor", 1, 0, "TorrentConnections");
    qmlRegisterType<WorldMap>("Webtor", 1, 0, "WorldMap");
    // The player draws through libmpv's OpenGL render API.
    QQuickWindow::setGraphicsApi(QSGRendererInterface::OpenGL);
    qmlRegisterType<MpvPlayer>("TorrentPlayer", 1, 0, "MpvPlayer");
    qmlRegisterType<PlaybackControl>("TorrentPlayer", 1, 0, "PlaybackControl");

    Translator translator;
    app.installTranslator(&translator);

    // ~/.local/share/torrentplayer on Linux, %LOCALAPPDATA%\torrentplayer on Windows (not
    // the roaming profile: the engine keeps big part files here), and
    // ~/Library/Application Support/torrentplayer on macOS.
    const QString data = QStandardPaths::writableLocation(QStandardPaths::AppLocalDataLocation);
    QString downloads = QStandardPaths::writableLocation(QStandardPaths::DownloadLocation);
    if (downloads.isEmpty())
        downloads = QDir::homePath() + "/Downloads";

    Theme theme;
    Format format;
    Engine engine(data + "/engine");
    // User settings from shared/policy.json defaults; the engine hears them on every start.
    Settings settings(Settings::defaultPath());
    EngineSettings engineSettings(&engine, &settings);
    DeviceStatus deviceStatus(&settings, &engine);
    QObject::connect(&deviceStatus, &DeviceStatus::changed, &engineSettings, [&] {
        engineSettings.setConditions(deviceStatus.conditions());
    });
    engineSettings.setConditions(deviceStatus.conditions());

    const QString saveFolder =
        settings.downloadFolder().isEmpty() ? downloads + "/Torrent Player" : settings.downloadFolder();
    Library library(&engine, data, saveFolder);
    library.setSettings(&settings);
    AddSession adder(&engine, &library);
    Subtitles subtitles;
    Autostart autostart;
    // The home screen's search filters the library by name.
    QSortFilterProxyModel libraryView;
    libraryView.setSourceModel(&library);
    libraryView.setFilterRole(Library::NameRole);
    libraryView.setFilterCaseSensitivity(Qt::CaseInsensitive);
#if TORRENTPLAYER_FREEDESKTOP
    PortalFilePicker picker;
#else
    NativeFilePicker picker;
#endif

    QQmlApplicationEngine qml;
    QObject::connect(&translator, &Translator::changed, &qml, &QQmlEngine::retranslate);
    qml.rootContext()->setContextProperty("translator", &translator);
    qml.rootContext()->setContextProperty("theme", &theme);
    qml.rootContext()->setContextProperty("fmt", &format);
    qml.rootContext()->setContextProperty("engine", &engine);
    qml.rootContext()->setContextProperty("settings", &settings);
    qml.rootContext()->setContextProperty("library", &library);
    qml.rootContext()->setContextProperty("libraryView", &libraryView);
    qml.rootContext()->setContextProperty("adder", &adder);
    qml.rootContext()->setContextProperty("subtitles", &subtitles);
    qml.rootContext()->setContextProperty("picker", &picker);
    Tray tray(&library);
    qml.rootContext()->setContextProperty("deviceStatus", &deviceStatus);
    qml.rootContext()->setContextProperty("autostart", &autostart);
    qml.rootContext()->setContextProperty("tray", &tray);
    // Desktop notifications when a download finishes or fails; a click brings the window.
    Notifier notifier(Notifier::defaultPath());
    notifier.setTrayIcon(tray.trayIcon());
    QObject::connect(&library, &Library::downloadFinished, &notifier, &Notifier::downloadFinished);
    QObject::connect(&library, &Library::downloadFailed, &notifier, &Notifier::downloadFailed);
    QObject::connect(&notifier, &Notifier::activated, &tray, &Tray::showWindow);
    qml.rootContext()->setContextProperty("notifier", &notifier);
    Updater updater;
    qml.rootContext()->setContextProperty("updater", &updater);
    PipWindow pipWindow;
    qml.rootContext()->setContextProperty("pipWindow", &pipWindow);
    // Keep the screen awake while a video plays (Linux ScreenSaver Inhibit; Android FLAG_KEEP_SCREEN_ON).
    IdleInhibit idleInhibit;
    qml.rootContext()->setContextProperty("idleInhibit", &idleInhibit);
    // Audio / subtitle language kept per torrent across episodes (Android TrackPrefs).
    TrackPrefs trackPrefs(TrackPrefs::defaultPath());
    qml.rootContext()->setContextProperty("trackPrefs", &trackPrefs);
    qml.load(QUrl("qrc:/Main.qml"));
    if (qml.rootObjects().isEmpty())
        return 1;
    auto *window = qobject_cast<QQuickWindow *>(qml.rootObjects().first());
    tray.setWindow(window);

    if (window) {
        window->setPersistentGraphics(true);
        auto syncBackground = [window, &library] {
            const bool hidden = !window->isVisible()
                || window->visibility() == QWindow::Hidden
                || window->visibility() == QWindow::Minimized;
            library.setBackgroundMode(hidden);
        };
        QObject::connect(window, &QWindow::visibleChanged, &library, syncBackground);
        QObject::connect(window, &QWindow::visibilityChanged, &library, syncBackground);
        if (startBackground) {
            window->setVisible(false);
            tray.setBackgroundHintShown(true);
        }
        syncBackground();
    }

    QObject::connect(&server, &QLocalServer::newConnection, &app, [&] {
        while (QLocalSocket *socket = server.nextPendingConnection()) {
            QObject::connect(socket, &QLocalSocket::disconnected, socket, &QObject::deleteLater);
            QObject::connect(socket, &QLocalSocket::readyRead, socket, [socket, &adder, &tray] {
                while (socket->canReadLine()) {
                    const QString incoming = QString::fromUtf8(socket->readLine()).trimmed();
                    if (incoming.startsWith(TokenPrefix)) {
                        // Qt's Wayland plugin raises the window with this token on requestActivate.
                        qputenv("XDG_ACTIVATION_TOKEN", incoming.mid(TokenPrefix.size()).toUtf8());
                        continue;
                    }
                    tray.showWindow();
                    if (!incoming.isEmpty())
                        adder.start(incoming);
                }
            });
        }
    });

#ifdef Q_OS_MACOS
    FileOpenFilter fileOpen(
        [&](const QString &incoming) {
            tray.showWindow();
            adder.start(incoming);
        },
        [&] {
            if (window && (!window->isVisible() || (window->windowStates() & Qt::WindowMinimized)))
                tray.showWindow();
        },
        startBackground);
    app.installEventFilter(&fileOpen);
#endif

    // Keep active-transfer count for Auto RAM sizing.
    QObject::connect(&library, &Library::revisionChanged, &settings, [&] {
        settings.setActiveTransfers(std::max(1, library.activeCount()));
    });
    settings.setActiveTransfers(std::max(1, library.activeCount()));

    // The engine stops with the app; quitting closes its files cleanly.
    QObject::connect(&app, &QGuiApplication::aboutToQuit, &engine, &Engine::stop);
    engine.start();
    if (!link.isEmpty())
        adder.start(link);

    const int code = app.exec();
    // The new version must not find this one still answering.
    server.close();
    updater.launch();
    return code;
}
