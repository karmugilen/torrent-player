#include "settings.h"

#include "platform.h"

#include <QDir>
#include <QFile>
#include <QFileInfo>
#include <QJsonArray>
#include <QJsonDocument>
#include <QPointer>
#include <QSaveFile>
#include <QStandardPaths>
#include <QTextStream>
#include <algorithm>

#if defined(Q_OS_WIN)
#ifndef NOMINMAX
#define NOMINMAX
#endif
#ifndef WIN32_LEAN_AND_MEAN
#define WIN32_LEAN_AND_MEAN
#endif
#include <windows.h>
#elif defined(Q_OS_MACOS)
#include <mach/mach.h>
#include <sys/sysctl.h>
#include <sys/types.h>
#endif

static constexpr qint64 MiB = 1024 * 1024;

Settings::Settings(const QString &path, const Policy &policy, QObject *parent)
    : QObject(parent), m_policy(policy), m_path(path) {
    m_saveTimer.setSingleShot(true);
    m_saveTimer.setInterval(300);
    connect(&m_saveTimer, &QTimer::timeout, this, &Settings::save);
    for (const QString &key : keys())
        m_values.insert(key, m_policy.defaultValue(key));
    m_autoMiB = m_policy.ramRule().minMiB;
    load();
    refreshAutoRamCache();
}

Settings::~Settings() {
    if (m_saveTimer.isActive())
        save();
}

QString Settings::defaultPath() {
#if TORRENTPLAYER_FREEDESKTOP
    return QDir::homePath() + "/.local/share/torrentplayer/settings.json";
#else
    return QStandardPaths::writableLocation(QStandardPaths::AppLocalDataLocation) + "/settings.json";
#endif
}

void Settings::load() {
    QFile file(m_path);
    if (!file.open(QIODevice::ReadOnly))
        return;
    const QJsonObject saved = QJsonDocument::fromJson(file.readAll()).object();
    for (const QString &key : keys())
        if (saved.contains(key))
            m_values.insert(key, m_policy.normalize(key, saved.value(key).toVariant()));
    // As on Android: an older file with a chosen size but no Auto flag keeps that size.
    if (!saved.contains("ramCacheAuto") && saved.contains("ramCacheMiB"))
        m_values.insert("ramCacheAuto", false);
    m_downloadFolder = saved.value("downloadFolder").toString();
    m_windowState = saved.value("window").toObject().toVariantMap();
}

QStringList Settings::keys() const {
    QStringList keys = m_policy.settingKeys("desktop");
    for (const QString &key : desktopOnlyKeys())
        if (!keys.contains(key))
            keys << key;
    return keys;
}

QString Settings::defaultDownloadFolder() {
    QString downloads = QStandardPaths::writableLocation(QStandardPaths::DownloadLocation);
    if (downloads.isEmpty())
        downloads = QDir::homePath() + "/Downloads";
    return downloads + "/Torrent Player";
}

QString Settings::effectiveDownloadFolder() const {
    return m_downloadFolder.isEmpty() ? defaultDownloadFolder() : m_downloadFolder;
}

void Settings::setBypassStatus(const QJsonObject &reply) {
    const bool active = reply.value("active").toBool();
    const QString error = reply.value("error").toString();
    if (m_bypassKnown && active == m_bypassActive && error == m_bypassError)
        return;
    m_bypassKnown = true;
    m_bypassActive = active;
    m_bypassError = error;
    emit bypassStatusChanged();
}

void Settings::setWindowState(int x, int y, int width, int height, bool maximized, bool positionKnown) {
    if (width <= 0 || height <= 0)
        return;
    QVariantMap state{{"width", width}, {"height", height}, {"maximized", maximized}};
    if (positionKnown) {
        state.insert("x", x);
        state.insert("y", y);
    }
    if (state == m_windowState)
        return;
    m_windowState = state;
    scheduleSave();
}

QRect Settings::fitWindowGeometry(const QRect &saved, bool positionKnown, const QList<QRect> &screens,
                                  const QSize &minimum) {
    QSize size = saved.size().expandedTo(minimum);
    QRect largest;
    for (const QRect &screen : screens)
        if (screen.width() * screen.height() > largest.width() * largest.height())
            largest = screen;
    if (largest.isValid())
        size = size.boundedTo(largest.size()).expandedTo(minimum);
    if (!positionKnown)
        return QRect(QPoint(-1, -1), size);
    // The top strip (where a title bar would be) must be reachable on some screen.
    QRect placed(saved.topLeft(), size);
    const QRect grip(placed.left(), placed.top(), placed.width(), std::min(40, placed.height()));
    for (const QRect &screen : screens) {
        const QRect overlap = screen.intersected(grip);
        if (overlap.width() >= std::min(120, grip.width()) && overlap.height() >= std::min(20, grip.height())) {
            // Pull it inside that screen where it fits.
            if (placed.right() > screen.right())
                placed.moveRight(std::max(screen.left() + placed.width() - 1, screen.right()));
            if (placed.bottom() > screen.bottom())
                placed.moveBottom(std::max(screen.top() + placed.height() - 1, screen.bottom()));
            placed.moveLeft(std::max(placed.left(), screen.left()));
            placed.moveTop(std::max(placed.top(), screen.top()));
            return placed;
        }
    }
    if (screens.isEmpty())
        return placed;
    const QRect first = screens.first();
    placed.moveCenter(first.center());
    placed.moveLeft(std::max(placed.left(), first.left()));
    placed.moveTop(std::max(placed.top(), first.top()));
    return placed;
}

QVariantMap Settings::restoredWindowState(const QVariantList &screens, int minWidth, int minHeight) const {
    if (m_windowState.isEmpty())
        return {};
    QList<QRect> areas;
    for (const QVariant &v : screens) {
        const QVariantMap m = v.toMap();
        areas << QRect(m.value("x").toInt(), m.value("y").toInt(), m.value("width").toInt(), m.value("height").toInt());
    }
    const bool positionKnown = m_windowState.contains("x") && m_windowState.contains("y");
    const QRect saved(m_windowState.value("x").toInt(), m_windowState.value("y").toInt(),
                      m_windowState.value("width").toInt(), m_windowState.value("height").toInt());
    if (saved.width() <= 0 || saved.height() <= 0)
        return {};
    const QRect fitted = fitWindowGeometry(saved, positionKnown, areas, QSize(minWidth, minHeight));
    QVariantMap out{{"width", fitted.width()}, {"height", fitted.height()},
                    {"maximized", m_windowState.value("maximized").toBool()}};
    if (positionKnown) {
        out.insert("x", fitted.x());
        out.insert("y", fitted.y());
    }
    return out;
}

void Settings::setDownloadFolder(const QString &path) {
    const QString cleaned = path.trimmed();
    if (cleaned == m_downloadFolder)
        return;
    m_downloadFolder = cleaned;
    scheduleSave();
    emit changed();
}

bool Settings::save() {
    m_saveTimer.stop();
    QDir().mkpath(QFileInfo(m_path).absolutePath());
    QJsonObject out;
    for (auto it = m_values.cbegin(); it != m_values.cend(); ++it)
        out.insert(it.key(), QJsonValue::fromVariant(it.value()));
    if (!m_downloadFolder.isEmpty())
        out.insert("downloadFolder", m_downloadFolder);
    if (!m_windowState.isEmpty())
        out.insert("window", QJsonObject::fromVariantMap(m_windowState));
    QSaveFile file(m_path);
    if (!file.open(QIODevice::WriteOnly))
        return false;
    file.write(QJsonDocument(out).toJson());
    return file.commit();
}

void Settings::scheduleSave() { m_saveTimer.start(); }

void Settings::setValue(const QString &key, const QVariant &value) {
    if (!m_values.contains(key))
        return;
    const QVariant normalized = m_policy.normalize(key, value);
    if (m_values.value(key) == normalized)
        return;
    m_values.insert(key, normalized);
    scheduleSave();
    emit settingChanged(key);
    emit changed();
}

QVariantMap Settings::values() const {
    QVariantMap out = m_values;
    if (out.contains("ramCacheMiB"))
        out.insert("ramCacheMiB", ramCacheMiB());
    return out;
}

void Settings::set(const QString &key, const QVariant &value) {
    if (key == "ramCacheAuto")
        setRamCacheAuto(value.toBool());
    else if (key == "ramCacheMiB")
        setRamCacheMiB(value.toInt());
    else
        setValue(key, value);
}

QVariantList Settings::catalog() const {
    QVariantList rows;
    for (const QString &key : keys()) {
        if (!m_policy.isShown(key))
            continue;
        const QVariantMap row = m_policy.catalogRow(key);
        if (row.isEmpty())
            qWarning("settings: %s has no kind a settings row can show", qPrintable(key));
        else
            rows << row;
    }
    // By page, then by place on the page.
    QStringList pages;
    for (const QVariant &page : m_policy.categories(rows))
        pages << page.toMap().value("id").toString();
    auto place = [&pages](const QVariant &row) {
        const QVariantMap r = row.toMap();
        return std::make_pair(pages.indexOf(r.value("category").toString()), r.value("order").toInt());
    };
    std::stable_sort(rows.begin(), rows.end(),
                     [&place](const QVariant &a, const QVariant &b) { return place(a) < place(b); });
    return rows;
}

void Settings::setRamCacheAuto(bool v) {
    if (v == ramCacheAuto())
        return;
    if (v)
        refreshAutoRamCache();
    m_appliedMiB = 0;
    setValue("ramCacheAuto", v);
}

void Settings::setRamCacheMiB(int mib) {
    const QVariant size = m_policy.normalize("ramCacheMiB", mib);
    if (!ramCacheAuto() && value("ramCacheMiB") == size)
        return;
    m_values.insert("ramCacheMiB", size);
    m_values.insert("ramCacheAuto", false);
    m_appliedMiB = 0;
    scheduleSave();
    emit settingChanged("ramCacheMiB");
    emit changed();
}

void Settings::setAppliedRamCacheMiB(int mib) {
    if (mib == m_appliedMiB)
        return;
    m_appliedMiB = mib;
    emit changed();
}

QVariantList Settings::ramCacheSteps() const {
    QVariantList steps;
    for (int step : m_policy.ramCacheStepsMiB())
        steps << step;
    return steps;
}

void Settings::setActiveTransfers(int count) {
    count = std::max(1, count);
    if (count == m_activeTransfers)
        return;
    m_activeTransfers = count;
    refreshAutoRamCache();
}

void Settings::refreshAutoRamCache() {
    qint64 total = 0, available = 0;
    if (!readSystemMemory(total, available))
        total = available = 0;
    const int size = autoRamCacheMiB(total, available, m_activeTransfers, m_policy.ramRule());
    if (size == m_autoMiB)
        return;
    m_autoMiB = size;
    if (ramCacheAuto()) {
        m_appliedMiB = 0;
        emit settingChanged("ramCacheMiB");
        emit changed();
    }
}

void Settings::reset() {
    bool any = false;
    for (const QString &key : keys()) {
        const QVariant def = m_policy.defaultValue(key);
        if (m_values.value(key) == def)
            continue;
        m_values.insert(key, def);
        any = true;
        emit settingChanged(key);
    }
    m_appliedMiB = 0;
    refreshAutoRamCache();
    save();
    if (any)
        emit changed();
}

bool readMemInfo(qint64 &totalBytes, qint64 &availableBytes, const QString &path) {
    QFile file(path);
    if (!file.open(QIODevice::ReadOnly | QIODevice::Text))
        return false;
    totalBytes = availableBytes = -1;
    QTextStream in(&file);
    QString line;
    while (in.readLineInto(&line)) {
        const QStringList parts = line.simplified().split(' ');
        if (parts.size() < 2)
            continue;
        const qint64 kib = parts[1].toLongLong();
        if (parts[0] == "MemTotal:")
            totalBytes = kib * 1024;
        else if (parts[0] == "MemAvailable:")
            availableBytes = kib * 1024;
    }
    return totalBytes > 0 && availableBytes >= 0;
}

bool readSystemMemory(qint64 &totalBytes, qint64 &availableBytes) {
#if defined(Q_OS_WIN)
    MEMORYSTATUSEX status;
    status.dwLength = sizeof(status);
    if (!GlobalMemoryStatusEx(&status))
        return false;
    totalBytes = qint64(status.ullTotalPhys);
    availableBytes = qint64(status.ullAvailPhys);
    return totalBytes > 0;
#elif defined(Q_OS_MACOS)
    uint64_t memsize = 0;
    size_t length = sizeof(memsize);
    if (sysctlbyname("hw.memsize", &memsize, &length, nullptr, 0) != 0 || memsize == 0)
        return false;
    totalBytes = qint64(memsize);
    // Free plus reclaimable pages, roughly what Linux calls MemAvailable.
    vm_statistics64_data_t vm;
    mach_msg_type_number_t count = HOST_VM_INFO64_COUNT;
    vm_size_t page = 0;
    if (host_page_size(mach_host_self(), &page) != KERN_SUCCESS ||
        host_statistics64(mach_host_self(), HOST_VM_INFO64, reinterpret_cast<host_info64_t>(&vm), &count) != KERN_SUCCESS)
        return false;
    availableBytes = qint64(vm.free_count + vm.inactive_count + vm.purgeable_count) * qint64(page);
    return true;
#else
    return readMemInfo(totalBytes, availableBytes);
#endif
}

// --- EngineSettings ---------------------------------------------------------

EngineSettings::EngineSettings(Engine *engine, Settings *settings, QObject *parent)
    : EngineSettings(settings, [engine](const QString &path, const QJsonObject &body, Engine::Reply reply) {
          engine->post(path, body, std::move(reply));
      }, parent) {
    connect(engine, &Engine::started, this, [this] {
        m_settings->refreshAutoRamCache();
        applyAll();
    });
}

EngineSettings::EngineSettings(Settings *settings, Post post, QObject *parent)
    : QObject(parent), m_settings(settings), m_post(std::move(post)) {
    // Sliders change settings many times a second; the engine hears the last value.
    m_flushTimer.setSingleShot(true);
    m_flushTimer.setInterval(250);
    connect(&m_flushTimer, &QTimer::timeout, this, &EngineSettings::flush);
    connect(settings, &Settings::settingChanged, this, [this](const QString &key) {
        m_pending.insert(key);
        m_flushTimer.start();
    });
}

void EngineSettings::setConditions(const DeviceConditions &conditions) {
    const DeviceConditions before = m_conditions;
    m_conditions = conditions;
    if (networkAllowed(*m_settings, before) != networkAllowed(*m_settings, conditions) ||
        batteryPaused(*m_settings, before) != batteryPaused(*m_settings, conditions))
        m_pending.insert("networkPolicy");
    if (seedingAllowed(*m_settings, before) != seedingAllowed(*m_settings, conditions))
        m_pending.insert("seedingEnabled");
    if (!m_pending.isEmpty())
        m_flushTimer.start();
}

bool EngineSettings::networkAllowed(const Settings &s, const DeviceConditions &c) {
    // UiModels.kt transferAllowed().
    const QString policy = s.networkPolicy();
    if (!c.connected)
        return false;
    if (policy == "WIFI_ONLY")
        return c.wifi;
    if (policy == "UNMETERED")
        return !c.metered;
    return true;
}

bool EngineSettings::batteryPaused(const Settings &s, const DeviceConditions &c) {
    const int threshold = s.policy().setting("pauseOnLowBattery").value("batteryPercent").toInt(15);
    return s.pauseOnLowBattery() && c.batteryPercent >= 0 && c.batteryPercent <= threshold && !c.charging;
}

bool EngineSettings::seedingAllowed(const Settings &s, const DeviceConditions &c) {
    // LibrarySession.kt applySeedingSettings().
    return networkAllowed(s, c) && c.connected && (!s.seedWiFiOnly() || c.wifi) &&
           (!s.seedChargingOnly() || c.charging) && !c.playing;
}

static EngineRequest settingsRequest(const QString &field, const QJsonValue &value) {
    return {"/settings", QJsonObject{{field, value}}};
}

static EngineRequest seedingRequest(const Settings &s, const DeviceConditions &c) {
    // EngineClient.kt setSeeding().
    return {"/settings", QJsonObject{
        {"seedingEnabled", s.seedingEnabled()},
        {"seedingAllowed", EngineSettings::seedingAllowed(s, c)},
        {"seedRatioMilli", s.seedRatioMilli()},
        {"seedTimeMinutes", s.seedTimeMinutes()},
        {"uploadRateBytesSec", s.seedingEnabled() ? qint64(s.seedUploadKiB()) * 1024 : qint64(0)},
    }};
}

// A setting's own request, from the route and field in its catalog entry.
static EngineRequest directRequest(const QString &key, const Policy::EngineBinding &binding, const Settings &s) {
    const QVariant value = s.value(key);
    const bool number = value.typeId() != QMetaType::Bool && value.typeId() != QMetaType::QString;
    return {binding.route, QJsonObject{{binding.field, number ? QJsonValue(value.toLongLong() * binding.multiply)
                                                              : QJsonValue::fromVariant(value)}}};
}

// The setting that a startOrder name stands for: one listing it in "requests", or whose
// /settings field it is. Empty for the composed requests and the hidden switches.
static QString settingForRequest(const QString &name, const Settings &s) {
    for (const QString &key : s.keys()) {
        const Policy::EngineBinding b = s.policy().engineBinding(key);
        if (b.isDirect() && (b.requests.isEmpty() ? b.route == "/settings" && b.field == name : b.requests.contains(name)))
            return key;
    }
    return {};
}

// The request a startOrder name stands for. The first few combine several settings, the
// device's state or a rule, so they are written out here; the rest come from the catalog.
static EngineRequest requestForField(const QString &field, const Settings &s, const DeviceConditions &c) {
    const QJsonObject engine = s.policy().engine();
    if (field == "dialRatePerSec") {
        const bool fast = engine.value("fastPeerSearch").toBool();
        const int rate = engine.value(fast ? "fastPeerSearchDialRatePerSec" : "dialRatePerSec").toInt(30);
        return settingsRequest(field, std::clamp(rate, 10, 80));
    }
    if (field == "ramCacheBytes")
        return settingsRequest(field, qint64(s.wantedRamCacheMiB()) * MiB);
    if (field == "seeding")
        return seedingRequest(s, c);
    if (field == "payloadTransfersAllowed")
        return settingsRequest(field, EngineSettings::networkAllowed(s, c) && !EngineSettings::batteryPaused(s, c));
    const QString key = settingForRequest(field, s);
    if (!key.isEmpty())
        return directRequest(key, s.policy().engineBinding(key), s);
    // A hidden engine switch: its value is in the policy.
    return settingsRequest(field, engine.value(field));
}

QList<EngineRequest> EngineSettings::startRequests(const Settings &s, const DeviceConditions &c) {
    QList<EngineRequest> requests;
    const QStringList order = s.policy().engine().value("startOrder").toVariant().toStringList();
    for (const QString &name : order)
        requests << requestForField(name, s, c);
    // Catalog settings the start order does not name.
    for (const QString &key : s.keys()) {
        const Policy::EngineBinding b = s.policy().engineBinding(key);
        if (b.isDirect() && b.requests.isEmpty() && !(b.route == "/settings" && order.contains(b.field)))
            requests << directRequest(key, b, s);
    }
    return requests;
}

QList<EngineRequest> EngineSettings::requestsFor(const QString &key, const Settings &s, const DeviceConditions &c) {
    const Policy::EngineBinding binding = s.policy().engineBinding(key);
    QList<EngineRequest> requests;
    for (const QString &name : binding.requests)
        requests << requestForField(name, s, c);
    if (binding.requests.isEmpty() && binding.isDirect())
        requests << directRequest(key, binding, s);
    return requests;
}

void EngineSettings::applyAll() {
    m_pending.clear();
    m_flushTimer.stop();
    send(startRequests(*m_settings, m_conditions));
}

void EngineSettings::flush() {
    QList<EngineRequest> requests;
    for (const QString &key : std::as_const(m_pending))
        for (const EngineRequest &r : requestsFor(key, *m_settings, m_conditions))
            if (!requests.contains(r))
                requests << r;
    m_pending.clear();
    send(requests);
}

void EngineSettings::send(const QList<EngineRequest> &requests) {
    for (const EngineRequest &r : requests) {
        Engine::Reply reply;
        if (r.path == "/bypass") {
            QPointer<Settings> settings = m_settings;
            reply = [settings](const QJsonObject &body, int status) {
                if (!settings)
                    return;
                if (status == 200)
                    settings->setBypassStatus(body);
                else
                    settings->setBypassStatus(QJsonObject{{"active", false},
                                                          {"error", body.value("error").toString(QObject::tr("the engine did not answer"))}});
            };
        } else if (r.body.contains("ramCacheBytes")) {
            // The engine may keep a larger size while a Direct Play torrent needs it.
            QPointer<Settings> settings = m_settings;
            reply = [settings](const QJsonObject &body, int status) {
                if (settings && status == 200 && body.contains("ramCacheBytes"))
                    settings->setAppliedRamCacheMiB(int(body.value("ramCacheBytes").toInteger() / MiB));
            };
        }
        m_post(r.path, r.body, reply);
    }
}
