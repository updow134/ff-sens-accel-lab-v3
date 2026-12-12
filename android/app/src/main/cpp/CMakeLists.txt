cmake_minimum_required(VERSION 3.22.1)
project("ffsensengine")

add_library(ffsensengine SHARED jni_bridge.cpp)
find_library(log-lib log)
target_link_libraries(ffsensengine ${log-lib})
