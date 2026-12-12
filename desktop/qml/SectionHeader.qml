import QtQuick
import QtQuick.Layouts

// A section title with the neon accent bar (Home, artist pages, …).
ColumnLayout {
    property string title: ""
    property string subtitle: ""
    spacing: 0
    RowLayout {
        spacing: 10
        Rectangle {
            width: 4; height: 20; radius: 2
            gradient: Gradient { GradientStop { position: 0; color: Theme.accent } GradientStop { position: 1; color: Theme.neon } }
        }
        Text { text: title; color: Theme.text; font.family: Theme.font; font.pixelSize: 20; font.bold: true }
    }
    Text {
        visible: subtitle !== ""
        text: subtitle; color: Theme.muted; font.family: Theme.font; font.pixelSize: 12
        Layout.leftMargin: 14
    }
}
