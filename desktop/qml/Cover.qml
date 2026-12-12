import QtQuick
import QtQuick.Effects

// Album art with rounded corners; a neon placeholder shows while it loads or when there's none.
Item {
    id: root
    property url source
    property real radius: 8
    implicitWidth: 48; implicitHeight: 48

    Rectangle {
        anchors.fill: parent
        radius: root.radius
        gradient: Gradient {
            orientation: Gradient.Horizontal
            GradientStop { position: 0; color: "#2E1F66" }
            GradientStop { position: 0.6; color: Theme.accent }
            GradientStop { position: 1; color: Theme.neon }
        }
        Icon { anchors.centerIn: parent; name: "note"; size: parent.width * 0.42; color: "#E6FFFFFF" }
    }
    Image {
        id: img
        anchors.fill: parent
        source: root.source
        fillMode: Image.PreserveAspectCrop
        asynchronous: true
        cache: true
        sourceSize: Qt.size(Math.max(64, root.width * 2), Math.max(64, root.height * 2))
        visible: false
    }
    MultiEffect {
        anchors.fill: parent
        source: img
        maskEnabled: true
        maskSource: mask
        visible: img.status === Image.Ready && img.implicitWidth > 0
    }
    Item {
        id: mask
        anchors.fill: parent
        layer.enabled: true
        visible: false
        Rectangle { anchors.fill: parent; radius: root.radius }
    }
}
