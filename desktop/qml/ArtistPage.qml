import QtQuick
import QtQuick.Controls
import QtQuick.Layouts

// An artist: photo header, Play artist radio, Popular songs, your songs, Fans also like.
Rectangle {
    id: page
    property string name: ""
    property var info: null
    property bool loading: true
    readonly property string shownName: info && info.ok ? info.name : name
    readonly property var mine: { app.tracks; return app.artistSongs(shownName) }
    color: Theme.bg

    onNameChanged: { info = null; loading = true; if (name) app.loadArtist(name) }
    Connections { target: app; function onArtistLoaded(n, p) { if (n === page.name) { page.info = p; page.loading = false } } }
    MouseArea { anchors.fill: parent }   // don't click through

    ScrollView {
        anchors.fill: parent
        contentWidth: availableWidth
        ColumnLayout {
            width: page.width
            spacing: 10

            Item {   // header
                Layout.fillWidth: true
                Layout.preferredHeight: 320
                Rectangle {
                    anchors.fill: parent
                    gradient: Gradient {
                        orientation: Gradient.Horizontal
                        GradientStop { position: 0; color: "#2E1F66" }
                        GradientStop { position: 0.6; color: Theme.accent }
                        GradientStop { position: 1; color: Theme.neon }
                    }
                }
                Image {
                    anchors.fill: parent
                    source: page.info && page.info.ok ? page.info.picture : ""
                    fillMode: Image.PreserveAspectCrop
                    asynchronous: true
                    verticalAlignment: Image.AlignTop
                }
                Rectangle {
                    anchors.fill: parent
                    gradient: Gradient {
                        GradientStop { position: 0.35; color: "transparent" }
                        GradientStop { position: 1; color: Theme.bg }
                    }
                }
                IconButton { x: 16; y: 16; icon: "back"; filled: true; fillColor: "#66000000"; color: "white"; tip: "Back (Esc)"
                             onClicked: Theme.closeOverlay() }
                ColumnLayout {
                    anchors.left: parent.left; anchors.bottom: parent.bottom; anchors.margins: 28
                    spacing: 2
                    Text { text: page.shownName; color: Theme.text; font.pixelSize: 54; font.weight: Font.Black }
                    Text { visible: !!(page.info && page.info.fans); text: page.info ? Number(page.info.fans).toLocaleString(Qt.locale(), "f", 0) + " fans" : ""
                           color: Theme.muted; font.pixelSize: 14 }
                }
            }

            RowLayout {
                Layout.leftMargin: 28; spacing: 10
                Pill { primary: true; icon: "play"; text: "Play artist radio"; onClicked: app.playArtistRadio(page.shownName) }
                Pill { visible: page.mine.length > 0; icon: "shuffle"; text: "Your songs"
                       onClicked: app.play(page.mine.map(t => t.path), 0, true, "Artist › " + page.shownName) }
                BusyIndicator { running: page.loading; visible: running; implicitWidth: 26; implicitHeight: 26 }
            }

            SectionHeader { visible: !!(page.info && page.info.ok && page.info.top.length); title: "Popular"; Layout.leftMargin: 32; Layout.topMargin: 12 }
            Repeater {
                model: page.info && page.info.ok ? page.info.top : []
                delegate: SongRow {
                    required property var modelData
                    required property int index
                    Layout.fillWidth: true; Layout.leftMargin: 20; Layout.rightMargin: 20
                    track: modelData; number: index; candidate: true; artistName: page.shownName
                }
            }

            SectionHeader { visible: page.mine.length > 0; title: "Your songs"; Layout.leftMargin: 32; Layout.topMargin: 12 }
            Repeater {
                model: page.mine
                delegate: LibRow {
                    required property var modelData
                    required property int index
                    Layout.fillWidth: true; Layout.leftMargin: 20; Layout.rightMargin: 20
                    song: modelData
                    onPlay: app.play(page.mine.map(t => t.path), index, false, "Artist › " + page.shownName)
                    onMenu: Theme.libraryMenu([modelData.path], "")
                }
            }

            SectionHeader { visible: !!(page.info && page.info.ok && page.info.related.length); title: "Fans also like"; Layout.leftMargin: 32; Layout.topMargin: 12 }
            ListView {
                visible: !!(page.info && page.info.ok && page.info.related.length)
                Layout.fillWidth: true; Layout.preferredHeight: 170; Layout.leftMargin: 28
                orientation: ListView.Horizontal; spacing: 16; clip: true
                model: page.info && page.info.ok ? page.info.related : []
                delegate: Column {
                    required property var modelData
                    spacing: 8; width: 130
                    Cover { width: 130; height: 130; radius: 65; source: modelData.picture
                            MouseArea { anchors.fill: parent; cursorShape: Qt.PointingHandCursor; onClicked: Theme.openArtist(parent.parent.modelData.name) } }
                    Text { width: 130; text: modelData.name; color: Theme.text; font.pixelSize: 13; font.bold: true
                           horizontalAlignment: Text.AlignHCenter; elide: Text.ElideRight }
                }
            }
            Text { visible: !page.loading && !(page.info && page.info.ok); Layout.leftMargin: 32
                   text: "Couldn't load more about " + page.name + " right now."; color: Theme.muted }
            Item { Layout.preferredHeight: 30 }
        }
    }
}
