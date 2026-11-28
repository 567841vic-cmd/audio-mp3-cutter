cmake_minimum_required(VERSION 3.18.1)
project(mp3lame_jni C)

file(GLOB LAME_SRC ${CMAKE_CURRENT_SOURCE_DIR}/lame/*.c)

add_library(mp3lame_jni SHARED ${LAME_SRC} mp3lame_jni.c)
target_include_directories(mp3lame_jni PRIVATE ${CMAKE_CURRENT_SOURCE_DIR}/lame)
target_compile_definitions(mp3lame_jni PRIVATE HAVE_CONFIG_H=1)
target_compile_options(mp3lame_jni PRIVATE -O2 -w -fno-strict-aliasing)
target_link_libraries(mp3lame_jni m log)
