cmake_minimum_required(VERSION 3.22.1)
project(usbfs_bridge C)

add_library(usbfs_bridge SHARED usbfs_bridge.c)

target_compile_definitions(usbfs_bridge PRIVATE
    USBFS_JNI_CLASS="com/usbanywhere/server/NativeUsbfsBridge"
)

target_compile_options(usbfs_bridge PRIVATE
    -Wall
    -Wextra
    -Werror=implicit-function-declaration
    -O2
)

target_link_options(usbfs_bridge PRIVATE
    "-Wl,-z,max-page-size=16384"
)

find_library(log-lib log)
target_link_libraries(usbfs_bridge ${log-lib})
