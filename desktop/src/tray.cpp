#include "tray.h"

#include "format.h"
#include "library.h"

#include <QAction>
#include <QApplication>
#include <QCoreApplication>
#include <QIcon>
#include <QMenu>
#include <QQuickWindow>

static QString trayTr(const char *text, int n = -1) {
    return QCoreApplication::translate("Tray", text, nullptr, n);
}

QString traySpeedLine(const TraySummary &s) {
    return trayTr("↓ %1  ↑ %2").arg(Format::speed(s.downloadSpeed), Format::speed(s.uploadSpeed));
}

QString trayTooltip(const TraySummary &s) {
    const QString name = trayTr("Torrent Player");
    if (s.total <= 0)
        return name;
    QString state;
    if (s.downloading > 0)
        state = trayTr("%n downloading", s.downloading);
    else if (s.paused >= s.total)
        state = trayTr("All paused");
    else
        state = trayTr("Nothing downloading");
    return name + "\n" + traySpeedLine(s) + "\n" + state;
}

Tray::Tray(Library *library, QQuickWindow *window, QObject *parent)
    : QObject(parent), m_library(library) {
    m_icon.setIcon(QIcon::fromTheme(QStringLiteral("torrentplayer"), qApp->windowIcon()));
    buildMenu();
    connect(&m_icon, &QSystemTrayIcon::activated, this, &Tray::onActivated);
    if (m_library) {
        connect(m_library, &Library::revisionChanged, this, &Tray::updateTooltip);
        connect(m_library, &Library::countChanged, this, &Tray::updateTooltip);
    }
    setWindow(window);
    updateTooltip();
    if (available())
        m_icon.show();
}

Tray::~Tray() { delete m_menu; }

void Tray::setBackgroundHintShown(bool shown) {
    if (m_backgroundHintShown == shown)
        return;
    m_backgroundHintShown = shown;
    emit backgroundHintShownChanged();
}

void Tray::setWindow(QQuickWindow *window) {
    if (m_window)
        disconnect(m_window, nullptr, this, nullptr);
    m_window = window;
    if (m_window) {
        connect(m_window, &QWindow::visibleChanged, this, &Tray::updateMenu);
        connect(m_window, &QWindow::windowStateChanged, this, &Tray::updateMenu);
    }
    updateMenu();
}

bool Tray::windowShown() const {
    return m_window && m_window->isVisible() && !(m_window->windowStates() & Qt::WindowMinimized);
}

void Tray::showWindow() {
    if (!m_window)
        return;
    // Hidden windows keep their state: a maximized one comes back maximized.
    if (m_window->windowStates() & Qt::WindowMinimized)
        m_window->setWindowStates(m_window->windowStates() & ~Qt::WindowMinimized);
    m_window->show();
    m_window->raise();
    m_window->requestActivate();
}

void Tray::hideToTray() {
    if (!m_window)
        return;
    const bool first = !m_backgroundHintShown;
    m_window->hide();
    if (first) {
        setBackgroundHintShown(true);
        emit firstHideToTray();
        if (available()) {
            m_icon.showMessage(tr("Torrent Player"),
                               tr("Torrent Player keeps downloading in the background"),
                               QSystemTrayIcon::Information, 4000);
        }
    }
}

void Tray::toggleWindow() {
    if (windowShown())
        hideToTray();
    else
        showWindow();
}

TraySummary Tray::summary() const {
    TraySummary s;
    if (!m_library)
        return s;
    s.downloading = m_library->activeCount();
    s.downloadSpeed = m_library->downloadSpeed();
    s.uploadSpeed = m_library->uploadSpeed();
    const QStringList keys = m_library->libraryKeys();
    s.total = keys.size();
    for (const QString &key : keys)
        if (const auto *e = m_library->entry(key); e && e->paused)
            ++s.paused;
    return s;
}

void Tray::updateTooltip() {
    const QString tip = trayTooltip(summary());
    if (m_icon.toolTip() != tip)
        m_icon.setToolTip(tip);
    updateMenu();
}

void Tray::onActivated(QSystemTrayIcon::ActivationReason reason) {
    // A double click also sends Trigger first; reacting to both would show then hide.
    if (reason == QSystemTrayIcon::Trigger)
        toggleWindow();
}

void Tray::buildMenu() {
    m_menu = new QMenu();
    m_speedAction = m_menu->addAction(QString());
    m_speedAction->setEnabled(false);
    m_menu->addSeparator();
    m_showAction = m_menu->addAction(QString());
    connect(m_showAction, &QAction::triggered, this, &Tray::toggleWindow);
    m_menu->addSeparator();
    m_pauseAction = m_menu->addAction(tr("Pause all"));
    m_resumeAction = m_menu->addAction(tr("Resume all"));
    if (m_library) {
        connect(m_pauseAction, &QAction::triggered, m_library, &Library::pauseAll);
        connect(m_resumeAction, &QAction::triggered, m_library, &Library::resumeAll);
    }
    m_menu->addSeparator();
    m_quitAction = m_menu->addAction(tr("Quit"));
    connect(m_quitAction, &QAction::triggered, this, &Tray::quitRequested);
    m_icon.setContextMenu(m_menu);
}

// Updates the actions in place: rebuilding them on every library poll would close
// or reset a menu the user has open.
void Tray::updateMenu() {
    if (!m_menu)
        return;
    const TraySummary s = summary();
    m_speedAction->setText(traySpeedLine(s));
    m_speedAction->setVisible(s.total > 0);
    m_showAction->setText(windowShown() ? tr("Hide window") : tr("Show window"));
    m_pauseAction->setEnabled(trayCanPauseAll(s));
    m_resumeAction->setEnabled(trayCanResumeAll(s));
}
