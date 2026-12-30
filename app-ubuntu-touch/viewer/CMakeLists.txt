cmake_minimum_required(VERSION 3.22)
project(mail-html-viewer LANGUAGES CXX)

# Only Qt 6.4 API is used, so a binary built on stock Ubuntu 24.04 runs on newer Qt 6 releases.
find_package(Qt6 6.4 REQUIRED COMPONENTS Core Gui Qml Quick WebEngineCore WebEngineQuick)
qt_standard_project_setup()

qt_add_executable(mail-html-viewer main.cpp)
qt_add_resources(mail-html-viewer "viewer" PREFIX "/" FILES Viewer.qml fit.js)
target_compile_features(mail-html-viewer PRIVATE cxx_std_17)
target_link_libraries(mail-html-viewer PRIVATE
    Qt6::Core Qt6::Gui Qt6::Qml Qt6::Quick Qt6::WebEngineCore Qt6::WebEngineQuick)
install(TARGETS mail-html-viewer RUNTIME DESTINATION .)
