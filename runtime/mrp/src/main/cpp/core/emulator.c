#include "./header/emulator.h"

#include <inttypes.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>

#include "./header/bridge.h"
#include "./header/fileLib.h"
#include "./header/network.h"
#include "./header/memory.h"
#include "./header/utils.h"

#ifdef __EMSCRIPTEN__
#include <emscripten.h>
#endif

#if defined(MRPBOX_DIAGNOSTICS) && defined(__ANDROID__)
#include <android/log.h>
#endif

static uint8_t *mrpMem;  // 模拟器的全部内存
static uint8_t *zeroPage;  // address 0 trampoline: bx lr
static uint8_t *scratchMem;  // sparse zero window for stray UI-table writes
static uc_engine *uc = NULL;
static uint32_t g_heapSize = MEMORY_MANAGER_SIZE;
static char g_startupMrpPath[4096] = "dsm_gm.mrp";
static int g_screenWidth = SCREEN_WIDTH;
static int g_screenHeight = SCREEN_HEIGHT;

void setScreenResolution(int width, int height) {
    if (width < 120) width = 120;
    if (width > 1280) width = 1280;
    if (height < 120) height = 120;
    if (height > 1280) height = 1280;
    g_screenWidth = width;
    g_screenHeight = height;
}

void getScreenResolution(int *width, int *height) {
    if (width != NULL) *width = g_screenWidth;
    if (height != NULL) *height = g_screenHeight;
}

void setMemorySizeMb(int mb) {
    /*
     * The guest mythroad layer asks the platform for a 4 MiB pool during
     * startup.  A heap smaller than that makes mem_get fail and leaves the
     * guest allocator with a NULL base, which surfaces as random memory
     * errors in otherwise working games.  Keep a sane minimum.
     */
    if (mb < 8) mb = 8;
    if (mb > 128) mb = 128;
    g_heapSize = (uint32_t)mb * 1024u * 1024u;
}

uint32_t getMemorySize(void) {
    return g_heapSize;
}

void setStartupMrpPath(const char *path) {
    if (path != NULL && path[0] != '\0') {
        snprintf(g_startupMrpPath, sizeof(g_startupMrpPath), "%s", path);
    } else {
        snprintf(g_startupMrpPath, sizeof(g_startupMrpPath), "%s", "dsm_gm.mrp");
    }
}

// 返回的内存禁止free
#ifdef __EMSCRIPTEN__
EMSCRIPTEN_KEEPALIVE
#endif
void *getMrpMemPtr(uint32_t addr) {
    return mrpMem + (addr - START_ADDRESS);
}

#ifdef __EMSCRIPTEN__
EMSCRIPTEN_KEEPALIVE
#endif
uint32_t toMrpMemAddr(void *ptr) {
    return ((uint8_t *)ptr - mrpMem) + START_ADDRESS;
}

static bool hook_mem_invalid(uc_engine *uc, uc_mem_type type, uint64_t address, int size, int64_t value, void *user_data) {
    return false;
}

void pollNetwork(void) { if (uc) mrpNetworkPoll(uc); }

void stopEmulator(void) {
    my_closeNetwork();
    if (uc) { uc_close(uc); uc=NULL; }
    bridge_close(); mrpCloseFiles();
    free(mrpMem); mrpMem=NULL;
    free(zeroPage); zeroPage=NULL;
    free(scratchMem); scratchMem=NULL;
}

uc_engine *initEmulator() {
    uc_engine *uc;
    uc_err err;
    uc_hook trace;

    err = uc_open(UC_ARCH_ARM, UC_MODE_ARM, &uc);
    if (err) {
        return NULL;
    }

    /*
     * Unicorn's default translation cache is small for titles that unpack
     * several code modules and then run them from the heap.  A larger buffer
     * avoids repeated TB lookups/invalidations (tb_tc_cmp showed up as one of
     * the hottest symbols while a game was idling).
     */
    uc_ctl_set_tcg_buffer_size(uc, 64 * 1024 * 1024);

    /*
     * The stock ARM926 model has no VFP/NEON.  Several later MRP titles were
     * built with hardware floating point enabled and abort with
     * UC_ERR_INSN_INVALID on the first VFP instruction.  Cortex-A15 is a
     * 32-bit ARM model with VFPv4/NEON, which matches those phones.
     */
    uc_err cpuErr = uc_ctl_set_cpu_model(uc, UC_CPU_ARM_CORTEX_A15);
#if defined(MRPBOX_DIAGNOSTICS) && defined(__ANDROID__)
    __android_log_print(ANDROID_LOG_ERROR, "MRPBoxDiag",
                        "cpu model set: %d", (int)cpuErr);
#endif

    uint32_t totalMemory = (uint32_t)(MEMORY_MANAGER_ADDRESS - START_ADDRESS) + g_heapSize;
    mrpMem = malloc(totalMemory);
    if (mrpMem == NULL) {
        goto end;
    }
    memset(mrpMem, 0, totalMemory);
    // unicorn存在BUG，UC_HOOK_MEM_INVALID只能拦截第一次UC_MEM_FETCH_PROT，所以干脆设置成可执行，统一在UC_HOOK_CODE事件中处理
    err = uc_mem_map_ptr(uc, START_ADDRESS, totalMemory, UC_PROT_ALL, mrpMem);
    if (err) {
        goto end;
    }

    /*
     * A few MRP titles keep a stale bitmap pointer in a UI table and write
     * to it after loading reaches 100% (gzssj writes 2 bytes at 0x2A2029C).
     * On a real phone that address happened to be mapped.  Provide a sparse
     * scratch window in the gap above the normal guest heap so such a write
     * cannot abort the whole game.  The low 32 MiB is only added when the
     * configured heap does not already cover it.
     */
    {
        /* Sparse 256 KiB window around the stale bitmap pointer address. */
        uint32_t scratchStart = 0x2A2029Cu & ~0x3FFFFu;
        uint32_t scratchLen = 0x40000u;
        uint32_t heapEnd = START_ADDRESS + totalMemory;
        if (scratchStart >= heapEnd) {
            scratchMem = calloc(scratchLen, 1);
            if (scratchMem != NULL) {
                uc_mem_map_ptr(uc, scratchStart, scratchLen, UC_PROT_ALL, scratchMem);
            }
        }
    }
    initMemoryManager(MEMORY_MANAGER_ADDRESS, g_heapSize);

    /*
     * Some MRP games keep an optional callback (usually an error/printf hook)
     * unset and still call it through a function pointer.  On a real phone
     * address 0 is readable, so the call returns instead of aborting the
     * process.  Map a single "return" trampoline page at address 0: the ARM
     * instruction there is BX LR, which simply returns to the caller.  This
     * keeps such null callbacks harmless without making large low-memory
     * ranges writable (which confuses games that probe them).
     */
    zeroPage = malloc(4096);
    if (zeroPage != NULL) {
        memset(zeroPage, 0, 4096);
        /*
         * Address 0 must work in both instruction sets:
         *  - Thumb: 0x4770 = bx lr at offset 0.
         *  - ARM:   the same halfword makes 0xE1A04770 (ror r4, r0, r7),
         *           a harmless instruction, followed by bx lr at offset 4.
         */
        ((uint16_t *)zeroPage)[0] = 0x4770u;      /* thumb: bx lr */
        ((uint16_t *)zeroPage)[1] = 0xE1A0u;      /* arm high half */
        ((uint32_t *)zeroPage)[1] = 0xE12FFF1Eu;  /* arm: bx lr */
        uc_mem_map_ptr(uc, 0, 4096, UC_PROT_ALL, zeroPage);
    }

    err = bridge_init(uc);
    if (err) {
        goto end;
    }

#if 0 
    // 一些游戏检测内存时会去读写0-CODE_ADDRESS地址的值, 不清楚为什么要这样做，如果这块内存没有映射到unicorn会因为无效的内存访问导致程序退出
    // 映射一块内存后那些无法运行的游戏就能打开了，没有深入去研究，先记录在这里
    char *ppp = malloc(CODE_ADDRESS);
    // memset(ppp, 0xFF, CODE_ADDRESS);
    memset(ppp, 0, CODE_ADDRESS);
    uc_mem_map_ptr(uc, 0, CODE_ADDRESS, UC_PROT_ALL, ppp);

    // uc_mem_map(uc, 0, CODE_ADDRESS, UC_PROT_ALL);
    // uc_hook_add(uc, &trace, UC_HOOK_MEM_VALID, hook_mem_valid, NULL, 0, CODE_ADDRESS);
#endif

    uc_hook_add(uc, &trace, UC_HOOK_MEM_INVALID, hook_mem_invalid, NULL, 1, 0, 0);

    // 设置栈
    uint32_t value = STACK_ADDRESS + STACK_SIZE;  // 满递减
    uc_reg_write(uc, UC_ARM_REG_SP, &value);

    return uc;
end:
    uc_close(uc); bridge_close();
    free(mrpMem); mrpMem=NULL; free(zeroPage); zeroPage=NULL;
    free(scratchMem); scratchMem=NULL;
    return NULL;
}

#ifdef __EMSCRIPTEN__
EMSCRIPTEN_KEEPALIVE
int32_t c_event(int32_t code, int32_t p1, int32_t p2) {
    if (uc) {
        return bridge_dsm_mr_event(uc, code, p1, p2);
    }
    return MR_FAILED;
}
#endif

int32_t event(int32_t code, int32_t p1, int32_t p2) {
    if (uc) {
        return bridge_dsm_mr_event(uc, code, p1, p2);
    }
    return MR_FAILED;
}

int32_t timer() {
    if (uc) {
        return bridge_dsm_mr_timer(uc);
    }
    return MR_FAILED;
}

int32_t pauseEmulator() {
    if (uc) {
        return bridge_dsm_mr_pauseApp(uc);
    }
    return MR_FAILED;
}

int32_t resumeEmulator() {
    if (uc) {
        return bridge_dsm_mr_resumeApp(uc);
    }
    return MR_FAILED;
}

/*
 * The Android cfunction.ext is patched so that mr_getScreenInfo() loads the
 * width/height pair from SCREEN_INFO_ADDRESS instead of returning the
 * compile-time 240x320 constants.  The mythroad layer stores the result in
 * mr_screen_w/mr_screen_h, and every internal buffer and clip rectangle uses
 * those variables, so this is what enables 320x480 and other resolutions.
 *
 * The stock web/PC ext ignores this address, which is safe because the code
 * segment itself is much smaller than 0x7F000 bytes.
 */
static void writeScreenInfoToGuest() {
    uint32_t info[3];
    int width = SCREEN_WIDTH;
    int height = SCREEN_HEIGHT;
    getScreenResolution(&width, &height);
    info[0] = (uint32_t)width;
    info[1] = (uint32_t)height;
    info[2] = 16;
    uc_mem_write(uc, SCREEN_INFO_ADDRESS, info, sizeof(info));
}

int32_t loadCode() {
    char *filename = "cfunction.ext";
    int32_t len = my_getLen(filename);
    char *buf = readFile(filename);
    if (buf == NULL) {
        return MR_FAILED;
    }
    if (len<=0 || len>CODE_SIZE) { free(buf); return MR_FAILED; }
    uc_err result=uc_mem_write(uc, CODE_ADDRESS, buf, len);
    free(buf); return result==UC_ERR_OK ? MR_SUCCESS : MR_FAILED;
}

/*
 * The mythroad runtime keeps its own sound switch (mr_soundOn) and refuses to
 * call the platform playSound() while it is zero.  Games that never show the
 * "enable sound?" prompt therefore stay silent.  The switch address is
 * published in the runtime's _mr_c_function_table[106]; find the table by its
 * well-known first two entries (asm_mr_malloc/asm_mr_free) and turn sound on.
 * The host SoundPlayer still honours the per-game mute setting, so this does
 * not make a muted game audible.
 */
uint32_t g_guestSoundOnAddr = 0;

static void enableGuestSound(void) {
    uint8_t *mem = getMrpMemPtr(CODE_ADDRESS);
    if (mem == NULL) {
        return;
    }
    /*
     * _mr_c_function_table lives in the runtime's BSS, after the loaded
     * cfunction.ext image (~0x5a000 into the code segment).  Do not match the
     * same pointer pair in the game/module GOTs, which sit much lower.
     */
    uint32_t first = 0x5a000u / 4u;
    uint32_t words = CODE_SIZE / 4u;
    for (uint32_t i = first; i + 2 + 107 <= words; i++) {
        uint32_t *entry = (uint32_t *)(mem + (size_t)i * 4u);
        /*
         * The first few entries are the asm_mr_* interworking stubs emitted
         * 0x40 bytes apart (malloc, free, realloc).  Matching the run instead
         * of two absolute addresses keeps this working when the runtime is
         * rebuilt and the stubs move.
         */
        if (entry[0] < CODE_ADDRESS || entry[0] >= CODE_ADDRESS + CODE_SIZE) {
            continue;
        }
        int chain = 1;
        for (int k = 1; k < 3; k++) {
            if (entry[k] != entry[k - 1] + 0x40u) {
                chain = 0;
                break;
            }
        }
        if (!chain || entry[21] != 0) {
            continue;
        }
        uint32_t soundOn = entry[106];
        if (soundOn < CODE_ADDRESS + 0x5a000u ||
            soundOn >= CODE_ADDRESS + CODE_SIZE) {
            continue;
        }
        uint8_t current = mem[soundOn - CODE_ADDRESS];
        if (current > 1) {
            continue;
        }
        mem[soundOn - CODE_ADDRESS] = 1;
        g_guestSoundOnAddr = soundOn;
#if defined(MRPBOX_DIAGNOSTICS) && defined(__ANDROID__)
        __android_log_print(ANDROID_LOG_ERROR, "MRPBoxDiag",
                            "guest soundOn=%08x table=%08x",
                            soundOn, CODE_ADDRESS + i * 4u);
#endif
        break;
    }
}

int startEmulator() {
    g_guestSoundOnAddr=0;
    uc = initEmulator();
    if (uc == NULL) {
        return MR_FAILED;
    }

    if (loadCode() == MR_FAILED) {
        return MR_FAILED;
    }
    writeScreenInfoToGuest();
    bridge_ext_init(uc);

    if (bridge_dsm_init(uc) == MR_SUCCESS) {
        char *filename = g_startupMrpPath;
        // char *filename = "winmine.mrp";
        char *extName = "start.mr";
        // char *extName = "cfunction.ext";

        if (bridge_dsm_mr_start_dsm(uc, filename, extName, NULL) != MR_SUCCESS) {
            mrpboxRuntimeError("MRP startup failed");
            return MR_FAILED;
        }
        /*
         * Do this *after* the game's start.mr has run: some titles restore
         * their own sound flag during startup and would overwrite the value
         * (the app-level mute still controls the actual audio output).
         */
        if (platformShouldStop()) return MR_FAILED;
        enableGuestSound();
        return MR_SUCCESS;
    }
    return MR_FAILED;
}