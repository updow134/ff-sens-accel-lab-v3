cmake_minimum_required(VERSION 3.22.1)
project("ffsenslab")

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

find_library(log-lib log)

add_library(
    ffsenslab_native
    SHARED
    src/main/cpp/native_bridge.cpp
)

target_include_directories(ffsenslab_native PRIVATE src/main/cpp)

target_link_libraries(
    ffsenslab_native
    ${log-lib}
)
