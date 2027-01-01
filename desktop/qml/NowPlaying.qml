import QtQuick
import QtQuick.Controls
import QtQuick.Layouts

// Full "Now playing" view: big cover tinted background, star / Quick download, and synced lyrics.
Rectangle {
    id: np
    readonly property var cur: player.current
    readonly property var item: cur.id ? radio.items[cur.id] : undefined
    readonly property string libPath: { app.favorites; radio.items; app.tracks; return cur.id ? app.libraryPathFor(cur.id) : "" }
    readonly property bool fav: libPath !== "" && !!app.favorites[libPath]
    property var lyrics: null
    readonly property string songKey: app.songKey(cur.artist || "", cur.title || "")

    gradient: Gradient {
        GradientStop { position: 0; color: player.coverColor }
        GradientStop { position: 0.75; color: Theme.bg }
    }

    // The song's length picks the lyrics with the right timings, and it's only known once the file is open
    property string lyricsAsked: ""
    function wantLyrics(anyLength) {
        if (!visible || !cur.title || lyrics || lyricsAsked === songKey) return
        if (player.duration <= 0 && !anyLength) { noLength.restart(); return }
        lyricsAsked = songKey
        app.loadLyrics(cur.artist, cur.title, player.duration / 1000)
    }
    onSongKeyChanged: { lyrics = null; lyricsAsked = ""; wantLyrics() }
    onVisibleChanged: { if (!lyrics) lyricsAsked = ""; wantLyrics() }
    Timer { id: noLength; interval: 4000; onTriggered: np.wantLyrics(true) }
    Connections { target: player; function onDurationChanged() { np.wantLyrics() } }
    Connections { target: app; function onLyricsLoaded(key, l) { if (key === np.songKey) np.lyrics = l } }
    MouseArea { anchors.fill: parent }   // don't click through to the page underneath

    IconButton { anchors.left: parent.left; anchors.top: parent.top; anchors.margins: 16; icon: "chevronDown"; size: 40
                 tip: "Close (Esc)"; onClicked: Theme.nowPlaying = false }

    RowLayout {
        anchors.fill: parent
        anchors.margins: 40
        anchors.topMargin: 56
        spacing: 48

        // ------------------------------------------------------------------ song
        ColumnLayout {
            Layout.preferredWidth: Math.min(420, np.width * 0.42)
            Layout.maximumWidth: Layout.preferredWidth
            Layout.fillWidth: false
            Layout.alignment: Qt.AlignTop
            spacing: 10
            Text { visible: !!np.cur.context; text: "PLAYING FROM"; color: Theme.muted; font.pixelSize: 11; font.bold: true; font.letterSpacing: 1 }
            MarqueeText { Layout.fillWidth: true; visible: !!np.cur.context; text: np.cur.context || ""; font.pixelSize: 14; font.bold: true }
            Cover {
                Layout.preferredWidth: Math.min(420, np.width * 0.42); Layout.preferredHeight: Layout.preferredWidth
                Layout.topMargin: 8
                radius: 16
                source: np.cur.art ? "image://art/" + np.cur.art : ""
            }
            RowLayout {
                Layout.fillWidth: true; Layout.topMargin: 10
                ColumnLayout {
                    Layout.fillWidth: true; spacing: 2
                    MarqueeText { Layout.fillWidth: true; text: np.cur.title || "Nothing playing"; font.pixelSize: 30; font.bold: true }
                    MarqueeText {
                        Layout.fillWidth: true; text: np.cur.artist || ""; color: Theme.muted; font.pixelSize: 17
                        MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; onClicked: Theme.openArtist(np.cur.artist) }
                    }
                }
                IconButton {
                    visible: np.libPath !== "" || !!(np.item && np.item.temp)
                    icon: np.fav ? "star" : "starOutline"; color: np.fav ? Theme.neon : Theme.muted; size: 46
                    tip: np.fav ? "Remove from Favorites" : "Add to Favorites"; onClicked: app.toggleFavorite(np.cur.id)
                }
            }
            RowLayout {
                visible: !!np.item && np.item.temp
                spacing: 12
                Pill {
                    primary: !(np.item && np.item.kept)
                    fill: Theme.neon
                    icon: np.item && np.item.kept ? "check" : "download"
                    text: app.keeping[np.cur.id] ? "Saving…" : (np.item && np.item.kept ? "Saved to your library" : "Quick download")
                    onClicked: if (np.item && !np.item.kept) app.quickDownload(np.cur.id)
                    onHeld: Theme.songMenu(np.item.track, np.cur.id)
                }
                Text { text: "Right-click for format, quality and folder"; color: Theme.muted; font.pixelSize: 12 }
            }
            Text {
                readonly property var coming: radio.state.fetching
                readonly property string comingName: coming ? (coming.artist ? coming.artist + " - " : "") + coming.title : ""
                visible: radio.state.active || !!radio.state.skipping
                text: radio.state.skipping ? "Skipping to " + (comingName || "the next song") + "  ·  " + (radio.state.fetchStatus || "Getting it ready…")
                    : radio.state.upNext ? "Up next: " + radio.state.upNext
                    : comingName ? "Up next: " + comingName + "  (downloading…)"
                    : radio.state.preparingNext ? "Picking the next song…" : radio.state.status || ""
                color: Theme.muted; font.pixelSize: 13; elide: Text.ElideRight; Layout.fillWidth: true
            }
        }

        // ------------------------------------------------------------------ lyrics
        Rectangle {
            Layout.fillWidth: true
            Layout.fillHeight: true
            radius: 18
            color: Theme.dark ? "#14FFFFFF" : "#0D000000"
            ColumnLayout {
                anchors.fill: parent; anchors.margins: 22
                spacing: 8
                Text { text: "Lyrics"; color: Theme.text; font.pixelSize: 18; font.bold: true }
                Item {
                    Layout.fillWidth: true; Layout.fillHeight: true
                    BusyIndicator { anchors.centerIn: parent; running: !np.lyrics && !!np.cur.title; visible: running }
                    Text {
                        anchors.centerIn: parent
                        visible: !!np.lyrics && np.lyrics.empty
                        text: "No lyrics found for this song."; color: Theme.muted; font.pixelSize: 15
                    }
                    ListView {
                        id: lines
                        anchors.fill: parent
                        clip: true
                        visible: !!np.lyrics && np.lyrics.synced.length > 0
                        model: np.lyrics ? np.lyrics.synced : []
                        readonly property int now: {
                            const l = np.lyrics ? np.lyrics.synced : []
                            const pos = player.position + 300
                            let lo = 0, hi = l.length - 1, ans = -1
                            while (lo <= hi) { const mid = (lo + hi) >> 1; if (l[mid].t <= pos) { ans = mid; lo = mid + 1 } else hi = mid - 1 }
                            return ans
                        }
                        currentIndex: Math.max(0, now)
                        highlightRangeMode: ListView.ApplyRange
                        preferredHighlightBegin: height * 0.3
                        preferredHighlightEnd: height * 0.4
                        highlightMoveDuration: 450
                        delegate: Text {
                            required property var modelData
                            required property int index
                            width: lines.width
                            text: modelData.text || "♪"
                            wrapMode: Text.WordWrap
                            font.pixelSize: 24; font.bold: true
                            topPadding: 6; bottomPadding: 6
                            color: index === lines.now ? Theme.text : (index < lines.now ? Qt.rgba(Theme.text.r, Theme.text.g, Theme.text.b, 0.45) : Theme.muted)
                            Behavior on color { ColorAnimation { duration: 250 } }
                            MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; onClicked: player.seek(parent.modelData.t) }
                        }
                    }
                    Flickable {
                        anchors.fill: parent
                        visible: !!np.lyrics && np.lyrics.synced.length === 0 && !np.lyrics.empty
                        contentHeight: plain.implicitHeight; clip: true
                        Text { id: plain; width: parent.width; text: np.lyrics ? np.lyrics.plain : ""; color: Theme.muted
                               font.pixelSize: 17; lineHeight: 1.3; wrapMode: Text.WordWrap }
                    }
                }
                Text { text: "Lyrics from LRCLIB"; color: Theme.muted; font.pixelSize: 11 }
            }
        }
    }
}
