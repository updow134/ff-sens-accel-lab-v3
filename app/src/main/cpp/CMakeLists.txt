cmake_minimum_required(VERSION 3.22.1)
project("ffsenslab_jni")

add_library(
    ffsenslab_jni
    SHARED
    jni_bridge.cpp
)

find_library(
    log-lib
    log
)

target_link_libraries(
    ffsenslab_jni
    ${log-lib}
)
