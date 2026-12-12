import QtQuick
import QtQuick.Controls
import QtQuick.Layouts

// Home: Jump back in, your mixes, recently added, top artists, and picks based on what you download.
ScrollView {
    id: page
    contentWidth: availableWidth
    clip: true

    readonly property string greeting: {
        const h = new Date().getHours()
        return h >= 5 && h < 12 ? "Good morning" : h >= 12 && h < 18 ? "Good afternoon" : "Good evening"
    }
    readonly property var mixColors: [["#7C5CFF", "#2E1F66"], ["#FF5CA8", "#5A1638"], ["#2FB3A6", "#0E3D3A"], ["#FFB347", "#5A3410"]]

    component CardRow: ListView {
        Layout.fillWidth: true
        Layout.preferredHeight: 214
        orientation: ListView.Horizontal
        spacing: 16
        clip: true
        boundsBehavior: Flickable.StopAtBounds
        ScrollBar.horizontal: ScrollBar { policy: ScrollBar.AsNeeded }
    }
    component Card: Item {
        id: card
        property url art
        property string title
        property string subtitle
        property bool round: false
        signal activated()
        width: 160; height: 210
        Rectangle { anchors.fill: parent; anchors.margins: -6; radius: 12; color: cardMouse.containsMouse ? Theme.cardHover : "transparent" }
        Column {
            spacing: 6
            Cover { width: 160; height: 160; radius: card.round ? 80 : 12; source: card.art }
            Text { width: 160; text: card.title; color: Theme.text; font.pixelSize: 14; font.bold: true; elide: Text.ElideRight
                   horizontalAlignment: card.round ? Text.AlignHCenter : Text.AlignLeft }
            Text { width: 160; text: card.subtitle; color: Theme.muted; font.pixelSize: 12; elide: Text.ElideRight
                   horizontalAlignment: card.round ? Text.AlignHCenter : Text.AlignLeft }
        }
        MouseArea { id: cardMouse; anchors.fill: parent; hoverEnabled: true; cursorShape: Qt.PointingHandCursor; onClicked: card.activated() }
    }

    ColumnLayout {
        width: page.availableWidth
        spacing: 14

        RowLayout {
            Layout.fillWidth: true; Layout.leftMargin: 32; Layout.rightMargin: 24; Layout.topMargin: 26
            ColumnLayout {
                spacing: 0
                Text { text: page.greeting; color: Theme.text; font.pixelSize: 32; font.bold: true }
                Text {
                    text: app.tracks.length === 0 ? "Let's find some music"
                          : app.tracks.length + " songs  •  " + new Set(app.tracks.map(t => (t.artist || "").toLowerCase())).size + " artists"
                    color: Theme.muted; font.pixelSize: 14
                }
            }
            Item { Layout.fillWidth: true }
            BusyIndicator { running: app.homeLoading; visible: running; implicitWidth: 28; implicitHeight: 28 }
            Pill { small: true; icon: "refresh"; text: "Refresh"; onClicked: { app.rescan(); app.refreshHome(true) } }
        }

        Rectangle {   // empty library
            visible: app.tracks.length === 0 && !app.scanning
            Layout.fillWidth: true; Layout.leftMargin: 24; Layout.rightMargin: 24
            implicitHeight: emptyCol.implicitHeight + 40; radius: 18; color: Theme.card
            ColumnLayout {
                id: emptyCol
                anchors.fill: parent; anchors.margins: 20
                Text { text: "Your home for music"; color: Theme.text; font.pixelSize: 20; font.bold: true }
                Text { Layout.fillWidth: true; wrapMode: Text.WordWrap; color: Theme.muted; font.pixelSize: 14
                       text: "Search for a song and it starts playing. Keep the ones you like, and this page fills up with your recent downloads, your top artists, mixes and new songs picked for you." }
                Pill { primary: true; icon: "search"; text: "Find a song"; onClicked: Theme.go("search") }
            }
        }

        // ---- Jump back in
        SectionHeader { visible: app.plays.length > 0; title: "Jump back in"; subtitle: "What you played recently"; Layout.leftMargin: 32; Layout.topMargin: 8 }
        CardRow {
            visible: app.plays.length > 0
            Layout.leftMargin: 32
            model: app.plays.slice(0, 14)
            delegate: Card {
                required property var modelData
                art: modelData.art ? modelData.art : "image://art/" + app.artId(modelData.path || "", modelData.artist, modelData.title)
                title: modelData.title; subtitle: modelData.artist
                onActivated: app.replay(modelData)
            }
        }

        // ---- Your mixes
        SectionHeader { visible: app.mixes.length > 0; title: "Your mixes"; subtitle: "Endless radio built around your top artists"; Layout.leftMargin: 32; Layout.topMargin: 8 }
        ListView {
            visible: app.mixes.length > 0
            Layout.fillWidth: true; Layout.preferredHeight: 230; Layout.leftMargin: 32
            orientation: ListView.Horizontal; spacing: 16; clip: true
            model: app.mixes
            delegate: Item {
                required property var modelData
                required property int index
                width: 176; height: 226
                Rectangle {
                    id: mixArt
                    width: 176; height: 176; radius: 14
                    gradient: Gradient {
                        orientation: Gradient.Horizontal
                        GradientStop { position: 0; color: page.mixColors[index % 4][0] }
                        GradientStop { position: 1; color: page.mixColors[index % 4][1] }
                    }
                    Cover { anchors.centerIn: parent; anchors.verticalCenterOffset: -12; width: 96; height: 96; radius: 48
                            source: modelData.picture || "" }
                    Text { anchors.left: parent.left; anchors.bottom: parent.bottom; anchors.margins: 12
                           text: "Daily Mix " + modelData.number; color: "white"; font.pixelSize: 16; font.bold: true }
                    scale: mixMouse.containsMouse ? 1.03 : 1
                    Behavior on scale { NumberAnimation { duration: 120 } }
                }
                Text { anchors.top: mixArt.bottom; anchors.topMargin: 6; width: 176; wrapMode: Text.WordWrap; maximumLineCount: 2
                       elide: Text.ElideRight; text: modelData.artists.join(", ") + " and more"; color: Theme.muted; font.pixelSize: 12 }
                MouseArea { id: mixMouse; anchors.fill: parent; hoverEnabled: true; cursorShape: Qt.PointingHandCursor; onClicked: app.playMix(modelData) }
            }
        }

        // ---- Recently added
        SectionHeader { visible: app.recent.length > 0; title: "Recently added"; Layout.leftMargin: 32; Layout.topMargin: 8 }
        CardRow {
            visible: app.recent.length > 0
            Layout.leftMargin: 32
            model: app.recent
            delegate: Card {
                required property var modelData
                required property int index
                art: "image://art/" + app.artId(modelData.path, modelData.artist, modelData.title)
                title: modelData.title; subtitle: modelData.artist
                onActivated: app.play(app.recent.map(r => r.path), index, false, "Home › Recently added")
            }
        }

        // ---- Your top artists
        SectionHeader { visible: app.topArtists.length > 0; title: "Your top artists"; Layout.leftMargin: 32; Layout.topMargin: 8 }
        CardRow {
            visible: app.topArtists.length > 0
            Layout.leftMargin: 32
            model: app.topArtists
            delegate: Card {
                required property var modelData
                round: true
                art: "image://art/" + modelData.art
                title: modelData.name; subtitle: modelData.count + (modelData.count === 1 ? " song" : " songs")
                onActivated: Theme.openArtist(modelData.name)
            }
        }

        // ---- recommendations
        Repeater {
            model: app.homeSections
            delegate: ColumnLayout {
                id: sec
                required property var modelData
                property bool expanded: false
                Layout.fillWidth: true; Layout.leftMargin: 24; Layout.rightMargin: 24; Layout.topMargin: 10
                spacing: 4
                SectionHeader { title: sec.modelData.title; subtitle: sec.modelData.subtitle; Layout.leftMargin: 8; Layout.bottomMargin: 6 }
                Repeater {
                    model: sec.expanded ? sec.modelData.tracks : sec.modelData.tracks.slice(0, 5)
                    delegate: SongRow {
                        required property var modelData
                        Layout.fillWidth: true
                        track: modelData
                        from: "Home › " + sec.modelData.title
                    }
                }
                Pill { visible: sec.modelData.tracks.length > 5; small: true; Layout.leftMargin: 8
                       text: sec.expanded ? "Show less" : "Show all " + sec.modelData.tracks.length; onClicked: sec.expanded = !sec.expanded }
            }
        }
        Text {
            visible: !app.homeLoading && app.homeSections.length === 0 && app.tracks.length > 0
            Layout.leftMargin: 32
            text: "Couldn't load picks for you right now – check your internet connection, then press Refresh."
            color: Theme.muted; font.pixelSize: 13
        }
        Item { Layout.preferredHeight: 30 }
    }
}
