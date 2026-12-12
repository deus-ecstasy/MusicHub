import QtQuick
import QtQuick.Controls
import QtQuick.Layouts

// Hold / right-click a song (or the Quick download button): quick actions + the full download options
// (save to, format, kbps, category › subcategory).
Popup {
    id: menu
    property var track: ({})
    property string tempId: ""
    // options
    property bool cloud: false
    property string format: "mp3"
    property string bitrate: "320"
    readonly property var fmt: app.formats.find(f => f.key === format) || { lossy: true, label: "" }
    readonly property var opts: ({ cloud: cloud, format: format, bitrate: bitrate,
                                    category: catBox.editText, subcategory: subBox.editText })
    readonly property bool reuse: tempId !== "" && app.canReuse(tempId, opts)
    readonly property string libPath: {
        app.tracks; radio.items
        if (tempId) return app.libraryPathFor(tempId)
        const k = app.songKey(track.artist || "", track.title || "")
        const hit = app.tracks.find(t => app.songKey(t.artist, t.title) === k)
        return hit ? hit.path : ""
    }
    readonly property bool fav: libPath !== "" && !!app.favorites[libPath]
    readonly property bool kept: tempId !== "" && !!radio.items[tempId] && radio.items[tempId].kept

    function openFor(t, id) {
        track = t; tempId = id || ""
        cloud = (app.settings.default_destination === "cloud") && !!app.settings.cloud_folder
        format = app.settings.default_format || "mp3"
        bitrate = String(app.settings.default_bitrate || "320")
        const f = app.autoFolder(t)
        catBox.editText = f.category; subBox.editText = f.subcategory
        open()
    }

    parent: Overlay.overlay
    anchors.centerIn: parent
    width: 560
    modal: true
    padding: 0
    background: Rectangle { radius: 18; color: Theme.card; border.width: 1; border.color: Theme.line }
    Overlay.modal: Rectangle { color: "#99000000" }

    component OptRow: RowLayout {
        property string label
        default property alias content: holder.data
        Layout.fillWidth: true
        spacing: 12
        Text { text: parent.label; color: Theme.muted; font.pixelSize: 13; Layout.preferredWidth: 92 }
        RowLayout { id: holder; Layout.fillWidth: true; spacing: 6 }
    }
    component Choice: Rectangle {
        property string label
        property bool sel: false
        property bool allowed: true
        signal picked()
        implicitHeight: 32; implicitWidth: Math.max(54, cText.implicitWidth + 22); radius: 8
        color: sel ? Theme.accent : (cMouse.containsMouse ? Theme.cardHover : "transparent")
        border.width: sel ? 0 : 1; border.color: Theme.line
        opacity: allowed ? 1 : 0.35
        Text { id: cText; anchors.centerIn: parent; text: parent.label; color: parent.sel ? "white" : Theme.text; font.pixelSize: 13; font.weight: Font.DemiBold }
        MouseArea { id: cMouse; anchors.fill: parent; hoverEnabled: true; enabled: parent.allowed; cursorShape: Qt.PointingHandCursor; onClicked: parent.picked() }
    }
    component Action: Rectangle {
        property string icon
        property string label
        property color tint: Theme.text
        signal triggered()
        Layout.fillWidth: true
        implicitHeight: 64; radius: 12
        color: aMouse.containsMouse ? Theme.cardHover : "transparent"
        ColumnLayout {
            anchors.centerIn: parent; spacing: 4
            Icon { Layout.alignment: Qt.AlignHCenter; name: parent.parent.icon; color: parent.parent.tint; size: 22 }
            Text { Layout.alignment: Qt.AlignHCenter; text: parent.parent.label; color: Theme.text; font.pixelSize: 12 }
        }
        MouseArea { id: aMouse; anchors.fill: parent; hoverEnabled: true; cursorShape: Qt.PointingHandCursor; onClicked: parent.triggered() }
    }

    ColumnLayout {
        width: menu.width
        spacing: 0

        // ---- the song
        RowLayout {
            Layout.fillWidth: true; Layout.margins: 20
            spacing: 14
            Cover { width: 64; height: 64; radius: 10; source: menu.track.thumbUrl || menu.track.artworkUrl || "" }
            ColumnLayout {
                Layout.fillWidth: true; spacing: 2
                MarqueeText { Layout.fillWidth: true; text: menu.track.title || ""; font.pixelSize: 18; font.bold: true }
                MarqueeText { Layout.fillWidth: true; text: [menu.track.artist, menu.track.album].filter(x => x).join("  •  "); color: Theme.muted; font.pixelSize: 13 }
            }
            IconButton { icon: "close"; size: 34; color: Theme.muted; onClicked: menu.close() }
        }

        // ---- quick actions
        RowLayout {
            Layout.fillWidth: true; Layout.leftMargin: 12; Layout.rightMargin: 12
            spacing: 4
            Action { visible: menu.tempId === ""; icon: "play"; label: "Play"
                     onTriggered: { app.playTrack(menu.track, ""); menu.close() } }
            Action { visible: menu.tempId === ""; icon: "addQueue"; label: "Add to queue"
                     onTriggered: { app.enqueue(menu.track); menu.close() } }
            Action { icon: menu.fav ? "star" : "starOutline"; tint: menu.fav ? Theme.neon : Theme.text
                     label: menu.fav ? "Unfavorite" : "Favorite"
                     onTriggered: { app.favoriteTrack(menu.track, menu.tempId, menu.opts); menu.close() } }
            Action { icon: "person"; label: "Go to artist"
                     onTriggered: { Theme.openArtist(menu.track.artist); menu.close() } }
        }
        Text {
            visible: !menu.fav && menu.libPath === ""
            Layout.leftMargin: 20; Layout.rightMargin: 20; Layout.topMargin: 2
            text: "Favoriting a song you don't have yet downloads it with the options below."
            color: Theme.muted; font.pixelSize: 11; wrapMode: Text.WordWrap; Layout.fillWidth: true
        }

        Rectangle { Layout.fillWidth: true; Layout.topMargin: 12; height: 1; color: Theme.line }

        // ---- download options
        ColumnLayout {
            Layout.fillWidth: true; Layout.margins: 20
            spacing: 12
            Text { text: menu.kept ? "Already saved – download another copy" : "Download options"; color: Theme.text; font.pixelSize: 16; font.bold: true }

            OptRow {
                label: "Save to"
                Choice { label: "This PC"; sel: !menu.cloud; onPicked: menu.cloud = false }
                Choice { label: app.settings.cloud_service || "Cloud"; sel: menu.cloud; allowed: !!app.settings.cloud_folder; onPicked: menu.cloud = true }
                Text { visible: !app.settings.cloud_folder; text: "Set up a cloud folder in Settings"; color: Theme.muted; font.pixelSize: 11 }
            }
            OptRow {
                label: "Format"
                Repeater {
                    model: app.formats
                    delegate: Choice { required property var modelData; label: modelData.key.toUpperCase(); sel: menu.format === modelData.key
                                       onPicked: menu.format = modelData.key }
                }
            }
            OptRow {
                label: "Quality"
                Repeater {
                    model: ["320", "256", "192", "128"]
                    delegate: Choice { required property string modelData; label: modelData + " kbps"; sel: menu.bitrate === modelData && menu.fmt.lossy
                                       allowed: menu.fmt.lossy; onPicked: menu.bitrate = modelData }
                }
            }
            Text { visible: !menu.fmt.lossy; text: menu.fmt.label + " – lossless, so there's no kbps to choose"; color: Theme.muted; font.pixelSize: 11; Layout.leftMargin: 104 }
            OptRow {
                label: "Category"
                ComboBox {
                    id: catBox
                    Layout.fillWidth: true
                    editable: true
                    model: Object.keys(app.categories).sort((a, b) => a.localeCompare(b))
                    onActivated: (i) => { editText = model[i]; const subs = app.categories[editText] || []; if (subs.length && !subs.includes(subBox.editText)) subBox.editText = subs[0] }
                }
            }
            OptRow {
                label: "Subcategory"
                ComboBox {
                    id: subBox
                    Layout.fillWidth: true
                    editable: true
                    model: app.categories[catBox.editText] || []
                    onActivated: (i) => editText = model[i]
                }
            }
            Text {
                Layout.fillWidth: true
                text: "Saves as " + app.savePreview(menu.track, menu.opts)
                color: Theme.muted; font.pixelSize: 11; wrapMode: Text.WrapAnywhere
            }
            RowLayout {
                Layout.fillWidth: true; Layout.topMargin: 4
                Text {
                    Layout.fillWidth: true
                    text: menu.reuse ? "Same format as the song that's playing, so it's copied straight away."
                          : menu.tempId !== "" ? "Different format or quality, so it's downloaded again." : ""
                    color: Theme.muted; font.pixelSize: 11; wrapMode: Text.WordWrap
                }
                Pill { text: "Cancel"; onClicked: menu.close() }
                Pill {
                    primary: true; icon: "download"
                    text: menu.reuse ? "Save" : "Download"
                    enabled: catBox.editText.trim() !== "" && subBox.editText.trim() !== ""
                    onClicked: { app.downloadWith(menu.track, menu.opts, menu.tempId, false); menu.close() }
                }
            }
        }
    }
}
