import QtQuick
import QtQuick.Controls
import QtQuick.Layouts

// A song in your library / a playlist. Click plays; Ctrl+click selects; right-click or ⋮ opens the menu.
Rectangle {
    id: root
    property var song: ({})
    property bool selected: false
    property bool playing: player.current.id === song.path
    signal play()
    signal toggleSelect()
    signal menu()
    implicitHeight: 58
    radius: 8
    color: selected ? Theme.selected : (mouse.containsMouse ? Theme.cardHover : "transparent")

    RowLayout {
        anchors.fill: parent
        anchors.leftMargin: 12; anchors.rightMargin: 6
        spacing: 12
        Cover {
            width: 42; height: 42; radius: 6
            source: "image://art/" + app.artId(root.song.path, root.song.artist, root.song.title)
            Rectangle {
                anchors.fill: parent; radius: 6; visible: root.selected; color: "#B37C5CFF"
                Icon { anchors.centerIn: parent; name: "check"; color: "white"; size: 22 }
            }
        }
        ColumnLayout {
            Layout.fillWidth: true
            spacing: 1
            Text {
                text: root.song.title || ""
                color: root.playing ? Theme.accent : Theme.text
                font.family: Theme.font; font.pixelSize: 15; font.weight: Font.DemiBold
                elide: Text.ElideRight; Layout.fillWidth: true
            }
            Text {
                text: [root.song.artist, (root.song.category || "") + " › " + (root.song.subcategory || ""),
                       root.song.location !== "PC" ? root.song.location : ""].filter(x => x).join("  •  ")
                color: Theme.muted; font.family: Theme.font; font.pixelSize: 12
                elide: Text.ElideRight; Layout.fillWidth: true
            }
        }
        Icon { visible: !!app.favorites[root.song.path]; name: "star"; color: Theme.neon; size: 16 }
        Text {
            visible: root.song.durationMs > 0
            text: Theme.fmt(root.song.durationMs || 0)
            color: Theme.muted; font.family: Theme.font; font.pixelSize: 12
        }
        IconButton { icon: "more"; size: 34; color: Theme.muted; onClicked: root.menu(); tip: "More" }
    }
    MouseArea {
        id: mouse
        anchors.fill: parent
        z: -1
        hoverEnabled: true
        acceptedButtons: Qt.LeftButton | Qt.RightButton
        onClicked: (m) => {
            if (m.button === Qt.RightButton) root.menu()
            else if (m.modifiers & Qt.ControlModifier) root.toggleSelect()
            else root.play()
        }
        onPressAndHold: root.toggleSelect()
    }
}
