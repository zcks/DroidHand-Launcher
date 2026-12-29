cmake_minimum_required(VERSION 3.22.1)
project(droidhand_framegen C CXX)

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_C_STANDARD 11)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)

add_subdirectory(thirdparty/dxbc)

set(LSFG_DIR "${CMAKE_CURRENT_SOURCE_DIR}/lsfg")
set(NPU_DIR "${CMAKE_CURRENT_SOURCE_DIR}/npu")
set(LINKERNS_DIR "${CMAKE_CURRENT_SOURCE_DIR}/linkerns")

file(GLOB LSFG_SOURCES CONFIGURE_DEPENDS "${LSFG_DIR}/*.cpp")
file(GLOB NPU_SOURCES "${NPU_DIR}/*.c")
set(ZEROFG_DIR "${CMAKE_CURRENT_SOURCE_DIR}/thirdparty/zerofg")
set(ZEROFG_SOURCES
    "${ZEROFG_DIR}/src/zerofg.cc"
    "${ZEROFG_DIR}/src/df/df_context.cc"
    "${ZEROFG_DIR}/src/hud/hud_layer.cc"
)
set(LINKERNS_SOURCES
    "${LINKERNS_DIR}/android_linker_ns.cpp"
    "${LINKERNS_DIR}/elf_soname_patcher.cpp"
)

set_source_files_properties(${NPU_SOURCES} PROPERTIES COMPILE_OPTIONS "-ffp-contract=off")

set(COMMON_INCLUDES
    ${CMAKE_CURRENT_SOURCE_DIR}
    ${LSFG_DIR}
    ${NPU_DIR}
    ${ZEROFG_DIR}/include
    ${ZEROFG_DIR}/src
    ${ZEROFG_DIR}/shaders/prebuilt/rc3
    ${CMAKE_CURRENT_SOURCE_DIR}/thirdparty/dxbc/include
    ${CMAKE_CURRENT_SOURCE_DIR}/thirdparty/dxbc/include/dxbc
    ${CMAKE_CURRENT_SOURCE_DIR}/thirdparty/dxbc/include/spirv
    ${CMAKE_CURRENT_SOURCE_DIR}/thirdparty/dxbc/include/dxvk
    ${CMAKE_CURRENT_SOURCE_DIR}/thirdparty/dxbc/include/util
)

# Injected into the host process via wrap.<pkg> + LD_PRELOAD.
add_library(dh_fghook SHARED
    dh_fghook.cpp
    zerofg_backend.cpp
    vkp_stubs.cpp
    ${LSFG_SOURCES}
    ${NPU_SOURCES}
    ${ZEROFG_SOURCES}
    ${LINKERNS_SOURCES}
)
target_include_directories(dh_fghook PRIVATE ${COMMON_INCLUDES})
target_compile_definitions(dh_fghook PRIVATE ZFG_DF_DIRECT_RGBA8=1)
target_compile_options(dh_fghook PRIVATE -O2 -fvisibility=hidden -Wno-unused-parameter)
target_link_options(dh_fghook PRIVATE -static-libstdc++ -Wl,--gc-sections)
find_library(log-lib log)
target_link_libraries(dh_fghook PRIVATE dxbc ${log-lib} dl m)

# Loaded by DroidHand itself (JNI) to build caches / NPU params.
add_library(dh_fgprep SHARED
    jni_prep.cpp
    ${LSFG_DIR}/lsfg_dll.cpp
    ${LSFG_DIR}/lsfg_dxbc.cpp
    ${NPU_SOURCES}
    ${LINKERNS_SOURCES}
)
target_include_directories(dh_fgprep PRIVATE ${COMMON_INCLUDES})
target_compile_options(dh_fgprep PRIVATE -O2 -fvisibility=hidden -Wno-unused-parameter)
target_link_options(dh_fgprep PRIVATE -static-libstdc++ -Wl,--gc-sections)
target_link_libraries(dh_fgprep PRIVATE dxbc ${log-lib} dl m)
