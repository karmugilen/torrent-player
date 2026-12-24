#pragma once

#include <QSortFilterProxyModel>
#include <QString>
#include <QTimer>
#include <QVariantMap>

// Home-screen view of the library: name search, Android-style kind filters
// (All / Active / Ready / Attention), and sort (Recent / Name / Progress / Status).
class LibraryProxyModel : public QSortFilterProxyModel {
    Q_OBJECT
    Q_PROPERTY(QString nameFilter READ nameFilter WRITE setNameFilter NOTIFY filterChanged)
    Q_PROPERTY(QString kindFilter READ kindFilter WRITE setKindFilter NOTIFY filterChanged)
    // Torrents per kind (all, active, ready, attention) under the current name filter,
    // kept up to date as the library changes.
    Q_PROPERTY(QVariantMap counts READ counts NOTIFY countsChanged)
    Q_PROPERTY(QString sortMode READ sortMode WRITE setSortMode NOTIFY sortModeChanged)

public:
    explicit LibraryProxyModel(QObject *parent = nullptr);

    QString nameFilter() const { return m_nameFilter; }
    void setNameFilter(const QString &text);

    QString kindFilter() const { return m_kindFilter; }
    void setKindFilter(const QString &kind);

    QString sortMode() const { return m_sortMode; }
    void setSortMode(const QString &mode);

    QVariantMap counts() const { return m_counts; }
    void setSourceModel(QAbstractItemModel *model) override;

    // How many source rows match this kind under the current name filter (for chips).
    Q_INVOKABLE int countFor(const QString &kind) const;

    // Pure helpers (Android LibraryFilter / LibrarySort), for tests and filterAcceptsRow.
    static bool matchesKind(const QString &state, bool directPlay, double progress, const QString &kind);
    static bool nameMatches(const QString &name, const QString &query);
    static int compare(const QString &nameA, qint64 addedA, double progressA, const QString &stateA, const QString &keyA,
                       const QString &nameB, qint64 addedB, double progressB, const QString &stateB, const QString &keyB,
                       const QString &sortMode);

protected:
    bool filterAcceptsRow(int sourceRow, const QModelIndex &sourceParent) const override;
    bool lessThan(const QModelIndex &left, const QModelIndex &right) const override;

signals:
    void filterChanged();
    void sortModeChanged();
    void countsChanged();

private:
    void applySort();
    void refreshCounts();
    bool accepts(const QModelIndex &index, const QString &kind) const;

    QVariantMap m_counts;
    QTimer m_countTimer;
    QString m_nameFilter;
    QString m_kindFilter = QStringLiteral("all");
    QString m_sortMode = QStringLiteral("recent");
};
