import QtQuick
import QtQuick.Controls
import QtQuick.Layouts

// The queue: now playing + what's next. Drag ≡ to reorder, × to remove, click to jump there.
Rectangle {
    id: page
    color: Theme.bg
    readonly property var q: player.queue
    readonly property int cur: player.currentIndex
    readonly property var upcoming: q.slice(cur + 1)
    readonly property int rowH: 60
    property int dragFrom: -1
    property real dragOffset: 0
    readonly property int target: dragFrom < 0 ? -1 : Math.max(0, Math.min(upcoming.length - 1, dragFrom + Math.round(dragOffset / rowH)))
    MouseArea { anchors.fill: parent }

    component QRow: Rectangle {
        id: row
        property var entry: ({})
        property bool now: false
        property int k: -1
        signal clicked()
        height: page.rowH; radius: 8
        color: rowMouse.containsMouse ? Theme.cardHover : Theme.bg
        RowLayout {
            anchors.fill: parent; anchors.leftMargin: 12; anchors.rightMargin: 6; spacing: 12
            Cover { width: 42; height: 42; radius: 6; source: row.entry.art ? "image://art/" + row.entry.art : "" }
            ColumnLayout {
                Layout.fillWidth: true; spacing: 1
                Text { text: row.entry.title || ""; color: row.now ? Theme.accent : Theme.text; font.pixelSize: 15; font.weight: Font.DemiBold
                       elide: Text.ElideRight; Layout.fillWidth: true }
                Text { text: [row.entry.artist, row.entry.context].filter(x => x).join("  •  "); color: Theme.muted; font.pixelSize: 12
                       elide: Text.ElideRight; Layout.fillWidth: true }
            }
            Icon { visible: row.now; name: "volume"; color: Theme.accent; size: 20 }
            IconButton { visible: !row.now && rowMouse.containsMouse; icon: "close"; size: 32; color: Theme.muted; tip: "Remove from queue"
                         onClicked: player.removeAt(page.cur + 1 + row.k) }
            Item {
                visible: !row.now
                width: 40; height: 40
                Icon { anchors.centerIn: parent; name: "drag"; color: Theme.muted; size: 22 }
                MouseArea {
                    anchors.fill: parent
                    cursorShape: Qt.SizeVerCursor
                    property real startY: 0
                    onPressed: (m) => { startY = mapToItem(page, 0, m.y).y; page.dragFrom = row.k; page.dragOffset = 0 }
                    onPositionChanged: (m) => page.dragOffset = mapToItem(page, 0, m.y).y - startY
                    onReleased: {
                        if (page.dragFrom >= 0 && page.target !== page.dragFrom)
                            player.moveItem(page.cur + 1 + page.dragFrom, page.cur + 1 + page.target)
                        page.dragFrom = -1; page.dragOffset = 0
                    }
                }
            }
        }
        MouseArea { id: rowMouse; anchors.fill: parent; z: -1; hoverEnabled: true; onClicked: row.clicked() }
    }

    ColumnLayout {
        anchors.fill: parent; anchors.margins: 24
        spacing: 6
        RowLayout {
            IconButton { icon: "back"; tip: "Back (Esc)"; onClicked: Theme.closeOverlay() }
            ColumnLayout {
                spacing: 0
                Text { text: "Queue"; color: Theme.text; font.pixelSize: 28; font.bold: true }
                Text { text: player.shuffle ? "Shuffle is on – songs play in a shuffled order" : "Drag ≡ to reorder · × removes a song · click to jump to it"
                       color: Theme.muted; font.pixelSize: 12 }
            }
        }
        ScrollView {
            Layout.fillWidth: true; Layout.fillHeight: true
            contentWidth: availableWidth
            ColumnLayout {
                width: parent.width
                spacing: 2
                Text { text: "Now playing"; color: Theme.text; font.pixelSize: 17; font.bold: true; Layout.topMargin: 10 }
                QRow { Layout.fillWidth: true; visible: page.q.length > 0; entry: page.q[page.cur] || ({}); now: true }
                Text { text: radio.state.active ? "Next up · radio" : "Next up"; color: Theme.text; font.pixelSize: 17; font.bold: true; Layout.topMargin: 16 }
                Text { visible: page.upcoming.length === 0
                       text: radio.state.fetching ? "Downloading “" + radio.state.fetching.title + "”…"
                           : radio.state.active ? "Picking the next song…" : "Nothing queued after this song."
                       color: Theme.muted }
                Item {
                    Layout.fillWidth: true
                    Layout.preferredHeight: page.upcoming.length * (page.rowH + 2)
                    Repeater {
                        model: page.upcoming
                        delegate: QRow {
                            required property var modelData
                            required property int index
                            width: parent.width
                            entry: modelData; k: index
                            z: index === page.dragFrom ? 2 : 1
                            y: index * (page.rowH + 2) + (index === page.dragFrom ? page.dragOffset
                               : page.dragFrom < 0 ? 0
                               : page.dragFrom < page.target && index > page.dragFrom && index <= page.target ? -(page.rowH + 2)
                               : page.dragFrom > page.target && index >= page.target && index < page.dragFrom ? (page.rowH + 2) : 0)
                            Behavior on y { enabled: index !== page.dragFrom; NumberAnimation { duration: 120 } }
                            onClicked: player.playAt(page.cur + 1 + index)
                        }
                    }
                }
                Text { visible: radio.state.active; text: "The radio adds more songs in this mood as you listen."
                       color: Theme.muted; font.pixelSize: 12; Layout.topMargin: 10 }
            }
        }
    }
}
