import QtQuick
import QtQuick.Controls
import QtQuick.Layouts

// A song from search / Home / an artist page: click to play it now; right-click or hold for the song menu.
Rectangle {
    id: root
    property var track: ({})
    property int number: -1
    property string from: ""
    property bool candidate: false       // an artist-page entry (looked up when played)
    property string artistName: ""
    readonly property string key: app.songKey(track.artist || "", track.title || "")
    readonly property string status: {
        const l = radio.state.loading
        if (l && app.songKey(l.artist, l.title) === key) return "loading"
        const c = player.current
        if (c && c.title && app.songKey(c.artist, c.title) === key) return "playing"
        return ""
    }
    signal played()
    implicitHeight: 62
    color: mouse.containsMouse ? Theme.cardHover : "transparent"
    radius: 10

    function playIt() {
        if (candidate) app.playCandidate(track, artistName)
        else app.playTrack(track, from)
        played()
    }

    RowLayout {
        anchors.fill: parent
        anchors.leftMargin: 12; anchors.rightMargin: 8
        spacing: 12
        Text {
            visible: root.number >= 0
            text: root.number + 1
            color: Theme.muted; font.family: Theme.font; font.pixelSize: 13
            Layout.preferredWidth: 24; horizontalAlignment: Text.AlignRight
        }
        Cover { source: root.track.thumbUrl || root.track.artworkUrl || ""; width: 46; height: 46; radius: 6 }
        ColumnLayout {
            Layout.fillWidth: true
            spacing: 2
            RowLayout {
                spacing: 6
                Text {
                    text: root.track.title || ""
                    color: root.status === "playing" ? Theme.accent : Theme.text
                    font.family: Theme.font; font.pixelSize: 15; font.weight: Font.DemiBold
                    elide: Text.ElideRight; Layout.maximumWidth: root.width * 0.55
                }
                Rectangle {
                    visible: !!root.track.hasExplicit
                    width: 16; height: 16; radius: 3; color: Theme.muted
                    Text { anchors.centerIn: parent; text: "E"; color: Theme.bg; font.pixelSize: 10; font.bold: true }
                }
            }
            Text {
                text: [root.track.artist, root.track.album, root.track.year,
                       root.track.duration > 0 ? Theme.fmt(root.track.duration * 1000) : "",
                       root.track.source === "YouTube" ? "YouTube" : ""].filter(x => x).join("  •  ")
                color: Theme.muted; font.family: Theme.font; font.pixelSize: 12
                elide: Text.ElideRight; Layout.fillWidth: true
            }
        }
        Item {
            width: 40; height: 40
            BusyIndicator { anchors.centerIn: parent; width: 26; height: 26; running: root.status === "loading"; visible: running }
            Icon { anchors.centerIn: parent; visible: root.status === "playing"; name: "volume"; color: Theme.accent; size: 22 }
            IconButton {
                anchors.fill: parent
                visible: root.status === ""
                icon: "play"; size: 40; color: Theme.text
                opacity: mouse.containsMouse ? 1 : 0.55
                onClicked: root.playIt()
                onHeld: Theme.songMenu(root.track, "")
            }
        }
    }
    MouseArea {
        id: mouse
        anchors.fill: parent
        z: -1
        hoverEnabled: true
        acceptedButtons: Qt.LeftButton | Qt.RightButton
        onClicked: (m) => m.button === Qt.RightButton ? Theme.songMenu(root.track, "") : root.playIt()
        onPressAndHold: Theme.songMenu(root.track, "")
    }
}
