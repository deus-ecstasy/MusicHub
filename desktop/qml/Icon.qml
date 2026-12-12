import QtQuick
import QtQuick.Shapes

// A Material icon drawn from its 24×24 path data (crisp at any size).
Item {
    id: root
    property string name: ""
    property color color: Theme.text
    property real size: 24
    implicitWidth: size; implicitHeight: size
    width: size; height: size

    Shape {
        anchors.centerIn: parent
        width: 24; height: 24
        scale: root.size / 24
        preferredRendererType: Shape.CurveRenderer
        ShapePath {
            strokeWidth: -1
            fillColor: root.color
            PathSvg { path: Theme.icons[root.name] || "" }
        }
    }
}
