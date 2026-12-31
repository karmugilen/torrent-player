#pragma once

#include <QJsonObject>
#include <QNetworkAccessManager>
#include <QObject>
#include <QProcess>
#include <QStringList>
#include <QTimer>
#include <functional>

// Runs the Rust torrent engine (engine-host, from the Android app's engine-rs)
// as a child process and talks to its localhost HTTP control API.
class Engine : public QObject {
    Q_OBJECT
    Q_PROPERTY(bool ready READ ready NOTIFY stateChanged)
    Q_PROPERTY(QString error READ error NOTIFY stateChanged)
    Q_PROPERTY(QString dataDirectory READ dataDirectory CONSTANT)

public:
    // reply: JSON body (or {"error": ...}), HTTP status (0 when unreachable).
    using Reply = std::function<void(const QJsonObject &body, int status)>;

    explicit Engine(const QString &dataDirectory, QObject *parent = nullptr);
    ~Engine() override;

    bool ready() const { return m_port > 0; }
    QString error() const { return m_error; }
    QString dataDirectory() const { return m_dataDirectory; }
    int port() const { return m_port; }

    // Counts engine starts: a reply sent to an earlier engine (one that has since stopped or
    // restarted) carries an older epoch, so its callers can ignore it.
    int epoch() const { return m_epoch; }
    // True while an automatic restart is scheduled after an unexpected exit.
    bool recovering() const { return m_restartTimer.isActive(); }
    // The engine-host pid while it is running; 0 otherwise (for tests and diagnostics).
    qint64 processId() const { return m_process.processId(); }

    static QString findBinary();
    void start();
    // Asks the engine to stop and waits briefly, so part files are closed cleanly. The
    // torrents named by the close-on-stop list are removed (files kept) first: that is
    // what makes the engine write their checkpoints, so the next start resumes them
    // instead of downloading again.
    void stop();
    // Starts it again now (the error banner's button); also clears the crash count.
    Q_INVOKABLE void restart();
    // The engine ids whose progress must be saved before the engine stops.
    void setCloseOnStop(std::function<QStringList()> ids) { m_closeOnStop = std::move(ids); }

    // After an unexpected exit the engine starts again on its own: 1 s, 3 s, then 10 s
    // after the 1st, 2nd and 3rd exit in a row; -1 (stay stopped, show the error) after
    // that. A run of a minute or more resets the count. Pure, for tests.
    static int restartDelayMs(int exitsInARow);

    void get(const QString &path, Reply reply = {}, int timeoutMs = 0);
    void post(const QString &path, const QJsonObject &body, Reply reply = {}, int timeoutMs = 0);

signals:
    void stateChanged();
    // Emitted every time the engine (re)starts, so the library can re-add its torrents.
    void started();

private:
    void request(const QByteArray &method, const QString &path, const QByteArray &body, Reply reply, int timeoutMs);
    void fail(const QString &message);
    void exited(const QString &message);
    void closeTorrents(const QString &base, const QStringList &ids);

    QString m_dataDirectory;
    QProcess m_process;
    QNetworkAccessManager m_network;
    QByteArray m_output;  // until the port is known
    QByteArray m_tail;    // the last lines, for the message when it stops
    QString m_error;
    int m_port = 0;
    int m_epoch = 0;
    bool m_stopping = false;
    int m_exitsInARow = 0;
    qint64 m_startedAt = 0;
    QTimer m_restartTimer;
    std::function<QStringList()> m_closeOnStop;
};
