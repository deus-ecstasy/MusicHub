import QtQuick
import QtQuick.Layouts

// A rounded button: filled (accent) or outlined, with an optional icon.
Rectangle {
    id: root
    property string text: ""
    property string icon: ""
    property bool primary: false
    property color fill: Theme.accent
    property color textColor: primary ? "white" : Theme.text
    property bool small: false
    signal clicked()
    signal held()
    implicitHeight: small ? 32 : 38
    implicitWidth: row.implicitWidth + (small ? 24 : 32)
    radius: height / 2
    color: primary ? (mouse.containsMouse ? Qt.lighter(fill, 1.12) : fill) : (mouse.containsMouse ? Theme.cardHover : "transparent")
    border.width: primary ? 0 : 1
    border.color: Theme.line
    opacity: enabled ? 1 : 0.45
    scale: mouse.pressed ? 0.97 : 1

    RowLayout {
        id: row
        anchors.centerIn: parent
        spacing: 8
        Icon { visible: root.icon !== ""; name: root.icon; size: root.small ? 16 : 18; color: root.textColor }
        Text { text: root.text; color: root.textColor; font.family: Theme.font; font.pixelSize: root.small ? 13 : 14; font.weight: Font.DemiBold }
    }
    MouseArea {
        id: mouse
        anchors.fill: parent
        hoverEnabled: true
        acceptedButtons: Qt.LeftButton | Qt.RightButton
        cursorShape: Qt.PointingHandCursor
        onClicked: (m) => m.button === Qt.RightButton ? root.held() : root.clicked()
        onPressAndHold: root.held()
    }
}
