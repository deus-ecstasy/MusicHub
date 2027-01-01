import QtQuick
import QtQuick.Controls
import QtQuick.Layouts

// The player along the bottom: song + "playing from", ☆ and Quick download, controls, seek, volume.
Rectangle {
    id: bar
    implicitHeight: 92
    readonly property var cur: player.current
    // a song on its way: the one you tapped, or the next one if you skipped before it was ready
    readonly property bool skipping: !!radio.state.skipping
    readonly property var loading: radio.state.loading || (skipping ? (radio.state.fetching || { title: "Next song" }) : null)
    readonly property var item: cur.id ? radio.items[cur.id] : undefined
    readonly property string libPath: { app.favorites; radio.items; app.tracks; return cur.id ? app.libraryPathFor(cur.id) : "" }
    readonly property bool fav: libPath !== "" && !!app.favorites[libPath]
    function mix(a, b, t) { return Qt.rgba(a.r + (b.r - a.r) * t, a.g + (b.g - a.g) * t, a.b + (b.b - a.b) * t, 1) }
    color: player.hasMedia && !loading ? mix(Theme.bar, player.coverColor, Theme.dark ? 0.5 : 0.25) : Theme.bar
    Behavior on color { ColorAnimation { duration: 600 } }

    // progress along the top edge while that song downloads
    Rectangle { visible: !!bar.loading; anchors.top: parent.top; height: 2; color: Theme.neon
                width: parent.width * (bar.skipping ? radio.state.fetchProgress : radio.state.progress) }

    RowLayout {
        anchors.fill: parent
        anchors.leftMargin: 14; anchors.rightMargin: 18
        spacing: 16

        // ------------------------------------------------------------------ left: the song
        RowLayout {
            Layout.preferredWidth: 360
            Layout.maximumWidth: 360
            spacing: 12
            visible: player.hasMedia || !!bar.loading
            Cover {
                width: 60; height: 60; radius: 8
                source: bar.loading ? (bar.loading.thumbUrl || bar.loading.artworkUrl || "")
                                    : (bar.cur.art ? "image://art/" + bar.cur.art : "")
                MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; enabled: !bar.loading
                            onClicked: Theme.nowPlaying = !Theme.nowPlaying }
            }
            ColumnLayout {
                Layout.fillWidth: true
                spacing: 1
                MarqueeText {   // where it's playing from, e.g. "Library › Hip-Hop › Underground"
                    Layout.fillWidth: true
                    visible: text !== ""
                    text: bar.skipping ? "Skipping to" : bar.loading ? "" : (bar.cur.context || (radio.state.active ? "Radio" : ""))
                    color: Theme.neon; font.pixelSize: 11; font.weight: Font.DemiBold
                }
                MarqueeText {
                    Layout.fillWidth: true
                    text: bar.loading ? bar.loading.title : (bar.cur.title || "")
                    font.pixelSize: 15; font.bold: true
                }
                MarqueeText {
                    Layout.fillWidth: true
                    text: bar.skipping ? (radio.state.fetchStatus || (radio.state.fetching ? "Getting it ready…" : "Picking the next song…"))
                        : bar.loading ? (radio.state.status || "Getting your song…") : (bar.cur.artist || "")
                    color: Theme.muted; font.pixelSize: 12
                    MouseArea { anchors.fill: parent; enabled: !bar.loading && !!bar.cur.artist; cursorShape: Qt.PointingHandCursor
                                onClicked: Theme.openArtist(bar.cur.artist) }
                }
            }
            BusyIndicator { visible: !!bar.loading; running: visible; width: 28; height: 28 }
            IconButton { visible: !!bar.loading; icon: "close"; size: 34; tip: bar.skipping ? "Stay on this song" : "Cancel"
                         onClicked: bar.skipping ? radio.cancelSkip() : radio.stop() }
            IconButton {   // ☆ Favorite (a temp song is kept first)
                visible: !bar.loading && (bar.libPath !== "" || !!(bar.item && bar.item.temp))
                icon: bar.fav ? "star" : "starOutline"; color: bar.fav ? Theme.neon : Theme.muted
                size: 36; tip: bar.fav ? "Remove from Favorites" : "Add to Favorites"
                onClicked: app.toggleFavorite(bar.cur.id)
            }
            IconButton {   // Quick download: click = keep with your defaults; hold/right-click = options
                visible: !bar.loading && !!bar.item && bar.item.temp
                icon: bar.item && bar.item.kept ? "check" : "download"
                color: bar.item && bar.item.kept ? Theme.success : Theme.neon
                busy: !!app.keeping[bar.cur.id]
                size: 36
                tip: bar.item && bar.item.kept ? "Saved to your library" : "Quick download (right-click for options)"
                onClicked: if (bar.item && !bar.item.kept) app.quickDownload(bar.cur.id)
                onHeld: Theme.songMenu(bar.item.track, bar.cur.id)
            }
        }
        Item { Layout.preferredWidth: 360; visible: !player.hasMedia && !bar.loading
            Text { anchors.verticalCenter: parent.verticalCenter; text: "Nothing playing"; color: Theme.muted; font.pixelSize: 14 } }

        // ------------------------------------------------------------------ middle: controls + seek
        ColumnLayout {
            Layout.fillWidth: true
            spacing: 2
            RowLayout {
                Layout.alignment: Qt.AlignHCenter
                spacing: 10
                IconButton { icon: "shuffle"; size: 36; color: player.shuffle ? Theme.neon : Theme.muted; tip: "Shuffle"
                             onClicked: player.setShuffle(!player.shuffle) }
                IconButton { icon: "prev"; size: 40; tip: "Previous (Ctrl+←)"; onClicked: player.previous() }
                IconButton { icon: player.playing ? "pause" : "play"; size: 46; filled: true; fillColor: Theme.dark ? "white" : Theme.text
                             color: Theme.dark ? "black" : "white"; tip: "Play/pause (Space)"; onClicked: player.togglePlay() }
                IconButton { icon: "next"; size: 40; busy: bar.skipping; onClicked: player.next()
                             tip: bar.skipping ? "Plays as soon as it's downloaded" : "Next (Ctrl+→)" }
                IconButton { icon: player.repeat === 2 ? "repeatOne" : "repeat"; size: 36
                             color: player.repeat ? Theme.neon : Theme.muted; tip: ["Repeat off", "Repeat all", "Repeat one"][player.repeat]
                             onClicked: player.cycleRepeat() }
            }
            RowLayout {
                Layout.fillWidth: true
                Layout.maximumWidth: 620
                Layout.alignment: Qt.AlignHCenter
                spacing: 8
                Text { text: Theme.fmt(seek.pressed ? seek.value : player.position); color: Theme.muted; font.pixelSize: 11; Layout.preferredWidth: 36; horizontalAlignment: Text.AlignRight }
                Slider {
                    id: seek
                    Layout.fillWidth: true
                    from: 0; to: Math.max(1, player.duration)
                    value: pressed ? value : player.position
                    onMoved: {}
                    onPressedChanged: if (!pressed) player.seek(value)
                }
                Text { text: Theme.fmt(player.duration); color: Theme.muted; font.pixelSize: 11; Layout.preferredWidth: 36 }
            }
        }

        // ------------------------------------------------------------------ right: lyrics, queue, volume
        RowLayout {
            Layout.preferredWidth: 300
            spacing: 6
            Item { Layout.fillWidth: true }
            IconButton { icon: "lyrics"; size: 36; color: Theme.nowPlaying ? Theme.neon : Theme.muted; tip: "Now playing + lyrics"
                         onClicked: Theme.nowPlaying = !Theme.nowPlaying }
            IconButton { icon: "queue"; size: 36; tip: "Queue"
                         color: Theme.overlays.length && Theme.overlays[Theme.overlays.length - 1].kind === "queue" ? Theme.neon : Theme.muted
                         onClicked: (Theme.overlays.length && Theme.overlays[Theme.overlays.length - 1].kind === "queue") ? Theme.closeOverlay() : Theme.openQueue() }
            IconButton {
                property real before: 0.7
                icon: player.volume === 0 ? "mute" : "volume"; size: 36; color: Theme.muted; tip: "Mute"
                onClicked: { if (player.volume > 0) { before = player.volume; player.volume = 0 } else player.volume = before }
            }
            Slider {
                Layout.preferredWidth: 110
                from: 0; to: 1
                value: player.volume
                onMoved: player.volume = value
            }
            Text { text: Math.round(player.volume * 100) + "%"; color: Theme.text; font.pixelSize: 12; font.bold: true
                   Layout.preferredWidth: 38; horizontalAlignment: Text.AlignRight }   // volume with a number
        }
    }
}
