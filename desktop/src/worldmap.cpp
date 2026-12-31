#include "worldmap.h"

#include <QFile>
#include <QJsonArray>
#include <QJsonDocument>
#include <QJsonObject>
#include <QLineF>
#include <QMouseEvent>
#include <QPainter>
#include <QPainterPath>
#include <QtMath>
#include <cmath>
#include <limits>

WorldMap::WorldMap(QQuickItem *parent) : QQuickPaintedItem(parent) {
    setAcceptedMouseButtons(Qt::LeftButton);
    setAntialiasing(true);
    setOpaquePainting(true);
    m_resizeTimer.setSingleShot(true);
    m_resizeTimer.setInterval(80);
    connect(&m_resizeTimer, &QTimer::timeout, this, [this] { update(); });
    rebuildSummary();
}

void WorldMap::setCountries(const QVariantList &countries) {
    if (m_countries == countries)
        return;
    const QHash<QString, int> counts = countsFrom(countries);
    // Same peer geography: keep the list for QML but skip summary/repaint work.
    if (counts == m_counts) {
        m_countries = countries;
        emit countriesChanged();
        return;
    }
    m_countries = countries;
    m_counts = counts;
    m_activeCodes.clear();
    for (auto it = m_counts.cbegin(); it != m_counts.cend(); ++it)
        if (it.value() > 0)
            m_activeCodes.append(it.key());
    m_activeCodes.sort();
    rebuildSummary();
    emit countriesChanged();
    update();
}

void WorldMap::setAccent(const QColor &color) {
    if (m_accent == color)
        return;
    m_accent = color;
    emit colorsChanged();
    update();
}

void WorldMap::setLand(const QColor &color) {
    if (m_land == color)
        return;
    m_land = color;
    emit colorsChanged();
    update();
}

void WorldMap::setLandActive(const QColor &color) {
    if (m_landActive == color)
        return;
    m_landActive = color;
    emit colorsChanged();
    update();
}

void WorldMap::setGrid(const QColor &color) {
    if (m_grid == color)
        return;
    m_grid = color;
    emit colorsChanged();
    update();
}

void WorldMap::setBackground(const QColor &color) {
    if (m_background == color)
        return;
    m_background = color;
    emit colorsChanged();
    update();
}

void WorldMap::setSelectedCode(const QString &code) {
    if (m_selectedCode == code)
        return;
    m_selectedCode = code;
    rebuildSummary();
    emit selectedCodeChanged();
    update();
}

void WorldMap::geometryChange(const QRectF &newGeometry, const QRectF &oldGeometry) {
    QQuickPaintedItem::geometryChange(newGeometry, oldGeometry);
    if (newGeometry.size() == oldGeometry.size())
        return;
    if (m_landImage.isNull())
        update();
    else
        m_resizeTimer.start();
}

QPointF WorldMap::project(double longitude, double latitude, const QSizeF &size) const {
    return { (longitude + 180.0) / 360.0 * size.width(), (90.0 - latitude) / 180.0 * size.height() };
}

QHash<QString, int> WorldMap::countsFrom(const QVariantList &countries) {
    QHash<QString, int> counts;
    for (const QVariant &value : countries) {
        const QVariantMap row = value.toMap();
        const QString code = row.value(QStringLiteral("code")).toString().toUpper();
        if (!code.isEmpty())
            counts.insert(code, row.value(QStringLiteral("count")).toInt());
    }
    return counts;
}

const WorldMap::SharedGeometry &WorldMap::sharedGeometry() {
    static const SharedGeometry geometry = [] {
        SharedGeometry g;
        QFile file(QStringLiteral(":/world-map.json"));
        if (!file.open(QIODevice::ReadOnly)) {
            g.failed = true;
            return g;
        }
        const QJsonArray array = QJsonDocument::fromJson(file.readAll()).array();
        g.shapes.reserve(array.size());
        for (const QJsonValue &value : array) {
            const QJsonObject country = value.toObject();
            CountryShape shape;
            shape.code = country.value(QStringLiteral("code")).toString().toUpper();
            shape.name = country.value(QStringLiteral("name")).toString();
            shape.longitude = country.value(QStringLiteral("longitude")).toDouble();
            shape.latitude = country.value(QStringLiteral("latitude")).toDouble();
            const QJsonArray rings = country.value(QStringLiteral("rings")).toArray();
            for (const QJsonValue &ringValue : rings) {
                Ring ring;
                const QJsonArray points = ringValue.toArray();
                ring.points.reserve(points.size());
                for (const QJsonValue &pointValue : points) {
                    const QJsonArray point = pointValue.toArray();
                    if (point.size() < 2)
                        continue;
                    ring.points.append(QPointF(point.at(0).toDouble(), point.at(1).toDouble()));
                }
                if (ring.points.isEmpty())
                    continue;
                QPainterPath outline;
                for (int i = 0; i < ring.points.size(); ++i) {
                    const QPointF lonLat = ring.points.at(i);
                    const QPointF point(lonLat.x() + 180.0, 90.0 - lonLat.y());
                    if (i == 0 || qAbs(lonLat.x() - ring.points.at(i - 1).x()) > 180.0)
                        outline.moveTo(point);
                    else
                        outline.lineTo(point);
                }
                outline.closeSubpath();
                shape.outlines.append(outline);
            }
            if (!shape.code.isEmpty())
                g.shapes.append(shape);
        }
        g.loaded = true;
        return g;
    }();
    return geometry;
}

void WorldMap::rebuildSummary() {
    const SharedGeometry &geom = sharedGeometry();
    const QString before = m_summary;
    int located = 0;
    int mappedCountries = 0;
    QString selectedLine;
    for (const CountryShape &shape : geom.shapes) {
        const int count = m_counts.value(shape.code);
        if (count <= 0)
            continue;
        located += count;
        ++mappedCountries;
        if (shape.code == m_selectedCode)
            selectedLine = tr("%1 · %n connected peers", "", count).arg(shape.name);
    }
    if (geom.failed) {
        m_summary = tr("World map unavailable");
    } else if (!geom.loaded) {
        m_summary = tr("Loading world map…");
    } else if (!selectedLine.isEmpty()) {
        m_summary = selectedLine;
    } else if (mappedCountries > 0) {
        m_summary = tr("%1 countries · %2 located peers")
                        .arg(mappedCountries)
                        .arg(located);
    } else {
        m_summary = tr("No peer locations available");
    }
    if (m_summary != before)
        emit summaryChanged();
}

QString WorldMap::landKey(const QSizeF &size, qreal dpr) const {
    return QStringLiteral("%1x%2@%3 %4 %5 %6 %7 %8 %9")
        .arg(size.width())
        .arg(size.height())
        .arg(dpr)
        .arg(m_background.name(QColor::HexArgb), m_grid.name(QColor::HexArgb), m_land.name(QColor::HexArgb),
             m_landActive.name(QColor::HexArgb), m_accent.name(QColor::HexArgb), m_activeCodes.join(','));
}

void WorldMap::drawLand(QPainter &painter, const QSizeF &size) const {
    painter.fillRect(QRectF(QPointF(0, 0), size), m_background);

    QColor grid = m_grid;
    grid.setAlpha(90);
    painter.setPen(QPen(grid, 1));
    for (int longitude = -120; longitude <= 120; longitude += 60) {
        const qreal x = project(longitude, 0, size).x();
        painter.drawLine(QPointF(x, 0), QPointF(x, size.height()));
    }
    for (int latitude = -60; latitude <= 60; latitude += 30) {
        const qreal y = project(0, latitude, size).y();
        painter.drawLine(QPointF(0, y), QPointF(size.width(), y));
    }

    QColor activeFill = m_landActive.isValid() ? m_landActive : m_accent;
    if (activeFill.alpha() == 255)
        activeFill.setAlpha(46);
    QColor activeStroke = m_accent;
    activeStroke.setAlpha(102);
    QColor idleStroke = m_accent;
    idleStroke.setAlpha(30);
    const QPen activePen(activeStroke, 0.5), idlePen(idleStroke, 0.5);
    const QTransform toItem = QTransform::fromScale(size.width() / 360.0, size.height() / 180.0);
    for (const CountryShape &shape : sharedGeometry().shapes) {
        const bool on = m_counts.value(shape.code) > 0;
        for (const QPainterPath &outline : shape.outlines) {
            const QPainterPath path = toItem.map(outline);
            painter.fillPath(path, on ? activeFill : m_land);
            painter.strokePath(path, on ? activePen : idlePen);
        }
    }
}

void WorldMap::paint(QPainter *painter) {
    const SharedGeometry &geom = sharedGeometry();
    const QSizeF size = boundingRect().size();
    if (size.width() < 1 || size.height() < 1)
        return;

    // Device pixels per item unit (HiDPI), so the cached layer maps 1:1 to the texture.
    const qreal dpr = qMax<qreal>(1, std::round(painter->deviceTransform().m11() * 100) / 100);
    const QString key = landKey(size, dpr);
    if (key != m_landImageKey || m_landImage.isNull()) {
        // Rasterize once per size/colours/active set. Peer-count ticks that keep the
        // same countries only redraw the dots below.
        m_landImage = QImage((size * dpr).toSize(), QImage::Format_ARGB32_Premultiplied);
        m_landImage.setDevicePixelRatio(dpr);
        QPainter layer(&m_landImage);
        layer.setRenderHint(QPainter::Antialiasing);
        drawLand(layer, size);
        layer.end();
        m_landImageKey = key;
        ++m_landRebuilds;
    }
    painter->drawImage(QPointF(0, 0), m_landImage);

    for (const CountryShape &shape : geom.shapes) {
        const int count = m_counts.value(shape.code);
        if (count <= 0)
            continue;
        const QPointF point = project(shape.longitude, shape.latitude, size);
        const qreal radius = (3.0 + qMin(count, 12) * 0.4) * (size.width() / 900.0 + 0.75);
        QColor glow = m_accent;
        glow.setAlpha(51);
        painter->setPen(Qt::NoPen);
        painter->setBrush(glow);
        painter->drawEllipse(point, radius + 4, radius + 4);
        QColor ring = m_accent;
        ring.setAlpha(153);
        painter->setPen(QPen(ring, 1));
        painter->setBrush(Qt::NoBrush);
        painter->drawEllipse(point, radius + 2, radius + 2);
        painter->setPen(Qt::NoPen);
        painter->setBrush(m_accent);
        painter->drawEllipse(point, radius * 0.65, radius * 0.65);
        if (shape.code == m_selectedCode) {
            painter->setPen(QPen(QColor(236, 236, 239), 1.5));
            painter->setBrush(Qt::NoBrush);
            painter->drawEllipse(point, radius + 3, radius + 3);
        }
    }
}

void WorldMap::mousePressEvent(QMouseEvent *event) {
    const QSizeF size = boundingRect().size();
    QString nearest;
    qreal best = std::numeric_limits<qreal>::max();
    for (const CountryShape &shape : sharedGeometry().shapes) {
        if (m_counts.value(shape.code) <= 0)
            continue;
        const QPointF point = project(shape.longitude, shape.latitude, size);
        const qreal distance = QLineF(point, event->position()).length();
        if (distance < best) {
            best = distance;
            nearest = shape.code;
        }
    }
    const qreal threshold = 24.0 * (size.width() / 900.0 + 0.75);
    setSelectedCode(best <= threshold ? nearest : QString());
    event->accept();
}
