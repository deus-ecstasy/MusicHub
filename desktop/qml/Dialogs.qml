import QtQuick
import QtQuick.Controls
import QtQuick.Layouts

// Small dialogs the pages ask for through Theme.ask(kind, data):
//   textInput {title, label, initial, confirm, accept(text)}   confirm {title, text, confirm, accept()}
//   recategorize {paths, done()}   addToPlaylist {paths}   delete {paths, done()}
// plus "Save to: This PC or cloud?" when Quick download is set to Ask.
Item {
    id: root
    property alias textBox: textBox
    property alias confirmBox: confirmBox
    property alias recatBox: recatBox
    property alias addBox: addBox
    property alias keepBox: keepBox

    component Box: Popup {
        id: box
        property string title
        default property alias content: body.data
        parent: Overlay.overlay
        anchors.centerIn: parent
        width: 460
        modal: true
        padding: 22
        background: Rectangle { radius: 18; color: Theme.card; border.width: 1; border.color: Theme.line }
        Overlay.modal: Rectangle { color: "#99000000" }
        ColumnLayout {
            id: body
            width: box.availableWidth
            spacing: 12
            Text { text: box.title; color: Theme.text; font.pixelSize: 19; font.bold: true; wrapMode: Text.WordWrap; Layout.fillWidth: true }
        }
    }
    component Buttons: RowLayout {
        property string confirm: "OK"
        property bool danger: false
        property bool ok: true
        signal accepted()
        signal rejected()
        Layout.fillWidth: true; Layout.topMargin: 6
        Item { Layout.fillWidth: true }
        Pill { text: "Cancel"; onClicked: parent.rejected() }
        Pill { primary: true; fill: parent.danger ? Theme.danger : Theme.accent; text: parent.confirm; enabled: parent.ok; onClicked: parent.accepted() }
    }

    // ------------------------------------------------------------------ text input
    Box {
        id: textBox
        property var args: ({})
        title: args.title || ""
        Text { text: textBox.args.label || ""; color: Theme.muted; font.pixelSize: 13 }
        TextField { id: textField; Layout.fillWidth: true; onAccepted: textButtons.accepted() }
        Buttons {
            id: textButtons
            confirm: textBox.args.confirm || "OK"; ok: textField.text.trim() !== ""
            onAccepted: { if (!ok) return; const f = textBox.args.accept; textBox.close(); if (f) f(textField.text.trim()) }
            onRejected: textBox.close()
        }
        onOpened: { textField.text = args.initial || ""; textField.selectAll(); textField.forceActiveFocus() }
    }

    // ------------------------------------------------------------------ confirm
    Box {
        id: confirmBox
        property var args: ({})
        title: args.title || ""
        Text { text: confirmBox.args.text || ""; color: Theme.muted; font.pixelSize: 14; wrapMode: Text.WordWrap; Layout.fillWidth: true }
        Buttons {
            confirm: confirmBox.args.confirm || "OK"; danger: true
            onAccepted: { const f = confirmBox.args.accept; confirmBox.close(); if (f) f() }
            onRejected: confirmBox.close()
        }
    }

    // ------------------------------------------------------------------ recategorize
    Box {
        id: recatBox
        property var args: ({ paths: [] })
        readonly property var first: (args.paths && args.paths.length) ? (app.tracks.find(t => t.path === args.paths[0]) || {}) : {}
        title: "Recategorize " + (args.paths && args.paths.length > 1 ? args.paths.length + " songs" : "“" + (first.title || "") + "”")
        Text { text: "Now in " + (recatBox.first.category || "") + " › " + (recatBox.first.subcategory || ""); color: Theme.muted; font.pixelSize: 13 }
        Text { text: "Category"; color: Theme.text; font.pixelSize: 13 }
        ComboBox {
            id: rCat; Layout.fillWidth: true; editable: true
            model: Object.keys(app.categories).sort((a, b) => a.localeCompare(b))
            onActivated: (i) => { editText = model[i]; const s = app.categories[editText] || []; if (s.length) rSub.editText = s[0] }
        }
        Text { text: "Subcategory"; color: Theme.text; font.pixelSize: 13 }
        ComboBox { id: rSub; Layout.fillWidth: true; editable: true; model: app.categories[rCat.editText] || []; onActivated: (i) => editText = model[i] }
        Text { text: "Type a new name to make a new category. The files move to the matching folder; playlists follow them."
               color: Theme.muted; font.pixelSize: 11; wrapMode: Text.WordWrap; Layout.fillWidth: true }
        Buttons {
            confirm: "Move"; ok: rCat.editText.trim() !== "" && rSub.editText.trim() !== ""
            onAccepted: { app.recategorize(recatBox.args.paths, rCat.editText.trim(), rSub.editText.trim()); const f = recatBox.args.done; recatBox.close(); if (f) f() }
            onRejected: recatBox.close()
        }
        onOpened: { rCat.editText = first.category || ""; rSub.editText = first.subcategory || "" }
    }

    // ------------------------------------------------------------------ add to playlist
    Box {
        id: addBox
        property var args: ({ paths: [] })
        title: "Add " + (args.paths && args.paths.length > 1 ? args.paths.length + " songs" : "song") + " to playlist"
        ListView {
            Layout.fillWidth: true
            Layout.preferredHeight: Math.min(300, count * 44)
            clip: true
            model: app.playlists
            delegate: Rectangle {
                required property var modelData
                width: ListView.view.width; height: 44; radius: 8
                color: pm.containsMouse ? Theme.cardHover : "transparent"
                RowLayout {
                    anchors.fill: parent; anchors.leftMargin: 10; spacing: 12
                    Icon { name: modelData.favorites ? "star" : "queue"; color: modelData.favorites ? Theme.neon : Theme.muted; size: 20 }
                    Text { text: modelData.name; color: Theme.text; font.pixelSize: 14; Layout.fillWidth: true; elide: Text.ElideRight }
                    Text { text: modelData.count; color: Theme.muted; font.pixelSize: 12; Layout.rightMargin: 10 }
                }
                MouseArea { id: pm; anchors.fill: parent; hoverEnabled: true; cursorShape: Qt.PointingHandCursor
                            onClicked: { app.addToPlaylist(parent.modelData.name, addBox.args.paths); addBox.close() } }
            }
        }
        RowLayout {
            Layout.fillWidth: true
            TextField { id: newName; Layout.fillWidth: true; placeholderText: "New playlist name" }
            Pill { text: "Create & add"; enabled: newName.text.trim() !== ""
                   onClicked: { if (app.createPlaylist(newName.text.trim())) { app.addToPlaylist(newName.text.trim(), addBox.args.paths); addBox.close() } } }
        }
        onOpened: newName.text = ""
    }

    // ------------------------------------------------------------------ keep: PC or cloud?
    Box {
        id: keepBox
        property string songId
        property bool favorite
        title: "Save this song to…"
        RowLayout {
            Layout.fillWidth: true; spacing: 12
            Repeater {
                model: [{ cloud: false, icon: "pc", label: "This PC" }, { cloud: true, icon: "cloud", label: app.settings.cloud_service || "Cloud" }]
                delegate: Rectangle {
                    required property var modelData
                    Layout.fillWidth: true; implicitHeight: 96; radius: 14
                    color: km.containsMouse ? Theme.selected : Theme.cardHover
                    ColumnLayout {
                        anchors.centerIn: parent; spacing: 6
                        Icon { Layout.alignment: Qt.AlignHCenter; name: modelData.icon; color: Theme.accent; size: 32 }
                        Text { Layout.alignment: Qt.AlignHCenter; text: modelData.label; color: Theme.text; font.pixelSize: 15; font.bold: true }
                    }
                    MouseArea { id: km; anchors.fill: parent; hoverEnabled: true; cursorShape: Qt.PointingHandCursor
                                onClicked: { app.keep(keepBox.songId, parent.modelData.cloud, keepBox.favorite); keepBox.close() } }
                }
            }
        }
        Text { text: "Change this in Settings › Quick download saves to."; color: Theme.muted; font.pixelSize: 11 }
    }

    Connections {
        target: Theme
        function onAsk(kind, req) {
            if (kind === "textInput") { textBox.args = req; textBox.open() }
            else if (kind === "confirm") { confirmBox.args = req; confirmBox.open() }
            else if (kind === "recategorize") { recatBox.args = req; recatBox.open() }
            else if (kind === "addToPlaylist") { addBox.args = req; addBox.open() }
            else if (kind === "delete") {
                const n = req.paths.length
                const t = n === 1 ? (app.tracks.find(x => x.path === req.paths[0]) || {}).title : ""
                confirmBox.args = { title: n === 1 ? "Delete “" + t + "”?" : "Delete " + n + " songs?",
                                    text: "The file" + (n === 1 ? " goes" : "s go") + " to the Recycle Bin and " + (n === 1 ? "is" : "are") + " removed from your playlists.",
                                    confirm: "Delete", accept: () => { app.deleteFiles(req.paths); if (req.done) req.done() } }
                confirmBox.open()
            }
        }
    }
    Connections {
        target: app
        function onKeepChoiceRequested(id, favorite) { keepBox.songId = id; keepBox.favorite = favorite; keepBox.open() }
    }
}
