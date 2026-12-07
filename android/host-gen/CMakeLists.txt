cmake_minimum_required(VERSION 3.20)
project(aseprite_host_gen LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_RUNTIME_OUTPUT_DIRECTORY "${CMAKE_BINARY_DIR}/bin")
get_filename_component(ASEPRITE_ROOT "${CMAKE_CURRENT_LIST_DIR}/../.." ABSOLUTE)
set(LAF_LIST_DIR "${ASEPRITE_ROOT}/laf")
set(LAF_BINARY_DIR "${CMAKE_BINARY_DIR}/laf")
set(LAF_WITH_TESTS OFF)
set(TINYXML_LIBRARY tinyxml2)

include_directories(
  "${ASEPRITE_ROOT}/src"
  "${ASEPRITE_ROOT}/third_party/simpleini"
  "${ASEPRITE_ROOT}/third_party/tinyxml2")
add_subdirectory("${ASEPRITE_ROOT}/laf/base" laf/base)
add_subdirectory("${ASEPRITE_ROOT}/third_party/tinyxml2" third_party/tinyxml2)
add_subdirectory("${ASEPRITE_ROOT}/src/cfg" src/cfg)
add_subdirectory("${ASEPRITE_ROOT}/src/gen" src/gen)
