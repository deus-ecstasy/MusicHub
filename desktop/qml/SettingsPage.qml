import QtQuick
import QtQuick.Controls
import QtQuick.Dialogs
import QtQuick.Layouts

// Settings: folders, Quick download destination, format/quality, temp folder, appearance, engine.
ScrollView {
    id: page
    contentWidth: availableWidth
    clip: true
    readonly property var s: app.settings
    property var detected: ({})
    property var temp: app.tempStats()
    Component.onCompleted: detected = app.detectCloud()

    component Section: Rectangle {
        default property alias content: col.data
        property string title
        property string hint
        Layout.fillWidth: true; Layout.leftMargin: 28; Layout.rightMargin: 28
        implicitHeight: col.implicitHeight + 40
        radius: 18; color: Theme.card
        ColumnLayout {
            id: col
            anchors.fill: parent; anchors.margins: 20
            spacing: 8
            Text { text: title; color: Theme.text; font.pixelSize: 18; font.bold: true }
            Text { visible: hint !== ""; text: hint; color: Theme.muted; font.pixelSize: 13; wrapMode: Text.WordWrap; Layout.fillWidth: true }
        }
    }
    component Segments: Row {
        property var options: []        // [[key, label], …]
        property string value
        property bool enabledAll: true
        signal picked(string key)
        spacing: 0
        Repeater {
            model: parent.options
            delegate: Rectangle {
                required property var modelData
                required property int index
                readonly property bool sel: parent.value === modelData[0]
                width: Math.max(92, segText.implicitWidth + 30); height: 36
                radius: 0
                color: sel ? Theme.accent : (segMouse.containsMouse ? Theme.cardHover : "transparent")
                border.width: 1; border.color: Theme.line
                opacity: parent.enabledAll ? 1 : 0.4
                Text { id: segText; anchors.centerIn: parent; text: modelData[1]; color: parent.sel ? "white" : Theme.text; font.pixelSize: 13; font.weight: Font.DemiBold }
                MouseArea { id: segMouse; anchors.fill: parent; hoverEnabled: true; enabled: parent.parent.enabledAll; cursorShape: Qt.PointingHandCursor
                            onClicked: parent.parent.picked(parent.modelData[0]) }
            }
        }
    }
    component Hint: Text { color: Theme.muted; font.pixelSize: 12; wrapMode: Text.WordWrap; Layout.fillWidth: true }

    FolderDialog { id: localPicker; onAccepted: app.setSetting("local_folder", decodeURIComponent(selectedFolder.toString().replace("file:///", ""))) }
    FolderDialog { id: cloudPicker; onAccepted: { app.setSetting("cloud_folder", decodeURIComponent(selectedFolder.toString().replace("file:///", "")))
                                                  if (!page.s.cloud_service) app.setSetting("cloud_service", "Cloud folder") } }

    ColumnLayout {
        width: page.availableWidth
        spacing: 14
        Text { text: "Settings"; color: Theme.text; font.pixelSize: 30; font.bold: true; Layout.leftMargin: 32; Layout.topMargin: 24 }

        Section {
            title: "Music folder on this PC"
            hint: "Kept songs are filed as Folder › Category › Subcategory."
            RowLayout {
                Layout.fillWidth: true
                TextField { id: localField; Layout.fillWidth: true; text: page.s.local_folder || ""
                            onEditingFinished: if (text !== page.s.local_folder) app.setSetting("local_folder", text) }
                Pill { text: "Browse…"; onClicked: localPicker.open() }
            }
        }

        Section {
            title: "Cloud folder"
            hint: "MusicHub saves into the folder your cloud app syncs (OneDrive, Google Drive for desktop, Dropbox, iCloud…) and that app uploads it for you. No passwords are stored in MusicHub."
            RowLayout {
                Layout.fillWidth: true; spacing: 10
                Text { text: "Service"; color: Theme.text; Layout.preferredWidth: 80 }
                ComboBox {
                    id: service
                    Layout.preferredWidth: 240
                    readonly property string saved: page.s.cloud_service || ""
                    model: ["None"].concat(Object.keys(page.detected))
                                   .concat(saved && page.detected[saved] === undefined ? [saved] : [])
                                   .concat(["Custom folder…"])
                    currentIndex: saved ? Math.max(0, model.indexOf(saved)) : 0
                    onActivated: (i) => {
                        const v = model[i]
                        if (v === saved) return
                        if (v === "None") { app.setSetting("cloud_service", ""); app.setSetting("cloud_folder", "") }
                        else if (v === "Custom folder…") { app.setSetting("cloud_service", "Cloud folder"); cloudPicker.open() }
                        else { app.setSetting("cloud_service", v); app.setSetting("cloud_folder", page.detected[v]) }
                    }
                }
                Pill { small: true; text: "Detect again"; onClicked: page.detected = app.detectCloud() }
            }
            RowLayout {
                Layout.fillWidth: true; spacing: 10
                Text { text: "Folder"; color: Theme.text; Layout.preferredWidth: 80 }
                TextField { Layout.fillWidth: true; text: page.s.cloud_folder || ""; placeholderText: "Not set up"
                            onEditingFinished: if (text !== page.s.cloud_folder) app.setSetting("cloud_folder", text) }
                Pill { text: "Browse…"; onClicked: cloudPicker.open() }
            }
            RowLayout {
                Layout.fillWidth: true; spacing: 10
                Text { text: "Subfolder"; color: Theme.text; Layout.preferredWidth: 80 }
                TextField { Layout.preferredWidth: 240; text: page.s.cloud_subfolder || ""
                            onEditingFinished: if (text !== page.s.cloud_subfolder) app.setSetting("cloud_subfolder", text) }
            }
            Hint { visible: Object.keys(page.detected).length === 0
                   text: "No cloud drive apps found on this PC. Install and sign in to one, then press Detect again – or pick any synced folder with Custom folder…" }
        }

        Section {
            title: "Quick download saves to"
            Segments { options: [["ask", "Ask"], ["local", "This PC"], ["cloud", "Cloud"]]; value: page.s.default_destination || "ask"
                       onPicked: (k) => app.setSetting("default_destination", k) }
            Hint { text: page.s.cloud_folder ? "Where Quick download (and ☆ on a temp song) keeps a song." : "No cloud folder yet, so songs are kept on this PC." }
        }

        Section {
            title: "Download format"
            hint: "Used for every song you play (temp folder) and keep."
            Segments { options: app.formats.map(f => [f.key, f.key.toUpperCase()]); value: page.s.default_format || "mp3"
                       onPicked: (k) => app.setSetting("default_format", k) }
            Hint { text: (app.formats.find(f => f.key === page.s.default_format) || {}).label || "" }
            Text { text: "Quality (kbps)"; color: Theme.text; Layout.topMargin: 6 }
            Segments { options: [["320", "320"], ["256", "256"], ["192", "192"], ["128", "128"]]; value: page.s.default_bitrate || "320"
                       enabledAll: (app.formats.find(f => f.key === page.s.default_format) || { lossy: true }).lossy
                       onPicked: (k) => app.setSetting("default_bitrate", k) }
        }

        Section {
            title: "Temp folder"
            hint: "Songs you click (and the radio's picks) download here first, then play. Click Quick download in the player to keep one. It's emptied when you close MusicHub."
            Segments { options: [["pc", "This PC"], ["cloud", "Cloud folder"]]; value: page.s.temp_location || "pc"
                       onPicked: (k) => { if (k === "cloud" && !page.s.cloud_folder) Theme.toast("Choose a cloud folder above first.")
                                          else { app.setSetting("temp_location", k); page.temp = app.tempStats() } } }
            RowLayout {
                Layout.fillWidth: true
                Hint { text: "In " + page.temp.dir + "  –  " + page.temp.count + " song" + (page.temp.count === 1 ? "" : "s") + ", " + page.temp.mb.toFixed(1) + " MB" }
                Pill { small: true; text: "Empty now"; onClicked: { app.clearTemp(); page.temp = app.tempStats() } }
            }
            Text { text: "Songs downloaded ahead"; color: Theme.text; Layout.topMargin: 6 }
            Segments { options: [["1", "1"], ["2", "2"], ["3", "3"], ["4", "4"], ["5", "5"]]
                       value: String(page.s.radio_ahead || 2)
                       onPicked: (k) => app.setSetting("radio_ahead", parseInt(k)) }
            Hint {
                // rough size of a 3½-minute song in the default format
                readonly property int perSong: page.s.default_format === "flac" ? 25 : page.s.default_format === "wav" ? 37
                                               : Math.max(1, Math.floor(parseInt(page.s.default_bitrate || "320") * 210 / 8 / 1024))
                readonly property int count: page.s.radio_ahead || 2
                text: "The radio keeps this many songs ready after the one playing. More means you can skip quickly without waiting, "
                      + "but uses more space: about " + (perSong * count) + " MB (~" + perSong + " MB a song in "
                      + (page.s.default_format || "mp3").toUpperCase() + ")."
            }
        }

        Section {
            title: "Appearance"
            Segments { options: [["dark", "Dark"], ["light", "Light"], ["system", "System"]]; value: page.s.appearance || "dark"
                       onPicked: (k) => app.setSetting("appearance", k) }
        }

        Section {
            title: "Download engine"
            Text { color: Theme.text
                   text: "yt-dlp " + (app.engine.version || "…") + "  •  " + ({ starting: "starting", updating: "updating", ready: "ready", missing: "missing" })[app.engine.status] }
            Hint { visible: !!app.engine.note; text: app.engine.note || "" }
            RowLayout {
                Pill { small: true; text: "Check for updates"; enabled: app.engine.status === "ready"; onClicked: app.updateEngine() }
                BusyIndicator { running: app.engine.status === "updating"; visible: running; implicitWidth: 24; implicitHeight: 24 }
            }
            Hint { text: "Updates automatically once a day. If downloads from a site stop working, check for updates." }
        }

        Section {
            title: "About"
            Text { text: "MusicHub 2.1.1 for Windows  •  C++ / Qt"; color: Theme.text }
            Hint { text: "Keyboard: Space = play/pause, Ctrl+→ / Ctrl+← = next / previous, Ctrl+F = search, Esc = back. Your keyboard's media keys work too, even when MusicHub is in the background." }
            Hint { text: "Only download music you have the right to download." }
        }
        Item { Layout.preferredHeight: 30 }
    }
}
