#include "player.h"
#include "store.h"
#include "async.h"

#include <QRandomGenerator>
#include <QUrl>
#include <utility>

QVariantMap QueueItem::toMap() const {
    return {{"id", id}, {"path", path}, {"title", title}, {"artist", artist}, {"album", album}, {"context", context},
            {"temp", temp}, {"artUrl", artUrl}, {"art", ArtProvider::idFor(path, artist, title)}};
}

Player::Player(QObject* parent) : QObject(parent) {
    player_.setAudioOutput(&audio_);
    connect(&player_, &QMediaPlayer::playbackStateChanged, this, &Player::playingChanged);
    connect(&player_, &QMediaPlayer::positionChanged, this, [this](qint64 p) { lastPos_ = p; emit positionChanged(); });
    connect(&player_, &QMediaPlayer::durationChanged, this, &Player::durationChanged);
    connect(&player_, &QMediaPlayer::mediaStatusChanged, this, &Player::onStatus);
    connect(&player_, &QMediaPlayer::errorOccurred, this, [this](QMediaPlayer::Error, const QString& err) {
        const QString what = hasMedia() ? "“" + items_[index_].title + "”" : QString("this song");
        const bool more = index_ + 1 < count();
        emit message("Couldn't play " + what + " (" + err + ")." + (more ? " Skipping." : ""));
        if (more) { load(index_ + 1, true, Failed); return; }
        ended_ = true;                   // whatever is added next can carry on
        emit playingChanged();
    });
}

QVariantList Player::queueList() const {
    QVariantList l;
    for (int i = 0; i < items_.size(); ++i) { auto m = items_[i].toMap(); m["index"] = i; l << m; }
    return l;
}

void Player::open(const QString& path) {
    const QUrl url = QUrl::fromLocalFile(path);
    if (player_.source() == url) close();     // Qt ignores the same file twice (queued twice, or trying again)
    player_.setSource(url);
}

void Player::close() { player_.stop(); player_.setSource(QUrl()); }

void Player::suspend() {
    if (!hasMedia() || suspended_) return;
    resumePlaying_ = playing();
    const qint64 at = player_.position();
    close();
    suspended_ = true;
    resumeAt_ = at;
}

void Player::resume() {
    if (!suspended_) return;             // (another song was started meanwhile)
    suspended_ = false;
    if (hasMedia()) player_.setSource(QUrl::fromLocalFile(items_[index_].path));   // → onStatus carries on
}

void Player::load(int i, bool play, int reason) {
    if (i < 0 || i >= items_.size()) return;
    suspended_ = false;
    resumeAt_ = -1;
    const QString prevId = currentId();
    const int prevIndex = index_;
    const qint64 prevPos = lastPos_;
    index_ = i;
    ended_ = false;
    open(items_[i].path);
    lastPos_ = 0;
    if (play) player_.play();
    emit currentChanged();
    updateCover();
    emit transitioned(prevId, items_[i].id, reason, prevPos, prevIndex, i);
}

void Player::updateCover() {
    if (!hasMedia()) return;
    const QueueItem it = items_[index_];
    const int token = ++coverToken_;
    runAsync(this, [it] {
        QImage img = ArtStore::load(it.path, it.artist, it.title);
        return ArtStore::color(img);
    }, [this, token](const QColor& c) {
        if (token != coverToken_) return;
        coverColor_ = c;
        emit coverColorChanged();
    });
}

void Player::onStatus(QMediaPlayer::MediaStatus s) {
    if (s == QMediaPlayer::LoadedMedia && resumeAt_ >= 0 && !suspended_) {   // moved file: same spot as before
        player_.setPosition(std::exchange(resumeAt_, -1));
        if (resumePlaying_) player_.play();
        return;
    }
    if (s != QMediaPlayer::EndOfMedia) return;
    if (repeat_ == 2) { player_.setPosition(0); player_.play(); return; }
    if (index_ + 1 < count()) { load(index_ + 1, true, Auto); return; }
    if (repeat_ == 1 && count() > 0) { load(0, true, Auto); return; }
    ended_ = true;                       // the radio may add a song and carry on
    emit playingChanged();
}

void Player::setQueue(const QList<QueueItem>& items, int index, bool shuffle) {
    items_ = items;
    originalOrder_.clear();
    for (const auto& i : items_) originalOrder_ << i.id;
    shuffle_ = false;
    if (shuffle && items_.size() > 1) {
        std::swap(items_[0], items_[std::clamp(index, 0, int(items_.size()) - 1)]);
        for (int i = int(items_.size()) - 1; i > 1; --i) std::swap(items_[i], items_[1 + QRandomGenerator::global()->bounded(i)]);
        index = 0;
        shuffle_ = true;
    }
    emit queueChanged();
    emit modeChanged();
    load(std::clamp(index, 0, int(items_.size()) - 1), true, Replaced);
}

void Player::insert(int pos, const QueueItem& item) {
    pos = std::clamp(pos, 0, count());
    items_.insert(pos, item);
    originalOrder_ << item.id;
    if (pos <= index_) ++index_;
    emit queueChanged();
    if (index_ < 0) { load(pos, true, Replaced); return; }
    if (ended_ && pos == index_ + 1) load(pos, true, Auto);   // we ran dry: carry on now
}

void Player::replaceItem(int i, const QueueItem& item) {
    if (i < 0 || i >= count()) return;
    const int o = int(originalOrder_.indexOf(items_[i].id));
    if (o >= 0) originalOrder_[o] = item.id;
    items_[i] = item;                    // (the playing song: suspend() before, resume() after)
    emit queueChanged();
    if (i == index_) emit currentChanged();
}

void Player::removeIds(const QSet<QString>& ids) {
    for (int i = count() - 1; i >= 0; --i) if (ids.contains(items_[i].id) && i != index_) removeAt(i);
}

void Player::togglePlay() {
    if (!hasMedia()) return;
    if (playing()) { player_.pause(); return; }
    if (ended_) { load(index_ + 1 < count() ? index_ + 1 : 0, true, User); return; }
    player_.play();
}

void Player::next() {
    if (index_ + 1 < count()) load(index_ + 1, true, User);
    else if (repeat_ == 1 && count() > 0) load(0, true, User);
    else emit nothingNext();
}

void Player::previous() {
    emit wentBack();
    if (player_.position() > 3000 || index_ <= 0) { player_.setPosition(0); if (!playing()) player_.play(); return; }
    load(index_ - 1, true, User);
}

void Player::playAt(int i) { if (i >= 0 && i < count()) load(i, true, User); }

void Player::moveItem(int from, int to) {
    if (from == to || from < 0 || to < 0 || from >= count() || to >= count()) return;
    items_.move(from, to);
    // follow the playing song by place, not by id: the same song can be in the queue twice
    if (index_ == from) index_ = to;
    else if (from < index_ && to >= index_) --index_;
    else if (from > index_ && to <= index_) ++index_;
    emit queueChanged();
    emit currentChanged();
}

void Player::removeAt(int i) {
    if (i < 0 || i >= count()) return;
    if (i == index_) {
        if (count() == 1) { close(); items_.clear(); index_ = -1; emit queueChanged(); emit currentChanged(); return; }
        items_.removeAt(i);
        load(std::min(i, count() - 1), playing(), User);
        emit queueChanged();
        return;
    }
    items_.removeAt(i);
    if (i < index_) --index_;
    emit queueChanged();
    emit currentChanged();
}

void Player::cycleRepeat() { repeat_ = (repeat_ + 1) % 3; emit modeChanged(); }

void Player::setShuffle(bool on) {
    if (on == shuffle_) return;
    shuffle_ = on;
    if (on) {   // shuffle what's coming up
        for (int i = count() - 1; i > index_ + 1; --i) std::swap(items_[i], items_[index_ + 1 + QRandomGenerator::global()->bounded(i - index_)]);
    } else {    // back to the original order for what's coming up
        QList<QueueItem> upcoming = items_.mid(index_ + 1);
        std::stable_sort(upcoming.begin(), upcoming.end(), [this](const QueueItem& a, const QueueItem& b) {
            return originalOrder_.indexOf(a.id) < originalOrder_.indexOf(b.id);
        });
        for (int i = 0; i < upcoming.size(); ++i) items_[index_ + 1 + i] = upcoming[i];
    }
    emit modeChanged();
    emit queueChanged();
}

void Player::setVolume(double v) { audio_.setVolume(float(std::clamp(v, 0.0, 1.0))); emit volumeChanged(); }
