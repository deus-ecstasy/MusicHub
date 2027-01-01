// The play queue around Qt's QMediaPlayer: next/previous, shuffle, repeat, reordering.
#pragma once

#include "core.h"

#include <QAudioOutput>
#include <QColor>
#include <QMediaPlayer>
#include <QObject>
#include <QVariantMap>

struct QueueItem {
    QString id;          // unique in the queue (the file path)
    QString path;
    QString title, artist, album;
    QString context;     // where it's playing from, e.g. "Library › Hip-Hop › Underground"
    bool temp = false;   // in the temp folder (not kept yet)
    QString artUrl;      // catalogue cover (temp songs)
    QVariantMap toMap() const;
};

class Player : public QObject {
    Q_OBJECT
    Q_PROPERTY(bool hasMedia READ hasMedia NOTIFY currentChanged)
    Q_PROPERTY(QVariantMap current READ current NOTIFY currentChanged)
    Q_PROPERTY(int currentIndex READ currentIndex NOTIFY currentChanged)
    Q_PROPERTY(bool playing READ playing NOTIFY playingChanged)
    Q_PROPERTY(qint64 position READ position NOTIFY positionChanged)
    Q_PROPERTY(qint64 duration READ duration NOTIFY durationChanged)
    Q_PROPERTY(double volume READ volume WRITE setVolume NOTIFY volumeChanged)
    Q_PROPERTY(bool shuffle READ shuffle WRITE setShuffle NOTIFY modeChanged)
    Q_PROPERTY(int repeat READ repeat NOTIFY modeChanged)            // 0 off, 1 all, 2 one
    Q_PROPERTY(QVariantList queue READ queueList NOTIFY queueChanged)
    Q_PROPERTY(QColor coverColor READ coverColor NOTIFY coverColorChanged)
public:
    enum Reason { Auto = 0, User = 1, Replaced = 2, Failed = 3 };   // Failed: the last one couldn't be played
    explicit Player(QObject* parent = nullptr);

    bool hasMedia() const { return index_ >= 0 && index_ < items_.size(); }
    QVariantMap current() const { return hasMedia() ? items_[index_].toMap() : QVariantMap{}; }
    int currentIndex() const { return index_; }
    bool playing() const { return player_.playbackState() == QMediaPlayer::PlayingState; }
    qint64 position() const { return player_.position(); }
    qint64 duration() const { return player_.duration(); }
    double volume() const { return audio_.volume(); }
    bool shuffle() const { return shuffle_; }
    int repeat() const { return repeat_; }
    QVariantList queueList() const;
    QColor coverColor() const { return coverColor_; }

    int count() const { return int(items_.size()); }
    const QueueItem& at(int i) const { return items_[i]; }
    QString currentId() const { return hasMedia() ? items_[index_].id : QString(); }
    bool ended() const { return ended_; }
    bool paused() const { return player_.playbackState() == QMediaPlayer::PausedState; }
    /** Skip to song [i], playing it or leaving it paused. */
    void jump(int i, bool play) { load(i, play, User); }

    void setQueue(const QList<QueueItem>& items, int index, bool shuffle);
    void insert(int pos, const QueueItem& item);
    void append(const QueueItem& item) { insert(count(), item); }
    void replaceItem(int i, const QueueItem& item);
    void removeIds(const QSet<QString>& ids);
    /** The playing file is about to be moved: close it, then carry on from the same spot. */
    void suspend();
    void resume();

    Q_INVOKABLE void togglePlay();
    Q_INVOKABLE void pause() { player_.pause(); }
    Q_INVOKABLE void next();
    Q_INVOKABLE void previous();
    Q_INVOKABLE void seek(qint64 ms) { player_.setPosition(ms); }
    Q_INVOKABLE void playAt(int i);
    Q_INVOKABLE void moveItem(int from, int to);
    Q_INVOKABLE void removeAt(int i);
    Q_INVOKABLE void cycleRepeat();
    Q_INVOKABLE void setShuffle(bool on);
    Q_INVOKABLE void setVolume(double v);

signals:
    void currentChanged();
    void playingChanged();
    void positionChanged();
    void durationChanged();
    void volumeChanged();
    void modeChanged();
    void queueChanged();
    void coverColorChanged();
    /** The current song changed: radio learns from how the previous one ended. */
    void transitioned(const QString& prevId, const QString& newId, int reason, qint64 prevPositionMs, int prevIndex, int newIndex);
    void message(const QString& text);
    void nothingNext();      // skip was pressed on the last song (the radio may still be getting the next one)
    void wentBack();

private:
    void load(int i, bool play, int reason);
    void open(const QString& path);
    void close();
    void onStatus(QMediaPlayer::MediaStatus s);
    void updateCover();

    QMediaPlayer player_;
    QAudioOutput audio_;
    QList<QueueItem> items_;
    QStringList originalOrder_;   // to undo shuffle
    int index_ = -1;
    bool shuffle_ = false, ended_ = false;
    int repeat_ = 0;
    qint64 lastPos_ = 0;
    bool suspended_ = false, resumePlaying_ = false;
    qint64 resumeAt_ = -1;        // where to carry on once the file is open again
    QColor coverColor_{"#2E1F66"};
    int coverToken_ = 0;
};
