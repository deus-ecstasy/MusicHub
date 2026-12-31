import QtQuick
import QtQuick.Controls
import QtQuick.Layouts

// Search: type or paste a link; results list (an exact match shows first as the Top result).
// Click a song to play it right away; right-click / hold for the song menu (queue, ★, download options).
Item {
    id: page
    readonly property var s: app.search
    readonly property string from: "Search › “" + (s.query || "") + "”"

    ColumnLayout {
        anchors.fill: parent
        spacing: 8

        // ------------------------------------------------------------------ search box
        Rectangle {
            Layout.fillWidth: true; Layout.leftMargin: 28; Layout.rightMargin: 28; Layout.topMargin: 24
            implicitHeight: 52; radius: 26
            color: Theme.card
            border.width: field.activeFocus ? 2 : 0; border.color: Theme.accent
            RowLayout {
                anchors.fill: parent; anchors.leftMargin: 18; anchors.rightMargin: 8
                spacing: 10
                Icon { name: "search"; color: Theme.muted; size: 22 }
                TextField {
                    id: field
                    Layout.fillWidth: true
                    placeholderText: "Song, artist, or paste a link from YouTube, Spotify, SoundCloud…"
                    font.pixelSize: 16
                    color: Theme.text
                    background: Item {}
                    onAccepted: app.startSearch(text)
                    Component.onCompleted: forceActiveFocus()
                    // show a new search here, but leave what you're typing alone when its results come in
                    property string shownQuery: ""
                    Connections { target: app; function onSearchChanged() {
                        const q = app.search.query || ""
                        if (q !== field.shownQuery) { field.shownQuery = q; if (q) field.text = q }
                    } }
                }
                IconButton {
                    visible: field.text !== ""
                    icon: "close"; size: 36; color: Theme.muted; tip: "Clear"
                    onClicked: { field.text = ""; app.clearSearch(); field.forceActiveFocus() }
                }
                IconButton {
                    visible: field.text === ""
                    icon: "link"; size: 36; color: Theme.muted; tip: "Paste a link and search"
                    onClicked: { field.paste(); if (field.text.trim() !== "") app.startSearch(field.text) }
                }
                Pill { primary: true; text: "Search"; onClicked: app.startSearch(field.text) }
            }
        }

        // ------------------------------------------------------------------ states
        StackLayout {
            Layout.fillWidth: true; Layout.fillHeight: true
            currentIndex: ["welcome", "loading", "message", "results"].indexOf(page.s.state || "welcome")

            // welcome: recent searches + how it works
            ScrollView {
                contentWidth: availableWidth
                ColumnLayout {
                    width: parent.width
                    spacing: 6
                    RowLayout {
                        visible: app.searchHistory.length > 0
                        Layout.fillWidth: true; Layout.leftMargin: 32; Layout.rightMargin: 28; Layout.topMargin: 10
                        Text { text: "Recent searches"; color: Theme.text; font.pixelSize: 17; font.bold: true; Layout.fillWidth: true }
                        Pill { small: true; text: "Clear all"; onClicked: app.clearSearches() }
                    }
                    Repeater {
                        model: app.searchHistory.slice(0, 10)
                        delegate: Rectangle {
                            required property string modelData
                            Layout.fillWidth: true; Layout.leftMargin: 22; Layout.rightMargin: 22
                            height: 42; radius: 8
                            color: hMouse.containsMouse ? Theme.cardHover : "transparent"
                            RowLayout {
                                anchors.fill: parent; anchors.leftMargin: 12; anchors.rightMargin: 4; spacing: 14
                                Icon { name: "history"; color: Theme.muted; size: 20 }
                                Text { text: modelData; color: Theme.text; font.pixelSize: 15; elide: Text.ElideRight; Layout.fillWidth: true }
                                IconButton { icon: "close"; size: 32; color: Theme.muted; tip: "Remove"; onClicked: app.removeSearch(modelData) }
                            }
                            MouseArea { id: hMouse; anchors.fill: parent; z: -1; hoverEnabled: true; cursorShape: Qt.PointingHandCursor
                                        onClicked: app.startSearch(parent.modelData) }
                        }
                    }
                    Rectangle {
                        Layout.fillWidth: true; Layout.leftMargin: 28; Layout.rightMargin: 28; Layout.topMargin: 14
                        implicitHeight: how.implicitHeight + 40; radius: 18; color: Theme.card
                        ColumnLayout {
                            id: how
                            anchors.fill: parent; anchors.margins: 20; spacing: 10
                            Text { text: "How it works"; color: Theme.text; font.pixelSize: 20; font.bold: true }
                            Repeater {
                                model: ["Search by name, or paste a link from YouTube, Spotify, SoundCloud…",
                                        "Click a song and it starts playing – no extra steps.",
                                        "More songs in the same mood keep coming, picked from what you play and skip.",
                                        "Like one? Click Quick download (or ☆) in the player to keep it in your MusicHub folder.",
                                        "Right-click any song for Add to queue, ★ Favorite, Go to artist and download options."]
                                delegate: RowLayout {
                                    required property string modelData
                                    required property int index
                                    spacing: 12
                                    Rectangle { width: 24; height: 24; radius: 12; color: Theme.accent
                                                Text { anchors.centerIn: parent; text: index + 1; color: "white"; font.pixelSize: 12; font.bold: true } }
                                    Text { text: modelData; color: Theme.muted; font.pixelSize: 14; Layout.fillWidth: true; wrapMode: Text.WordWrap }
                                }
                            }
                            Text { text: "Only download music you have the right to download."; color: Theme.muted; font.pixelSize: 12; Layout.topMargin: 6 }
                        }
                    }
                    Rectangle {
                        visible: app.engine.status !== "ready"
                        Layout.fillWidth: true; Layout.leftMargin: 28; Layout.rightMargin: 28
                        implicitHeight: 56; radius: 14; color: Theme.card
                        RowLayout {
                            anchors.fill: parent; anchors.margins: 16; spacing: 12
                            BusyIndicator { running: app.engine.status !== "missing"; implicitWidth: 24; implicitHeight: 24 }
                            Text { color: Theme.muted; font.pixelSize: 13; Layout.fillWidth: true
                                   text: app.engine.status === "missing" ? "The download engine (yt-dlp) is missing from the app's tools folder."
                                         : app.engine.status === "updating" ? "Updating the download engine…" : "Starting the download engine…" }
                        }
                    }
                }
            }

            // loading
            Item {
                ColumnLayout {
                    anchors.horizontalCenter: parent.horizontalCenter; y: 60; spacing: 14
                    BusyIndicator { Layout.alignment: Qt.AlignHCenter; running: page.s.state === "loading" }
                    Text { text: page.s.text || ""; color: Theme.muted; font.pixelSize: 15 }
                }
            }

            // message
            Item {
                Rectangle {
                    x: 28; y: 10; width: parent.width - 56; height: msgCol.implicitHeight + 40; radius: 18; color: Theme.card
                    ColumnLayout {
                        id: msgCol; anchors.fill: parent; anchors.margins: 20
                        Text { text: page.s.title || ""; color: Theme.text; font.pixelSize: 19; font.bold: true }
                        Text { text: page.s.text || ""; color: Theme.muted; font.pixelSize: 14; wrapMode: Text.WordWrap; Layout.fillWidth: true }
                    }
                }
            }

            // results
            ListView {
                id: results
                clip: true
                spacing: 2
                leftMargin: 20; rightMargin: 20
                model: (page.s.results || []).slice(0, page.s.shown || 20)
                header: ColumnLayout {
                    width: results.width - 40
                    spacing: 0
                    RowLayout {
                        Layout.leftMargin: 12; Layout.topMargin: 6
                        Text { text: "Results for “" + (page.s.query || "") + "”"; color: Theme.text; font.pixelSize: 21; font.bold: true }
                        Text { text: "  " + (page.s.results || []).length + " songs"; color: Theme.muted; font.pixelSize: 13 }
                    }
                    Text { Layout.leftMargin: 12; Layout.bottomMargin: 8
                           text: "Click a song to play it · right-click it for the queue, ★ Favorite and download options"
                           color: Theme.muted; font.pixelSize: 12 }
                }
                delegate: Loader {
                    required property var modelData
                    required property int index
                    width: results.width - 40
                    sourceComponent: index === 0 && page.s.topMatch ? topComp : rowComp
                    Component { id: rowComp; SongRow { track: modelData; number: index; from: page.from } }
                    Component {
                        id: topComp
                        Rectangle {   // an exact match for what you typed: big, first
                            implicitHeight: 112; radius: 18; color: Theme.card
                            border.width: 1; border.color: Qt.rgba(0.49, 0.36, 1, 0.5)
                            RowLayout {
                                anchors.fill: parent; anchors.margins: 14; spacing: 16
                                Cover { width: 84; height: 84; radius: 12; source: modelData.artworkUrl || modelData.thumbUrl || "" }
                                ColumnLayout {
                                    Layout.fillWidth: true; spacing: 2
                                    Text { text: "TOP RESULT"; color: Theme.neon; font.pixelSize: 12; font.bold: true; font.letterSpacing: 1 }
                                    Text { text: modelData.title; color: Theme.text; font.pixelSize: 22; font.bold: true; elide: Text.ElideRight; Layout.fillWidth: true }
                                    Text { text: [modelData.artist, modelData.album, modelData.year].filter(x => x).join("  •  ")
                                           color: Theme.muted; font.pixelSize: 13; elide: Text.ElideRight; Layout.fillWidth: true }
                                }
                                Pill { primary: true; icon: "play"; text: "Play"; onClicked: app.playTrack(modelData, page.from); onHeld: Theme.songMenu(modelData, "") }
                            }
                            MouseArea {
                                anchors.fill: parent; z: -1; acceptedButtons: Qt.LeftButton | Qt.RightButton; cursorShape: Qt.PointingHandCursor
                                onClicked: (m) => m.button === Qt.RightButton ? Theme.songMenu(modelData, "") : app.playTrack(modelData, page.from)
                                onPressAndHold: Theme.songMenu(modelData, "")
                            }
                        }
                    }
                }
                footer: ColumnLayout {
                    width: results.width - 40
                    RowLayout {
                        Layout.topMargin: 12; Layout.leftMargin: 8; spacing: 10
                        Pill { visible: (page.s.results || []).length > (page.s.shown || 20); small: true
                               text: "Show more (" + ((page.s.results || []).length - (page.s.shown || 20)) + ")"; onClicked: app.showMore() }
                        Pill { visible: !(page.s.results || []).some(t => t.source === "YouTube"); small: true
                               text: "Also search YouTube"; onClicked: app.addYoutube() }
                        Text { text: page.s.ytStatus || ""; color: Theme.muted; font.pixelSize: 12 }
                    }
                    Item { Layout.preferredHeight: 24 }
                }
                ScrollBar.vertical: ScrollBar {}
            }
        }
    }
}
