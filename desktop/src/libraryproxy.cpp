#include "libraryproxy.h"

#include "library.h"

#include <QCoreApplication>
#include <QtQml>

LibraryProxyModel::LibraryProxyModel(QObject *parent) : QSortFilterProxyModel(parent) {
    setFilterCaseSensitivity(Qt::CaseInsensitive);
    setDynamicSortFilter(true);
    applySort();
    // One poll changes every row in turn: count once after all of them.
    m_countTimer.setSingleShot(true);
    m_countTimer.setInterval(0);
    connect(&m_countTimer, &QTimer::timeout, this, &LibraryProxyModel::refreshCounts);
}

void LibraryProxyModel::setSourceModel(QAbstractItemModel *model) {
    if (sourceModel())
        disconnect(sourceModel(), nullptr, &m_countTimer, nullptr);
    QSortFilterProxyModel::setSourceModel(model);
    if (model) {
        const auto later = qOverload<>(&QTimer::start);
        connect(model, &QAbstractItemModel::dataChanged, &m_countTimer, later);
        connect(model, &QAbstractItemModel::rowsInserted, &m_countTimer, later);
        connect(model, &QAbstractItemModel::rowsRemoved, &m_countTimer, later);
        connect(model, &QAbstractItemModel::modelReset, &m_countTimer, later);
    }
    refreshCounts();
}

void LibraryProxyModel::refreshCounts() {
    QVariantMap counts;
    for (const char *kind : {"all", "active", "ready", "attention"})
        counts.insert(QLatin1String(kind), countFor(QLatin1String(kind)));
    if (counts == m_counts)
        return;
    m_counts = counts;
    emit countsChanged();
}

void LibraryProxyModel::setNameFilter(const QString &text) {
    if (m_nameFilter == text)
        return;
    m_nameFilter = text;
    refreshCounts();
    // beginFilterChange/endFilterChange landed in Qt 6.10; CI and Arch still build with 6.8.
#if QT_VERSION >= QT_VERSION_CHECK(6, 10, 0)
    beginFilterChange();
    endFilterChange();
#else
    invalidateFilter();
#endif
    emit filterChanged();
}

void LibraryProxyModel::setKindFilter(const QString &kind) {
    const QString normalized = kind.isEmpty() ? QStringLiteral("all") : kind.toLower();
    if (m_kindFilter == normalized)
        return;
    m_kindFilter = normalized;
#if QT_VERSION >= QT_VERSION_CHECK(6, 10, 0)
    beginFilterChange();
    endFilterChange();
#else
    invalidateFilter();
#endif
    emit filterChanged();
}

void LibraryProxyModel::setSortMode(const QString &mode) {
    const QString normalized = mode.isEmpty() ? QStringLiteral("recent") : mode.toLower();
    if (m_sortMode == normalized)
        return;
    m_sortMode = normalized;
    applySort();
    emit sortModeChanged();
}

void LibraryProxyModel::applySort() {
    // Ascending vs descending is decided inside lessThan for each mode.
    sort(0, Qt::AscendingOrder);
}

bool LibraryProxyModel::nameMatches(const QString &name, const QString &query) {
    const QString q = query.trimmed();
    if (q.isEmpty())
        return true;
    return name.contains(q, Qt::CaseInsensitive);
}

bool LibraryProxyModel::matchesKind(const QString &state, bool directPlay, double progress, const QString &kind) {
    const QString k = kind.isEmpty() ? QStringLiteral("all") : kind.toLower();
    if (k == QLatin1String("all"))
        return true;
    if (k == QLatin1String("active")) {
        // Running work: not paused, not finished, not errored.
        return state == QLatin1String("downloading") || state == QLatin1String("starting")
            || state == QLatin1String("fetching") || state == QLatin1String("checking")
            || state == QLatin1String("searching") || state == QLatin1String("waiting");
    }
    if (k == QLatin1String("ready")) {
        // Finished downloads, or Direct Play with something already buffered.
        return state == QLatin1String("done") || (directPlay && progress > 0);
    }
    if (k == QLatin1String("attention"))
        return state == QLatin1String("error");
    return true;
}

int LibraryProxyModel::compare(const QString &nameA, qint64 addedA, double progressA, const QString &stateA,
                               const QString &keyA, const QString &nameB, qint64 addedB, double progressB,
                               const QString &stateB, const QString &keyB, const QString &sortMode) {
    const QString mode = sortMode.isEmpty() ? QStringLiteral("recent") : sortMode.toLower();
    auto byKey = [&]() { return QString::compare(keyA, keyB, Qt::CaseInsensitive); };
    auto byAddedDesc = [&]() {
        if (addedA != addedB)
            return addedA > addedB ? -1 : 1;
        return byKey();
    };

    if (mode == QLatin1String("name")) {
        const int byName = QString::compare(nameA, nameB, Qt::CaseInsensitive);
        if (byName != 0)
            return byName;
        return byAddedDesc();
    }
    if (mode == QLatin1String("progress")) {
        if (!qFuzzyCompare(progressA + 1.0, progressB + 1.0))
            return progressA > progressB ? -1 : 1;
        return byAddedDesc();
    }
    if (mode == QLatin1String("status")) {
        const int byState = QString::compare(stateA, stateB, Qt::CaseInsensitive);
        if (byState != 0)
            return byState;
        return byAddedDesc();
    }
    // recent (default)
    return byAddedDesc();
}

bool LibraryProxyModel::accepts(const QModelIndex &index, const QString &kind) const {
    if (!index.isValid())
        return false;
    const QString name = index.data(Library::NameRole).toString();
    if (!nameMatches(name, m_nameFilter))
        return false;
    const QString state = index.data(Library::StateRole).toString();
    const bool directPlay = index.data(Library::DirectPlayRole).toBool();
    const double progress = index.data(Library::ProgressRole).toDouble();
    return matchesKind(state, directPlay, progress, kind);
}

bool LibraryProxyModel::filterAcceptsRow(int sourceRow, const QModelIndex &sourceParent) const {
    QAbstractItemModel *src = sourceModel();
    if (!src)
        return false;
    return accepts(src->index(sourceRow, 0, sourceParent), m_kindFilter);
}

bool LibraryProxyModel::lessThan(const QModelIndex &left, const QModelIndex &right) const {
    const QString nameA = left.data(Library::NameRole).toString();
    const QString nameB = right.data(Library::NameRole).toString();
    const qint64 addedA = qint64(left.data(Library::AddedRole).toDouble());
    const qint64 addedB = qint64(right.data(Library::AddedRole).toDouble());
    const double progressA = left.data(Library::ProgressRole).toDouble();
    const double progressB = right.data(Library::ProgressRole).toDouble();
    const QString stateA = left.data(Library::StateRole).toString();
    const QString stateB = right.data(Library::StateRole).toString();
    const QString keyA = left.data(Library::KeyRole).toString();
    const QString keyB = right.data(Library::KeyRole).toString();
    return compare(nameA, addedA, progressA, stateA, keyA, nameB, addedB, progressB, stateB, keyB, m_sortMode) < 0;
}

int LibraryProxyModel::countFor(const QString &kind) const {
    QAbstractItemModel *src = sourceModel();
    if (!src)
        return 0;
    int n = 0;
    const int rows = src->rowCount();
    for (int i = 0; i < rows; ++i) {
        if (accepts(src->index(i, 0), kind))
            ++n;
    }
    return n;
}

static void registerLibraryProxy() {
    qmlRegisterType<LibraryProxyModel>("TorrentPlayer", 1, 0, "LibraryProxyModel");
}
Q_COREAPP_STARTUP_FUNCTION(registerLibraryProxy)
