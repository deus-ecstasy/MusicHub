import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import QtQuick.Effects

// Left navigation: logo, pages and your playlists (Favorites first).
Rectangle {
    color: Theme.sidebar

    ColumnLayout {
        anchors.fill: parent
        anchors.margins: 14
        spacing: 4

        RowLayout {
            Layout.topMargin: 6; Layout.bottomMargin: 18; Layout.leftMargin: 6
            spacing: 10
            Image { source: "qrc:/qt/qml/MusicHub/assets/logo.png"; sourceSize: Qt.size(80, 80); smooth: true; mipmap: true
                    Layout.preferredWidth: 40; Layout.preferredHeight: 40 }
            Item {   // "MusicHub" in the icon's sunset gradient
                width: titleText.implicitWidth; height: titleText.implicitHeight
                Text {
                    id: titleText
                    text: "MusicHub"; font.family: Theme.font; font.pixelSize: 23; font.bold: true
                    visible: false; layer.enabled: true
                }
                Rectangle {
                    id: titleGrad
                    anchors.fill: parent; visible: false; layer.enabled: true
                    gradient: Gradient {
                        orientation: Gradient.Horizontal
                        GradientStop { position: 0; color: Theme.accent }
                        GradientStop { position: 1; color: Theme.neon }
                    }
                }
                MultiEffect { anchors.fill: parent; source: titleGrad; maskEnabled: true; maskSource: titleText }
            }
        }

        Repeater {
            model: [{ key: "home", label: "Home", icon: "home" }, { key: "search", label: "Search", icon: "search" },
                    { key: "library", label: "Library", icon: "library" }, { key: "playlists", label: "Playlists", icon: "queue" },
                    { key: "settings", label: "Settings", icon: "settings" }]
            delegate: Rectangle {
                required property var modelData
                Layout.fillWidth: true
                height: 42; radius: 10
                readonly property bool current: Theme.tab === modelData.key && Theme.overlays.length === 0 && !Theme.nowPlaying
                color: current ? Theme.selected : (hover.containsMouse ? Theme.cardHover : "transparent")
                RowLayout {
                    anchors.fill: parent; anchors.leftMargin: 14
                    spacing: 14
                    Icon { name: modelData.icon; color: parent.parent.current ? Theme.accent : Theme.text; size: 22 }
                    Text { text: modelData.label; color: Theme.text; font.pixelSize: 15; font.weight: parent.parent.current ? Font.Bold : Font.Normal }
                    Item { Layout.fillWidth: true }
                }
                MouseArea { id: hover; anchors.fill: parent; hoverEnabled: true; cursorShape: Qt.PointingHandCursor
                            onClicked: Theme.go(parent.modelData.key) }
            }
        }

        RowLayout {
            Layout.topMargin: 22; Layout.leftMargin: 8
            Text { text: "PLAYLISTS"; color: Theme.muted; font.pixelSize: 11; font.bold: true; font.letterSpacing: 1; Layout.fillWidth: true }
            IconButton { icon: "add"; size: 28; tip: "New playlist"
                onClicked: Theme.ask("textInput", { title: "New playlist", label: "Playlist name", initial: "", confirm: "Create",
                                                     accept: name => { if (app.createPlaylist(name)) { Theme.openPlaylist = name; Theme.go("playlists") } } }) }
        }
        ListView {
            Layout.fillWidth: true
            Layout.fillHeight: true
            clip: true
            model: app.playlists
            spacing: 2
            delegate: Rectangle {
                required property var modelData
                width: ListView.view.width
                height: 36; radius: 8
                color: plHover.containsMouse ? Theme.cardHover : "transparent"
                RowLayout {
                    anchors.fill: parent; anchors.leftMargin: 10; anchors.rightMargin: 8
                    spacing: 10
                    Icon { name: modelData.favorites ? "star" : "queue"; color: modelData.favorites ? Theme.neon : Theme.muted; size: 18 }
                    Text { text: modelData.name; color: Theme.text; font.pixelSize: 13; elide: Text.ElideRight; Layout.fillWidth: true }
                    Text { text: modelData.count; color: Theme.muted; font.pixelSize: 11 }
                }
                MouseArea { id: plHover; anchors.fill: parent; hoverEnabled: true; cursorShape: Qt.PointingHandCursor
                            onClicked: { Theme.openPlaylist = parent.modelData.name; Theme.go("playlists") } }
            }
        }
    }
}
