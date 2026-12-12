import QtQuick
import QtQuick.Controls

// Round icon button with a hover circle. Click, and optionally hold (or right-click) for more.
Item {
    id: root
    property string icon: ""
    property color color: Theme.text
    property real size: 40
    property real iconSize: size * 0.55
    property bool filled: false
    property color fillColor: Theme.accent
    property string tip: ""
    property bool busy: false
    signal clicked()
    signal held()
    width: size; height: size
    opacity: enabled ? 1 : 0.4

    Rectangle {
        anchors.fill: parent
        radius: width / 2
        color: root.filled ? root.fillColor : (mouse.containsMouse ? Theme.cardHover : "transparent")
        scale: mouse.pressed ? 0.94 : 1
        Behavior on scale { NumberAnimation { duration: 80 } }
    }
    Icon { anchors.centerIn: parent; name: root.icon; size: root.iconSize; color: root.color; visible: !root.busy }
    BusyIndicator { anchors.centerIn: parent; width: root.iconSize + 6; height: width; running: root.busy; visible: root.busy }
    MouseArea {
        id: mouse
        anchors.fill: parent
        hoverEnabled: true
        acceptedButtons: Qt.LeftButton | Qt.RightButton
        cursorShape: Qt.PointingHandCursor
        onClicked: (m) => m.button === Qt.RightButton ? root.held() : root.clicked()
        onPressAndHold: root.held()
    }
    ToolTip.visible: tip !== "" && mouse.containsMouse
    ToolTip.text: tip
    ToolTip.delay: 600
}
