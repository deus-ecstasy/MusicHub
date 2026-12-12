import QtQuick

// One line of text that, when it's too long to fit, slowly slides back and forth to reveal
// the whole thing (pausing at each end). Short text just sits still.
Item {
    id: root
    property alias text: label.text
    property alias color: label.color
    property alias font: label.font
    property real speed: 28            // px per second – slow and readable
    implicitHeight: label.implicitHeight
    implicitWidth: label.implicitWidth
    clip: true
    readonly property real overflow: Math.max(0, label.implicitWidth - width)

    Text {
        id: label
        x: 0
        anchors.verticalCenter: parent.verticalCenter
        color: Theme.text
        font.family: Theme.font
        font.pixelSize: 14
        elide: Text.ElideNone
    }

    SequentialAnimation {
        id: anim
        running: root.overflow > 0 && root.visible
        loops: Animation.Infinite
        PauseAnimation { duration: 1800 }
        NumberAnimation { target: label; property: "x"; to: -root.overflow; duration: Math.max(600, root.overflow / root.speed * 1000); easing.type: Easing.Linear }
        PauseAnimation { duration: 1400 }
        NumberAnimation { target: label; property: "x"; to: 0; duration: Math.max(600, root.overflow / root.speed * 1000); easing.type: Easing.Linear }
        onRunningChanged: if (!running) label.x = 0
    }
    onTextChanged: { label.x = 0; if (anim.running) anim.restart() }
}
