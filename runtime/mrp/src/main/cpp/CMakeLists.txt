cmake_minimum_required(VERSION 3.22.1)
project(mrpbox C)

set(CMAKE_C_STANDARD 11)
set(CMAKE_C_STANDARD_REQUIRED ON)

set(UNICORN_DIR ${CMAKE_CURRENT_SOURCE_DIR}/unicorn)

add_library(unicorn_core STATIC IMPORTED)
set_target_properties(unicorn_core PROPERTIES
        IMPORTED_LOCATION ${UNICORN_DIR}/lib/${ANDROID_ABI}/libunicorn.a)

add_library(mrpbox SHARED
        android_platform.c
        stb_image_impl.c
        core/emulator.c
        core/bridge.c
        core/fileLib.c
        core/network.c
        core/utils.c
        core/rbtree.c
        core/memory.c)

target_include_directories(mrpbox PRIVATE
        ${CMAKE_CURRENT_SOURCE_DIR}
        ${CMAKE_CURRENT_SOURCE_DIR}/core
        ${UNICORN_DIR}/include)

target_compile_definitions(mrpbox PRIVATE MRPBOX)

# Native crash-forensics logging (logcat tag MRPBoxDiag).  Off by default for
# both debug and release builds; enable only for manual crash investigations.
option(MRPBOX_DIAGNOSTICS "Enable verbose MRPBox native diagnostics" OFF)
if (MRPBOX_DIAGNOSTICS)
    target_compile_definitions(mrpbox PRIVATE MRPBOX_DIAGNOSTICS)
endif()

target_compile_options(mrpbox PRIVATE
        -Wall
        -Wno-unused-variable
        -Wno-unused-function
        -Wno-unused-value
        -Wno-implicit-function-declaration
        -Wno-int-conversion
        -Wno-incompatible-pointer-types
        -Wno-pointer-sign
        -Wno-format
        -Wno-return-type)

target_link_libraries(mrpbox
        -Wl,--start-group
        unicorn_core
        -Wl,--end-group
        z
        m
        log
        jnigraphics)

target_link_options(mrpbox PRIVATE
        -Wl,-z,max-page-size=16384
        -Wl,--gc-sections)
