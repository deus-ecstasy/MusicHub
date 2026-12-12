import QtQuick
import QtQuick.Controls
import QtQuick.Layouts

// Playlists (★ Favorites pinned first), and a playlist's songs.
Item {
    id: page
    readonly property string open: Theme.openPlaylist
    readonly property var songs: { app.playlists; app.tracks; return open ? app.playlistTracks(open) : [] }
    readonly property bool isFav: open === "Favorites"

    // ------------------------------------------------------------------ list of playlists
    ColumnLayout {
        anchors.fill: parent
        anchors.margins: 24
        visible: page.open === ""
        spacing: 10
        RowLayout {
            Layout.leftMargin: 8
            Text { text: "Playlists"; color: Theme.text; font.pixelSize: 30; font.bold: true; Layout.fillWidth: true }
            Pill { primary: true; icon: "add"; text: "New playlist"
                   onClicked: Theme.ask("textInput", { title: "New playlist", label: "Playlist name", initial: "", confirm: "Create",
                                                        accept: n => { if (app.createPlaylist(n)) Theme.openPlaylist = n } }) }
        }
        GridView {
            Layout.fillWidth: true; Layout.fillHeight: true
            clip: true
            cellWidth: 200; cellHeight: 250
            model: app.playlists
            delegate: Item {
                required property var modelData
                width: 200; height: 250
                Rectangle { anchors.fill: parent; anchors.margins: 6; radius: 14; color: plMouse.containsMouse ? Theme.cardHover : "transparent" }
                Column {
                    x: 16; y: 16; spacing: 8
                    Rectangle {
                        width: 168; height: 168; radius: 14
                        gradient: Gradient {
                            orientation: Gradient.Horizontal
                            GradientStop { position: 0; color: modelData.favorites ? "#5A1638" : "#2E1F66" }
                            GradientStop { position: 0.6; color: modelData.favorites ? Theme.neon : Theme.accent }
                            GradientStop { position: 1; color: modelData.favorites ? Theme.gold : Theme.neon }
                        }
                        Icon { anchors.centerIn: parent; name: modelData.favorites ? "star" : "queue"; color: "white"; size: 56 }
                    }
                    Text { width: 168; text: modelData.name; color: Theme.text; font.pixelSize: 15; font.bold: true; elide: Text.ElideRight }
                    Text { text: modelData.count + (modelData.count === 1 ? " song" : " songs"); color: Theme.muted; font.pixelSize: 12 }
                }
                MouseArea { id: plMouse; anchors.fill: parent; hoverEnabled: true; cursorShape: Qt.PointingHandCursor
                            onClicked: Theme.openPlaylist = parent.modelData.name }
            }
        }
    }

    // ------------------------------------------------------------------ one playlist
    ColumnLayout {
        anchors.fill: parent
        anchors.margins: 24
        visible: page.open !== ""
        spacing: 10
        RowLayout {
            IconButton { icon: "back"; tip: "All playlists"; onClicked: Theme.openPlaylist = "" }
            Rectangle {
                width: 64; height: 64; radius: 10
                gradient: Gradient {
                    orientation: Gradient.Horizontal
                    GradientStop { position: 0; color: page.isFav ? "#5A1638" : "#2E1F66" }
                    GradientStop { position: 1; color: page.isFav ? Theme.neon : Theme.accent }
                }
                Icon { anchors.centerIn: parent; name: page.isFav ? "star" : "queue"; color: "white"; size: 30 }
            }
            ColumnLayout {
                Layout.fillWidth: true; Layout.leftMargin: 8; spacing: 0
                Text { text: page.open; color: Theme.text; font.pixelSize: 28; font.bold: true; elide: Text.ElideRight; Layout.fillWidth: true }
                Text { text: page.songs.length + " songs"; color: Theme.muted; font.pixelSize: 13 }
            }
            IconButton { visible: !page.isFav; icon: "edit"; tip: "Rename"
                         onClicked: Theme.ask("textInput", { title: "Rename playlist", label: "New name", initial: page.open, confirm: "Rename",
                                                              accept: n => { if (app.renamePlaylist(page.open, n)) Theme.openPlaylist = n } }) }
            IconButton { visible: !page.isFav; icon: "trash"; tip: "Delete playlist"
                         onClicked: Theme.ask("confirm", { title: "Delete “" + page.open + "”?", text: "The playlist is removed. Your songs stay in the library.",
                                                           confirm: "Delete", accept: () => { app.deletePlaylist(page.open); Theme.openPlaylist = "" } }) }
        }
        RowLayout {
            spacing: 10
            Pill { primary: true; icon: "play"; text: "Play"; enabled: page.songs.length > 0
                   onClicked: app.play(page.songs.map(t => t.path), 0, false, "Playlists › " + page.open) }
            Pill { icon: "shuffle"; text: "Shuffle"; enabled: page.songs.length > 0
                   onClicked: app.play(page.songs.map(t => t.path), 0, true, "Playlists › " + page.open) }
        }
        ListView {
            id: list
            Layout.fillWidth: true; Layout.fillHeight: true
            clip: true; spacing: 1
            model: page.songs
            delegate: LibRow {
                required property var modelData
                required property int index
                width: list.width
                song: modelData
                onPlay: app.play(page.songs.map(t => t.path), index, false, "Playlists › " + page.open)
                onMenu: Theme.libraryMenu([modelData.path], page.open)
            }
            ScrollBar.vertical: ScrollBar {}
            Text {
                anchors.centerIn: parent
                visible: list.count === 0
                text: page.isFav ? "No favorites yet – click ☆ in the player, or right-click a song and choose ★ Favorite."
                                 : "This playlist is empty – right-click songs in your Library and choose Add to playlist."
                color: Theme.muted; font.pixelSize: 14
            }
        }
    }
}
