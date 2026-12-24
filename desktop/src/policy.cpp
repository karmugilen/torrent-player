#include "policy.h"

#include <QFile>
#include <QJsonArray>
#include <QJsonDocument>
#include <algorithm>
#include <climits>

const Policy &Policy::instance() {
    static const Policy policy = [] {
        Policy p = load(":/policy.json");
        if (!p.isValid())
            qWarning("policy: %s", qPrintable(p.error()));
        return p;
    }();
    return policy;
}

Policy Policy::load(const QString &path) {
    Policy p;
    QFile file(path);
    if (!file.open(QIODevice::ReadOnly)) {
        p.m_error = QString("cannot read %1").arg(path);
        return p;
    }
    QJsonParseError parse;
    const QJsonDocument doc = QJsonDocument::fromJson(file.readAll(), &parse);
    if (parse.error != QJsonParseError::NoError || !doc.isObject()) {
        p.m_error = QString("%1: %2").arg(path, parse.errorString());
        return p;
    }
    p.m_root = doc.object();
    if (!p.m_root.value("settings").isObject())
        p.m_error = QString("%1: no settings section").arg(path);
    return p;
}

QStringList Policy::settingKeys(const QString &platform) const {
    QStringList keys;
    const QJsonObject settings = m_root.value("settings").toObject();
    for (auto it = settings.begin(); it != settings.end(); ++it) {
        if (it.key().startsWith('_') || !it.value().isObject())
            continue;
        const QJsonValue platforms = it.value().toObject().value("platforms");
        if (platforms.isArray() && !platforms.toArray().contains(platform))
            continue;
        keys << it.key();
    }
    keys.sort();
    return keys;
}

QJsonObject Policy::setting(const QString &key) const {
    return m_root.value("settings").toObject().value(key).toObject();
}

QVariant Policy::defaultValue(const QString &key) const {
    return setting(key).value("default").toVariant();
}

bool Policy::isVisible(const QString &key) const { return setting(key).value("visible").toBool(); }

QVariantList Policy::options(const QString &key) const {
    return setting(key).value("options").toArray().toVariantList();
}

QVariant Policy::normalize(const QString &key, const QVariant &value) const {
    const QJsonObject s = setting(key);
    const QJsonValue def = s.value("default");
    if (def.isBool())
        return value.typeId() == QMetaType::Bool ? value.toBool() : def.toBool();
    if (def.isString()) {
        const QString text = value.toString();
        const QVariantList choices = options(key);
        if (!value.isValid() || (!choices.isEmpty() && !choices.contains(text)))
            return def.toString();
        return text;
    }
    if (def.isDouble()) {
        bool ok = false;
        const int number = value.toInt(&ok);
        if (!value.isValid() || !ok)
            return def.toInt();
        if (s.contains("min") || s.contains("max"))
            return std::clamp(number, s.value("min").toInt(INT_MIN), s.value("max").toInt(INT_MAX));
        const QVariantList choices = options(key);
        if (!choices.isEmpty() && !choices.contains(number))
            return def.toInt();
        return number;
    }
    return value.isValid() ? value : def.toVariant();
}

bool Policy::isShown(const QString &key, const QString &platform) const {
    return isVisible(key) || setting(key).value("visibleOn").toArray().contains(platform);
}

// A list, or the dotted path of one elsewhere in the policy ("ramCache.stepsMiB").
static QVariantList listAt(const QJsonObject &root, const QJsonValue &value) {
    QJsonValue found = value;
    if (value.isString()) {
        found = root;
        for (const QString &part : value.toString().split('.'))
            found = found.toObject().value(part);
    }
    return found.toArray().toVariantList();
}

// "trackerDns" -> "Tracker dns": a readable name for something the policy gives no title.
static QString titleFromId(const QString &id) {
    QString title;
    for (const QChar c : id) {
        if (c.isUpper() && !title.isEmpty())
            title += ' ';
        title += title.isEmpty() ? c.toUpper() : c.toLower();
    }
    return title;
}

QVariantMap Policy::catalogRow(const QString &key) const {
    const QJsonObject s = setting(key);
    const QJsonValue def = s.value("default");
    const QVariantList options = this->options(key), steps = listAt(m_root, s.value("steps"));
    const bool canSlide = def.isDouble() && (!steps.isEmpty() || (s.contains("min") && s.contains("max")));

    QString kind = s.value("kind").toString();
    const bool drawable = (kind == "switch" && def.isBool()) || (kind == "choice" && !options.isEmpty()) ||
                          (kind == "slider" && canSlide);
    if (!drawable)
        kind = !options.isEmpty() ? "choice" : def.isBool() ? "switch" : canSlide ? "slider" : "";
    if (kind.isEmpty())
        return {};

    const QString title = s.value("title").toString(s.value("label").toString());
    const QString category = s.value("category").toString("other");
    return {{"key", key},
            {"category", category},
            {"card", s.value("card").toString()},
            {"order", s.value("order").toInt(1000)},
            {"kind", kind},
            {"title", title.isEmpty() ? titleFromId(key) : title},
            {"summary", s.value("summary").toString()},
            {"optionSummaries", s.value("optionSummaries").toArray().toVariantList()},
            {"options", options},
            {"optionLabels", s.value("optionLabels").toArray().toVariantList()},
            {"unit", s.value("unit").toString()},
            {"min", s.value("min").toInt()},
            {"max", s.value("max").toInt()},
            {"step", std::max(1, s.value("step").toInt(1))},
            {"steps", steps},
            {"showWhen", s.value("showWhen").toString()}};
}

QVariantList Policy::categories(const QVariantList &rows) const {
    QList<QPair<int, QVariantMap>> pages;
    QStringList known;
    const QJsonObject all = m_root.value("categories").toObject();
    for (auto it = all.begin(); it != all.end(); ++it) {
        if (it.key().startsWith('_') || !it.value().isObject())
            continue;
        const QJsonObject c = it.value().toObject();
        known << it.key();
        pages.append({c.value("order").toInt(1000),
                      {{"id", it.key()},
                       {"title", c.value("title").toString(titleFromId(it.key()))},
                       {"summary", c.value("summary").toString()},
                       {"section", c.value("section").toString("System")}}});
    }
    for (const QVariant &row : rows) {
        const QString id = row.toMap().value("category").toString();
        if (known.contains(id))
            continue;
        known << id;
        pages.append({INT_MAX, {{"id", id}, {"title", titleFromId(id)}, {"summary", QString()}, {"section", "System"}}});
    }
    std::stable_sort(pages.begin(), pages.end(), [](const auto &a, const auto &b) { return a.first < b.first; });
    QVariantList out;
    for (const auto &page : std::as_const(pages))
        out << page.second;
    return out;
}

Policy::EngineBinding Policy::engineBinding(const QString &key) const {
    const QJsonObject e = setting(key).value("engine").toObject();
    EngineBinding binding;
    binding.route = e.value("route").toString();
    if (!binding.route.isEmpty() && !binding.route.startsWith('/'))
        binding.route.prepend('/');
    binding.field = e.value("field").toString();
    binding.multiply = e.value("multiply").toInteger(1);
    for (const QJsonValue &name : e.value("requests").toArray())
        binding.requests << name.toString();
    return binding;
}

QList<int> Policy::ramCacheStepsMiB() const {
    QList<int> steps;
    for (const QJsonValue &v : m_root.value("ramCache").toObject().value("stepsMiB").toArray())
        steps << v.toInt();
    return steps;
}

Policy::RamRule Policy::ramRule() const {
    RamRule rule;
    const QJsonObject a = m_root.value("ramCache").toObject().value("auto").toObject();
    if (a.isEmpty())
        return rule;
    rule.reserveTotalDivisor = std::max<qint64>(1, a.value("reserveTotalDivisor").toInteger(10));
    rule.budgetTotalDivisor = std::max<qint64>(1, a.value("budgetTotalDivisor").toInteger(16));
    rule.budgetAvailableDivisor = std::max<qint64>(1, a.value("budgetAvailableDivisor").toInteger(4));
    rule.minMiB = a.value("minMiB").toInt(64);
    QList<int> steps;
    for (const QJsonValue &v : a.value("autoStepsMiB").toArray())
        steps << v.toInt();
    if (!steps.isEmpty())
        rule.autoStepsMiB = steps;
    return rule;
}

int autoRamCacheMiB(qint64 totalBytes, qint64 availableBytes, int activeTransfers, const Policy::RamRule &rule) {
    // Android also reserves its low-memory threshold and treats low-RAM devices as
    // minimum; Linux has neither, so the reserve is a share of total memory.
    if (totalBytes <= 0)
        return rule.minMiB;
    const qint64 reserve = totalBytes / rule.reserveTotalDivisor;
    const qint64 available = std::max<qint64>(0, std::max<qint64>(0, availableBytes) - reserve);
    const qint64 budget = std::min(totalBytes / rule.budgetTotalDivisor, available / rule.budgetAvailableDivisor);
    const qint64 perTransferMiB = budget / std::max(1, activeTransfers) / (1024 * 1024);
    for (int step : rule.autoStepsMiB)
        if (step <= perTransferMiB)
            return step;
    return rule.minMiB;
}
