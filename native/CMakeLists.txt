# The JNI glue between the app and the PS3 core: ARMSX3's native-lib.cpp, unchanged, built as
# libarmsx3-jni.so. It binds to com.armsx3.core.ARMSX3 and dlopen()s libarmsx3-core.so.
# Built by scripts/build-core.sh with -DARMSX3_DIR=<ARMSX3 checkout>.
cmake_minimum_required(VERSION 3.20)
project(playsurf-jni C CXX)

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)

if(NOT ARMSX3_DIR)
    message(FATAL_ERROR "set ARMSX3_DIR to the ARMSX3 checkout")
endif()
set(UI_CPP ${ARMSX3_DIR}/android/armsx3-ui/app/src/main/cpp)

# custom Vulkan drivers (Turnip on Adreno), loaded by the glue
add_subdirectory(${UI_CPP}/libadrenotools adrenotools)

add_library(armsx3-jni SHARED ${UI_CPP}/native-lib.cpp)
target_compile_options(armsx3-jni PRIVATE -w)
target_link_libraries(armsx3-jni android log adrenotools EGL GLESv2)
