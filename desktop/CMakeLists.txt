cmake_minimum_required(VERSION 3.21)
project(MusicHub VERSION 2.1.2 LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

find_package(Qt6 6.5 REQUIRED COMPONENTS Core Gui Network Concurrent Qml Quick QuickControls2 Multimedia Svg)
find_package(taglib CONFIG REQUIRED)
qt_standard_project_setup(REQUIRES 6.5)

# ---- everything except the UI (also used by the tests)
add_library(mhcore STATIC
    src/core.h src/core.cpp
    src/async.h
    src/engine.h src/engine.cpp
    src/songmatch.h src/songmatch.cpp
    src/search.h src/search.cpp
    src/discover.h src/discover.cpp
    src/store.h src/store.cpp
    src/player.h src/player.cpp
    src/radio.h src/radio.cpp
)
target_include_directories(mhcore PUBLIC src)
target_compile_definitions(mhcore PUBLIC TAGLIB_STATIC)
target_link_libraries(mhcore PUBLIC Qt6::Core Qt6::Gui Qt6::Network Qt6::Concurrent Qt6::Quick Qt6::Multimedia TagLib::tag)

# ---- logic tests (console)
add_executable(mhtests src/tests.cpp)
target_link_libraries(mhtests PRIVATE mhcore)
target_compile_definitions(mhtests PRIVATE TESTDATA="${CMAKE_CURRENT_SOURCE_DIR}/../testdata")

if(NOT EXISTS ${CMAKE_CURRENT_SOURCE_DIR}/src/main.cpp)
    return()
endif()

# ---- the app
# The exe icon. windres can't cope with spaces in include paths ("Claude Projects"), so the
# icon resource is compiled by hand from a copy in the build folder.
configure_file(assets/app.ico ${CMAKE_CURRENT_BINARY_DIR}/app.ico COPYONLY)
file(WRITE ${CMAKE_CURRENT_BINARY_DIR}/app_icon.rc "IDI_ICON1 ICON \"app.ico\"\n")
get_filename_component(MINGW_BIN ${CMAKE_CXX_COMPILER} DIRECTORY)
find_program(WINDRES windres HINTS ${MINGW_BIN} REQUIRED)
set(ICON_OBJ ${CMAKE_CURRENT_BINARY_DIR}/app_icon.o)
add_custom_command(OUTPUT ${ICON_OBJ}
    COMMAND ${WINDRES} -O coff -i app_icon.rc -o app_icon.o
    WORKING_DIRECTORY ${CMAKE_CURRENT_BINARY_DIR}
    DEPENDS ${CMAKE_CURRENT_BINARY_DIR}/app.ico ${CMAKE_CURRENT_BINARY_DIR}/app_icon.rc)
set_source_files_properties(${ICON_OBJ} PROPERTIES EXTERNAL_OBJECT TRUE GENERATED TRUE)

# QML files live in qml/ on disk but sit next to the module's qmldir in the resources, so every
# file sees the module's types (and the Theme singleton).
set(QML_FILES
    qml/Main.qml
    qml/Theme.qml
    qml/Sidebar.qml
    qml/PlayerBar.qml
    qml/NowPlaying.qml
    qml/HomePage.qml
    qml/SearchPage.qml
    qml/LibraryPage.qml
    qml/PlaylistsPage.qml
    qml/SettingsPage.qml
    qml/ArtistPage.qml
    qml/QueuePage.qml
    qml/SongMenu.qml
    qml/SongRow.qml
    qml/LibRow.qml
    qml/Cover.qml
    qml/MarqueeText.qml
    qml/IconButton.qml
    qml/Pill.qml
    qml/SectionHeader.qml
    qml/Icon.qml
    qml/Dialogs.qml
)
foreach(f ${QML_FILES})
    get_filename_component(n ${f} NAME)
    set_source_files_properties(${f} PROPERTIES QT_RESOURCE_ALIAS ${n})
endforeach()
set_source_files_properties(qml/Theme.qml PROPERTIES QT_QML_SINGLETON_TYPE TRUE)

qt_add_executable(MusicHub WIN32 src/main.cpp src/app.h src/app.cpp ${ICON_OBJ})
qt_add_qml_module(MusicHub
    URI MusicHub
    VERSION 1.0
    QML_FILES ${QML_FILES}
    RESOURCES assets/logo.png
)
target_link_libraries(MusicHub PRIVATE mhcore Qt6::Qml Qt6::QuickControls2 Qt6::Svg)
