import QtQuick
import QtQuick.Controls
import QtQuick.Layouts

// Your library: filter, Category › Subcategory chips, Play/Shuffle, multi-select (Ctrl+click), right-click menu.
Item {
    id: page
    property string category: ""
    property string subcategory: ""
    property var selected: ({})
    readonly property var selectedPaths: Object.keys(selected)

    readonly property var cats: {
        const c = {}
        for (const t of app.tracks) {
            if (!c[t.category]) c[t.category] = { count: 0, subs: {} }
            c[t.category].count++
            c[t.category].subs[t.subcategory] = (c[t.category].subs[t.subcategory] || 0) + 1
        }
        return c
    }
    readonly property var shown: {
        const f = filter.text.trim().toLowerCase()
        return app.tracks.filter(t => (!category || t.category === category) && (!subcategory || t.subcategory === subcategory)
            && (!f || [t.title, t.artist, t.album, t.category, t.subcategory].some(x => (x || "").toLowerCase().includes(f))))
    }
    function toggle(path) { const s = Object.assign({}, selected); if (s[path]) delete s[path]; else s[path] = true; selected = s }
    function from() { return category ? "Library › " + category + (subcategory ? " › " + subcategory : "") : "" }

    component Chip: Rectangle {
        property string label
        property bool sel: false
        signal clicked()
        implicitHeight: 32; implicitWidth: chipText.implicitWidth + 26; radius: 16
        color: sel ? Theme.selected : (chipMouse.containsMouse ? Theme.cardHover : "transparent")
        border.width: sel ? 0 : 1; border.color: Theme.line
        Text { id: chipText; anchors.centerIn: parent; text: parent.label; color: Theme.text; font.pixelSize: 13; font.weight: parent.sel ? Font.Bold : Font.Normal }
        MouseArea { id: chipMouse; anchors.fill: parent; hoverEnabled: true; cursorShape: Qt.PointingHandCursor; onClicked: parent.clicked() }
    }

    ColumnLayout {
        anchors.fill: parent
        anchors.leftMargin: 24; anchors.rightMargin: 24; anchors.topMargin: 22
        spacing: 10

        RowLayout {
            Layout.leftMargin: 8
            Text { text: "Library"; color: Theme.text; font.pixelSize: 30; font.bold: true }
            Text { text: "  " + app.tracks.length + " songs"; color: Theme.muted; font.pixelSize: 14; Layout.fillWidth: true }
            BusyIndicator { running: app.scanning; visible: running; implicitWidth: 26; implicitHeight: 26 }
            IconButton { icon: "refresh"; tip: "Rescan your folders"; onClicked: app.rescan() }
        }
        Rectangle {
            Layout.fillWidth: true
            implicitHeight: 42; radius: 21; color: Theme.card
            RowLayout {
                anchors.fill: parent; anchors.leftMargin: 14; anchors.rightMargin: 6
                Icon { name: "search"; color: Theme.muted; size: 20 }
                TextField { id: filter; Layout.fillWidth: true; placeholderText: "Filter songs"; color: Theme.text; background: Item {} }
                IconButton { visible: filter.text !== ""; icon: "close"; size: 30; color: Theme.muted; onClicked: filter.text = "" }
            }
        }
        Flow {
            Layout.fillWidth: true
            spacing: 8
            Chip { label: "All"; sel: page.category === ""; onClicked: { page.category = ""; page.subcategory = "" } }
            Repeater {
                model: Object.keys(page.cats).sort((a, b) => a.localeCompare(b))
                delegate: Chip {
                    required property string modelData
                    label: modelData + "  " + page.cats[modelData].count
                    sel: page.category === modelData
                    onClicked: { page.category = page.category === modelData ? "" : modelData; page.subcategory = "" }
                }
            }
        }
        Flow {
            visible: page.category !== "" && !!page.cats[page.category]
            Layout.fillWidth: true
            spacing: 8
            Chip { label: "All " + page.category; sel: page.subcategory === ""; onClicked: page.subcategory = "" }
            Repeater {
                model: page.cats[page.category] ? Object.keys(page.cats[page.category].subs).sort((a, b) => a.localeCompare(b)) : []
                delegate: Chip {
                    required property string modelData
                    label: modelData + "  " + page.cats[page.category].subs[modelData]
                    sel: page.subcategory === modelData
                    onClicked: page.subcategory = page.subcategory === modelData ? "" : modelData
                }
            }
        }

        // play buttons, or the selection bar
        RowLayout {
            visible: page.selectedPaths.length === 0
            spacing: 10
            Pill { primary: true; icon: "play"; text: "Play"; enabled: page.shown.length > 0; onClicked: app.play(page.shown.map(t => t.path), 0, false, page.from()) }
            Pill { icon: "shuffle"; text: "Shuffle"; enabled: page.shown.length > 0; onClicked: app.play(page.shown.map(t => t.path), 0, true, page.from()) }
            Text { text: "Ctrl+click to select several songs · right-click for more"; color: Theme.muted; font.pixelSize: 12; Layout.leftMargin: 8 }
        }
        Rectangle {
            visible: page.selectedPaths.length > 0
            Layout.fillWidth: true
            implicitHeight: 48; radius: 14; color: Theme.selected
            RowLayout {
                anchors.fill: parent; anchors.leftMargin: 6; anchors.rightMargin: 8; spacing: 6
                IconButton { icon: "close"; tip: "Clear selection"; onClicked: page.selected = ({}) }
                Text { text: page.selectedPaths.length + " selected"; color: Theme.text; font.bold: true; Layout.fillWidth: true }
                Pill { small: true; icon: "play"; text: "Play"; onClicked: app.play(page.selectedPaths) }
                Pill { small: true; icon: "addQueue"; text: "Queue"; onClicked: page.selectedPaths.forEach(p => app.enqueuePath(p)) }
                Pill { small: true; icon: "folder"; text: "Recategorize"; onClicked: Theme.ask("recategorize", { paths: page.selectedPaths, done: () => page.selected = ({}) }) }
                Pill { small: true; icon: "queue"; text: "Add to playlist"; onClicked: Theme.ask("addToPlaylist", { paths: page.selectedPaths }) }
                Pill { small: true; icon: "trash"; text: "Delete"; onClicked: Theme.ask("delete", { paths: page.selectedPaths, done: () => page.selected = ({}) }) }
            }
        }

        ListView {
            id: list
            Layout.fillWidth: true; Layout.fillHeight: true
            clip: true
            spacing: 1
            model: page.shown
            reuseItems: true
            delegate: LibRow {
                required property var modelData
                required property int index
                width: list.width
                song: modelData
                selected: !!page.selected[modelData.path]
                onPlay: page.selectedPaths.length ? page.toggle(modelData.path) : app.play(page.shown.map(t => t.path), index, false, page.from())
                onToggleSelect: page.toggle(modelData.path)
                onMenu: Theme.libraryMenu(page.selected[modelData.path] ? page.selectedPaths : [modelData.path], "")
            }
            ScrollBar.vertical: ScrollBar {}
            Text {
                anchors.centerIn: parent
                visible: list.count === 0 && !app.scanning
                text: app.tracks.length === 0 ? "No songs yet – find one in Search, then Quick download it." : "Nothing matches."
                color: Theme.muted; font.pixelSize: 15
            }
        }
    }
}
