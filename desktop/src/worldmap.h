#pragma once

#include <QColor>
#include <QHash>
#include <QImage>
#include <QPainterPath>
#include <QQuickPaintedItem>
#include <QTimer>
#include <QVariantList>
#include <QVector>

// Equirectangular world map with country polygons from world-map.json and dots
// sized by peer count at each country's label point (same asset as Android).
//
// Cost: the land layer (background, graticule, every country) is rendered once into an
// image per size, colours and set of active countries; a repaint for new peer counts or a
// selection only draws that image and the dots. Country outlines are built once.
class WorldMap : public QQuickPaintedItem {
    Q_OBJECT
    Q_PROPERTY(QVariantList countries READ countries WRITE setCountries NOTIFY countriesChanged)
    Q_PROPERTY(QColor accent READ accent WRITE setAccent NOTIFY colorsChanged)
    Q_PROPERTY(QColor land READ land WRITE setLand NOTIFY colorsChanged)
    Q_PROPERTY(QColor landActive READ landActive WRITE setLandActive NOTIFY colorsChanged)
    Q_PROPERTY(QColor grid READ grid WRITE setGrid NOTIFY colorsChanged)
    Q_PROPERTY(QColor background READ background WRITE setBackground NOTIFY colorsChanged)
    Q_PROPERTY(QString selectedCode READ selectedCode WRITE setSelectedCode NOTIFY selectedCodeChanged)
    Q_PROPERTY(QString summary READ summary NOTIFY summaryChanged)

public:
    explicit WorldMap(QQuickItem *parent = nullptr);

    QVariantList countries() const { return m_countries; }
    void setCountries(const QVariantList &countries);

    QColor accent() const { return m_accent; }
    void setAccent(const QColor &color);
    QColor land() const { return m_land; }
    void setLand(const QColor &color);
    QColor landActive() const { return m_landActive; }
    void setLandActive(const QColor &color);
    QColor grid() const { return m_grid; }
    void setGrid(const QColor &color);
    QColor background() const { return m_background; }
    void setBackground(const QColor &color);

    QString selectedCode() const { return m_selectedCode; }
    void setSelectedCode(const QString &code);
    QString summary() const { return m_summary; }
    // How often the land layer was rasterized (tests / diagnostics).
    int landRebuilds() const { return m_landRebuilds; }

    void paint(QPainter *painter) override;

signals:
    void countriesChanged();
    void colorsChanged();
    void selectedCodeChanged();
    void summaryChanged();

protected:
    void mousePressEvent(QMouseEvent *event) override;
    void geometryChange(const QRectF &newGeometry, const QRectF &oldGeometry) override;

private:
    struct Ring {
        QVector<QPointF> points; // lon, lat
    };
    struct CountryShape {
        QString code;
        QString name;
        double longitude = 0;
        double latitude = 0;
        // One closed path per ring, in degrees east of -180 and south of +90.
        QVector<QPainterPath> outlines;
    };

    struct SharedGeometry {
        QVector<CountryShape> shapes;
        bool loaded = false;
        bool failed = false;
    };

    static const SharedGeometry &sharedGeometry();
    void rebuildSummary();
    QPointF project(double longitude, double latitude, const QSizeF &size) const;
    static QHash<QString, int> countsFrom(const QVariantList &countries);
    QString landKey(const QSizeF &size, qreal dpr) const;
    void drawLand(QPainter &painter, const QSizeF &size) const;

    QVariantList m_countries;
    QHash<QString, int> m_counts;
    QStringList m_activeCodes; // sorted; land cache key
    QColor m_accent{0xFF, 0xD6, 0x0A};
    QColor m_land{0x2A, 0x2A, 0x2F};
    QColor m_landActive{0xFF, 0xD6, 0x0A, 46};
    QColor m_grid{0x3A, 0x3A, 0x42};
    QColor m_background{0x11, 0x11, 0x14};
    QString m_selectedCode;
    QString m_summary;
    QImage m_landImage;
    QString m_landImageKey;
    QTimer m_resizeTimer;
    // Test/diag: how many times the land layer was rasterized.
    int m_landRebuilds = 0;
};
