cmake_minimum_required(VERSION 3.22.1)
project(musicmetadata LANGUAGES CXX)

set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(BUILD_BINDINGS OFF CACHE BOOL "" FORCE)
set(BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(BUILD_TESTING OFF CACHE BOOL "" FORCE)
set(VISIBILITY_HIDDEN ON CACHE BOOL "" FORCE)
set(WITH_DSF OFF CACHE BOOL "" FORCE)
set(WITH_MOD OFF CACHE BOOL "" FORCE)
set(WITH_SHORTEN OFF CACHE BOOL "" FORCE)
set(WITH_TRUEAUDIO OFF CACHE BOOL "" FORCE)
set(WITH_ZLIB ON CACHE BOOL "" FORCE)
set(TAGLIB_ROOT ${CMAKE_CURRENT_SOURCE_DIR}/../../../../third_party/taglib)
file(GLOB TAGLIB_HEADER_DIRS LIST_DIRECTORIES true "${TAGLIB_ROOT}/taglib/*/")
add_subdirectory(${TAGLIB_ROOT}
  ${CMAKE_CURRENT_BINARY_DIR}/taglib)

add_library(musicmetadata SHARED
  jni_helpers.cpp
  metadata_reader.cpp
  metadata_utils.cpp
  metadata_writer.cpp
  music_metadata_jni.cpp
  remote_io_stream.cpp)
target_compile_features(musicmetadata PRIVATE cxx_std_17)
target_compile_options(tag PRIVATE -ffunction-sections -fdata-sections)
target_compile_options(musicmetadata PRIVATE -ffunction-sections -fdata-sections)
target_include_directories(musicmetadata PRIVATE
  ${TAGLIB_ROOT}/taglib
  ${TAGLIB_HEADER_DIRS})
target_link_libraries(musicmetadata PRIVATE tag)

if(ANDROID)
  target_link_options(musicmetadata PRIVATE -Wl,--gc-sections -Wl,--exclude-libs,ALL)
endif()
