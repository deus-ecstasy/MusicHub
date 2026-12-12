import QtQuick
import QtQuick.Controls
import QtQuick.Layouts

ApplicationWindow {
    id: win
    width: 1320; height: 860
    minimumWidth: 1020; minimumHeight: 640
    visible: true
    title: "MusicHub"
    color: Theme.bg
    property alias songMenu: songMenu
    property alias dialogs: dialogs
    property alias libMenu: libMenu
    font.family: Theme.font

    // dark/light palette for the built-in controls (menus, text fields, sliders…)
    palette.window: Theme.card
    palette.windowText: Theme.text
    palette.base: Theme.card
    palette.alternateBase: Theme.cardHover
    palette.text: Theme.text
    palette.button: Theme.cardHover
    palette.buttonText: Theme.text
    palette.highlight: Theme.accent
    palette.highlightedText: "white"
    palette.light: Theme.cardHover
    palette.midlight: Theme.cardHover
    palette.mid: Theme.line
    palette.dark: Theme.line
    palette.placeholderText: Theme.muted
    palette.toolTipBase: Theme.card
    palette.toolTipText: Theme.text

    // ------------------------------------------------------------------ keyboard
    Shortcut { sequences: ["Space"]; enabled: !(win.activeFocusItem instanceof TextInput) && !(win.activeFocusItem instanceof TextEdit); onActivated: player.togglePlay() }
    Shortcut { sequences: ["Ctrl+Right", "Media Next"]; onActivated: player.next() }
    Shortcut { sequences: ["Ctrl+Left", "Media Previous"]; onActivated: player.previous() }
    Shortcut { sequences: ["Ctrl+F"]; onActivated: Theme.go("search") }
    Shortcut {
        sequences: ["Escape"]
        onActivated: Theme.nowPlaying ? Theme.nowPlaying = false : (Theme.overlays.length ? Theme.closeOverlay() : null)
    }

    RowLayout {
        anchors.fill: parent
        spacing: 0
        Sidebar { Layout.fillHeight: true; Layout.preferredWidth: 236 }
        Item {
            Layout.fillWidth: true
            Layout.fillHeight: true
            StackLayout {
                anchors.fill: parent
                currentIndex: ["home", "search", "library", "playlists", "settings"].indexOf(Theme.tab)
                HomePage {}
                SearchPage {}
                LibraryPage {}
                PlaylistsPage {}
                SettingsPage {}
            }
            // artist pages / queue open on top of the current tab (the player stays visible)
            Component { id: artistComp; ArtistPage {} }
            Component { id: queueComp; QueuePage {} }
            Loader {
                id: overlay
                anchors.fill: parent
                readonly property var current: Theme.overlays.length ? Theme.overlays[Theme.overlays.length - 1] : null
                active: current !== null
                sourceComponent: current && current.kind === "queue" ? queueComp : artistComp
                Binding { target: overlay.item; property: "name"; value: overlay.current ? overlay.current.name : ""; when: overlay.current && overlay.current.kind === "artist" }
            }
            NowPlaying { anchors.fill: parent; visible: Theme.nowPlaying }
        }
    }

    footer: ColumnLayout {
        spacing: 0
        // option downloads running in the background
        Rectangle {
            Layout.fillWidth: true
            visible: app.downloads.length > 0
            implicitHeight: 34
            color: Theme.bar
            readonly property var job: app.downloads.length ? app.downloads[0] : null
            Rectangle { anchors.top: parent.top; height: 2; width: parent.width * (parent.job ? parent.job.progress : 0); color: Theme.neon }
            RowLayout {
                anchors.fill: parent; anchors.leftMargin: 16; anchors.rightMargin: 8
                Icon { name: "download"; color: Theme.neon; size: 18 }
                Text {
                    Layout.fillWidth: true
                    text: !parent.parent.job ? "" : (app.downloads.length > 1 ? "Downloading " + app.downloads.length + " songs – " : "Downloading ")
                          + "“" + parent.parent.job.title + "” – " + parent.parent.job.status
                    color: Theme.text; font.pixelSize: 12; elide: Text.ElideRight
                }
                Pill { small: true; text: "Cancel"; onClicked: app.cancelDownload(parent.parent.job.id) }
            }
        }
        PlayerBar { Layout.fillWidth: true }
    }

    // ------------------------------------------------------------------ messages
    Rectangle {
        id: toast
        property var queue: []
        anchors.horizontalCenter: parent.horizontalCenter
        anchors.bottom: parent.bottom
        anchors.bottomMargin: 18
        width: Math.min(620, toastText.implicitWidth + 40)
        height: toastText.implicitHeight + 22
        radius: 12
        color: Theme.dark ? "#F2F2F5" : "#1C1C23"
        opacity: 0
        visible: opacity > 0
        z: 100
        Text {
            id: toastText
            anchors.centerIn: parent
            width: Math.min(580, implicitWidth)
            wrapMode: Text.WordWrap
            color: Theme.dark ? "#16161C" : "#EDEDF2"
            font.pixelSize: 14
        }
        Behavior on opacity { NumberAnimation { duration: 180 } }
        Timer { id: toastTimer; interval: 3400; onTriggered: toast.next() }
        function show(t) { queue.push(t); if (opacity === 0) next() }
        function next() {
            if (queue.length === 0) { opacity = 0; return }
            toastText.text = queue.shift(); opacity = 1; toastTimer.restart()
        }
    }
    Connections { target: app; function onMessage(text) { toast.show(text) } }
    Connections { target: Theme; function onToast(text) { toast.show(text) } }

    // ------------------------------------------------------------------ menus + dialogs
    SongMenu { id: songMenu }
    Connections { target: Theme; function onSongMenu(track, tempId) { songMenu.openFor(track, tempId) } }
    Dialogs { id: dialogs }

    Menu {
        id: libMenu
        property var paths: []
        property string playlist: ""
        readonly property var first: paths.length ? (app.tracks.find(t => t.path === paths[0]) || {}) : {}
        readonly property bool fav: paths.length === 1 && !!app.favorites[paths[0]]
        MenuItem { text: libMenu.paths.length > 1 ? "Play " + libMenu.paths.length + " songs" : "Play"
                   onTriggered: app.play(libMenu.paths, 0, false, libMenu.playlist ? "Playlists › " + libMenu.playlist : "") }
        MenuItem { text: "Play next"; enabled: libMenu.paths.length === 1; onTriggered: app.playNext(libMenu.paths[0]) }
        MenuItem { text: "Add to queue"; onTriggered: libMenu.paths.forEach(p => app.enqueuePath(p)) }
        MenuItem { text: "Add to playlist…"; onTriggered: Theme.ask("addToPlaylist", { paths: libMenu.paths }) }
        MenuItem { text: libMenu.fav ? "Remove from Favorites" : "★ Favorite"
                   onTriggered: libMenu.paths.forEach(p => { if (!!app.favorites[p] === libMenu.fav) app.toggleFavoritePath(p) }) }
        MenuItem { text: "Recategorize…"; onTriggered: Theme.ask("recategorize", { paths: libMenu.paths }) }
        MenuItem { text: "Go to artist"; enabled: !!libMenu.first.artist; onTriggered: Theme.openArtist(libMenu.first.artist) }
        MenuItem { text: "Show in File Explorer"; enabled: libMenu.paths.length === 1; onTriggered: app.reveal(libMenu.paths[0]) }
        MenuItem { text: "Remove from playlist"; visible: libMenu.playlist !== ""; height: visible ? implicitHeight : 0
                   onTriggered: app.removeFromPlaylist(libMenu.playlist, libMenu.paths) }
        MenuSeparator {}
        MenuItem { text: "Delete file" + (libMenu.paths.length > 1 ? "s" : "") + "…"; onTriggered: Theme.ask("delete", { paths: libMenu.paths }) }
    }
    Connections {
        target: Theme
        function onLibraryMenu(paths, playlist) { libMenu.paths = paths; libMenu.playlist = playlist; libMenu.popup() }
    }
}
