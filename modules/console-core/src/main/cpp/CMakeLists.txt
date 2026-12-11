cmake_minimum_required(VERSION 3.22.1)
project(console_core C CXX ASM)
set(CMAKE_C_STANDARD 11)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)
add_link_options(-Wl,--exclude-libs,ALL)
set(CPP ${CMAKE_CURRENT_SOURCE_DIR})
set(JNI ${CPP})
set(HQX ${JNI}/hqx)
set(HQX_SRC ${HQX}/init.c ${HQX}/hq2x.c ${HQX}/hq4x.c)

# FC / FCEUX driver
file(GLOB_RECURSE FCEUX_SRC CONFIGURE_DEPENDS ${CPP}/fceux/*.c ${CPP}/fceux/*.cpp)
add_library(fceux_obj OBJECT ${FCEUX_SRC})
target_include_directories(fceux_obj PRIVATE ${CPP}/fceux ${CPP}/fceux/boards ${CPP}/fceux/input)
target_compile_definitions(fceux_obj PRIVATE PSS_STYLE=1 HAVE_ASPRINTF LSB_FIRST FRAMESKIP IOAPI_NO_64 _GLIBCXX_USE_WCHAR_T NDEBUG)
target_compile_options(fceux_obj PRIVATE -O2 -w -Wno-error)
add_library(nescore SHARED ${JNI}/bridge.cpp ${JNI}/rom_loader.cpp ${HQX_SRC} $<TARGET_OBJECTS:fceux_obj>)
target_include_directories(nescore PRIVATE ${JNI} ${HQX} ${CPP} ${CPP}/fceux)
target_compile_definitions(nescore PRIVATE PSS_STYLE=1 LSB_FIRST HAVE_ASPRINTF NDEBUG)
target_compile_options(nescore PRIVATE -O2 -fvisibility=hidden -ffunction-sections -fdata-sections -Wno-unused-parameter -Wno-write-strings)
target_link_libraries(nescore log android z)

# SFC / Snes9x
set(S ${CPP}/snes9x)
set(SNES_SRC
 ${S}/filter/snes_ntsc.c ${S}/apu/apu.cpp ${S}/apu/bapu/dsp/sdsp.cpp
 ${S}/apu/bapu/smp/smp.cpp ${S}/apu/bapu/smp/smp_state.cpp
 ${S}/bsx.cpp ${S}/c4.cpp ${S}/c4emu.cpp ${S}/cheats.cpp ${S}/cheats2.cpp
 ${S}/clip.cpp ${S}/conffile.cpp ${S}/controls.cpp ${S}/cpu.cpp ${S}/cpuexec.cpp
 ${S}/cpuops.cpp ${S}/crosshairs.cpp ${S}/dma.cpp ${S}/dsp.cpp ${S}/dsp1.cpp
 ${S}/dsp2.cpp ${S}/dsp3.cpp ${S}/dsp4.cpp ${S}/fxinst.cpp ${S}/fxemu.cpp
 ${S}/gfx.cpp ${S}/globals.cpp ${S}/memmap.cpp ${S}/obc1.cpp ${S}/msu1.cpp
 ${S}/ppu.cpp ${S}/stream.cpp ${S}/sa1.cpp ${S}/sa1cpu.cpp ${S}/screenshot.cpp
 ${S}/sdd1.cpp ${S}/sdd1emu.cpp ${S}/seta.cpp ${S}/seta010.cpp ${S}/seta011.cpp
 ${S}/seta018.cpp ${S}/snapshot.cpp ${S}/snes9x.cpp ${S}/spc7110.cpp ${S}/srtc.cpp
 ${S}/tile.cpp ${S}/tileimpl-n1x1.cpp ${S}/tileimpl-n2x1.cpp ${S}/tileimpl-h2x1.cpp
 ${S}/sha256.cpp ${S}/bml.cpp ${S}/movie.cpp ${S}/fscompat.cpp ${S}/libretro/libretro.cpp)
add_library(snescore SHARED ${SNES_SRC} ${JNI}/snes_bridge.cpp ${JNI}/snes_loader.cpp ${HQX_SRC})
target_include_directories(snescore PRIVATE ${S} ${S}/libretro ${S}/libretro/libretro-common/include ${S}/apu ${S}/apu/bapu ${JNI} ${HQX})
target_compile_definitions(snescore PRIVATE __LIBRETRO__ ANDROID HAVE_STRINGS_H RIGHTSHIFT_IS_SAR NDEBUG)
target_compile_options(snescore PRIVATE -O2 -frtti -fexceptions -fvisibility=hidden -ffunction-sections -fdata-sections -Wno-unused-parameter -Wno-unused-variable -Wno-sign-compare -Wno-write-strings -Wno-deprecated-declarations)
target_link_libraries(snescore log android)

# GB / GBC / GBA / mGBA
set(MGBA_DIR ${CPP}/mgba)
set(LIBMGBA_ONLY ON CACHE BOOL "" FORCE)
set(BINARY_NAME mgba CACHE INTERNAL "")
add_subdirectory(${MGBA_DIR} ${CMAKE_BINARY_DIR}/mgba-build EXCLUDE_FROM_ALL)
add_library(gbacore SHARED ${JNI}/gba_bridge.cpp ${JNI}/gba_loader.cpp ${MGBA_DIR}/src/platform/libretro/libretro.c ${HQX_SRC})
target_include_directories(gbacore PRIVATE ${MGBA_DIR}/include ${MGBA_DIR}/src ${MGBA_DIR}/src/platform/libretro ${CMAKE_BINARY_DIR}/mgba-build/include ${JNI} ${HQX})
target_compile_definitions(gbacore PRIVATE __LIBRETRO__ DISABLE_THREADING MGBA_STANDALONE ENABLE_VFS ENABLE_DIRECTORIES ENABLE_VFS_FD M_CORE_GBA M_CORE_GB ANDROID NDEBUG)
target_compile_options(gbacore PRIVATE -O2 -fvisibility=hidden -ffunction-sections -fdata-sections -Wno-unused-parameter -Wno-unused-variable -Wno-sign-compare -Wno-deprecated-declarations -Wno-cpp)
target_link_libraries(gbacore mgba log android z)

# MD / Genesis Plus GX and PCE / Geargrafx loader shims. Actual licensed
# libretro binaries are packaged separately in jniLibs for the two ARM ABIs.
foreach(pair IN ITEMS "genesicore;genesis" "pcecore;pce")
  list(GET pair 0 target)
  list(GET pair 1 stem)
  add_library(${target} SHARED ${JNI}/${stem}_bridge.cpp ${JNI}/${stem}_loader.cpp ${HQX_SRC})
  target_include_directories(${target} PRIVATE ${JNI} ${JNI}/shared ${HQX})
  target_compile_definitions(${target} PRIVATE __LIBRETRO__ ANDROID NDEBUG)
  target_compile_options(${target} PRIVATE -O2 -fvisibility=hidden -ffunction-sections -fdata-sections -fno-rtti -fno-exceptions -Wno-unused-parameter -Wno-unused-variable -Wno-sign-compare -Wno-write-strings -Wno-deprecated-declarations)
  target_link_libraries(${target} log android dl)
endforeach()
