#include "./header/bridge.h"

#include <ctype.h>
#include "stb_image.h"
#include <pthread.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>
#include <unistd.h>
#include <zlib.h>

#include "./mythroad/include/dsm.h"
#include "./header/fileLib.h"
#include "./header/memory.h"
#include "./header/emulator.h"
#include "./header/network.h"

#ifdef __EMSCRIPTEN__
#include <emscripten.h>
#endif

#if defined(MRPBOX_DIAGNOSTICS) && defined(__ANDROID__)
/*
 * Crash forensics for native MRP debugging.  This is disabled in every build
 * by default (including debug builds) so the app does not emit MRPBoxDiag
 * logcat output.  Enable it explicitly with the CMake option
 * -DMRPBOX_DIAGNOSTICS=ON when investigating a guest crash.
 */
#include <android/log.h>
#define DIAG_TAG "MRPBoxDiag"
#define DIAG_RING_SIZE 512

/*
 * Per-instruction tracing is invaluable when a title jumps into data, but it
 * costs roughly an order of magnitude of emulation speed.  Keep it off by
 * default even in debug builds: create a file called "mrpbox_trace" in the
 * emulator's working directory (the app's files/ directory) to enable the
 * deep trace for the next run.
 */
static int diag_deep_trace_enabled(void) {
    static int cached = -1;
    if (cached < 0) {
        cached = (access("mrpbox_trace", F_OK) == 0) ? 1 : 0;
    }
    return cached;
}
static struct {
    uint32_t address;
    uint32_t size;
    uint32_t lr;
} g_diagBlocks[DIAG_RING_SIZE];
static volatile uint32_t g_diagBlockCount;

static void diag_hook_block(uc_engine *uc, uint64_t address, uint32_t size, void *user_data) {
    uint32_t index = g_diagBlockCount;
    uint32_t lr = 0;
    uc_reg_read(uc, UC_ARM_REG_LR, &lr);
    g_diagBlocks[index % DIAG_RING_SIZE].address = (uint32_t)address;
    g_diagBlocks[index % DIAG_RING_SIZE].size = size;
    g_diagBlocks[index % DIAG_RING_SIZE].lr = lr;
    g_diagBlockCount = index + 1;
}

#define CODE_RING_SIZE 128
static struct {
    uint32_t address;
    uint32_t lr;
    uint32_t r0;
    uint32_t r1;
} g_diagCode[CODE_RING_SIZE];
static volatile uint32_t g_diagCodeCount;

static bool diag_code_interesting(uint32_t address) {
    return (address >= 0x2d9100 && address < 0x2d9300) ||
           (address >= 0x2f3400 && address < 0x2f8000) ||
           (address >= 0x2d91f8 && address < 0x2d9230);
}

static void diag_hook_code(uc_engine *uc, uint64_t address, uint32_t size, void *user_data) {
    if (g_diagCodeCount < 5) {
        __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG, "code hook hit 0x%08x",
                            (uint32_t)address);
    }
    if (!diag_code_interesting((uint32_t)address)) {
        return;
    }
    uint32_t index = g_diagCodeCount;
    uint32_t lr = 0, r0 = 0, r1 = 0;
    uc_reg_read(uc, UC_ARM_REG_LR, &lr);
    uc_reg_read(uc, UC_ARM_REG_R0, &r0);
    uc_reg_read(uc, UC_ARM_REG_R1, &r1);
    g_diagCode[index % CODE_RING_SIZE].address = (uint32_t)address;
    g_diagCode[index % CODE_RING_SIZE].lr = lr;
    g_diagCode[index % CODE_RING_SIZE].r0 = r0;
    g_diagCode[index % CODE_RING_SIZE].r1 = r1;
    g_diagCodeCount = index + 1;
}

/*
 * Global instruction ring.  UC_HOOK_CODE without a range fires for every
 * executed instruction.  Only PC and LR are recorded (one register read per
 * instruction) so the real game stays fast enough to reach the crash.  When
 * the guest ends up executing data this ring shows the exact branch that
 * jumped there.
 */
#define PC_RING_SIZE 4096
static uint32_t g_pcRing[PC_RING_SIZE];
static uint32_t g_lrRing[PC_RING_SIZE];
static uint8_t g_szRing[PC_RING_SIZE];
static volatile uint32_t g_pcRingCount;

static void diag_hook_pc_ring(uc_engine *uc, uint64_t address, uint32_t size,
                              void *user_data) {
    (void)user_data;
    uint32_t idx = g_pcRingCount;
    uint32_t lr = 0;
    uc_reg_read(uc, UC_ARM_REG_LR, &lr);
    g_pcRing[idx & (PC_RING_SIZE - 1)] = (uint32_t)address;
    g_lrRing[idx & (PC_RING_SIZE - 1)] = lr;
    g_szRing[idx & (PC_RING_SIZE - 1)] = (uint8_t)size;
    g_pcRingCount = idx + 1;
}

static void diag_dump_pc_ring(const char *why) {
    uint32_t total = g_pcRingCount;
    if (total == 0) {
        return;
    }
    uint32_t tail = total < 200 ? total : 200;
    __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                        "pc ring (%s) total=%u tail=%u", why,
                        (unsigned)total, (unsigned)tail);
    for (uint32_t i = 0; i < tail; i++) {
        uint32_t n = total - tail + i;
        uint32_t idx = n & (PC_RING_SIZE - 1);
        __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                            "pc[%u] %08x lr=%08x sz=%u", n, g_pcRing[idx],
                            g_lrRing[idx], (unsigned)g_szRing[idx]);
    }
}

/*
 * Ring of the most recent platform (mr_*) calls: name, arguments and the
 * value returned to the guest.  Dumped when the guest crashes so the API
 * the game depends on at that moment is visible without per-call spam.
 */
#define API_RING_SIZE 256
static struct {
    const char *name;
    uint32_t r0, r1, r2, r3;
    uint32_t ret;
    uint32_t hasRet;
} g_apiRing[API_RING_SIZE];
static volatile uint32_t g_apiRingCount;

/* Platform calls that packed/protected games commonly use to derive keys. */
static bool diag_api_interesting(const char *name) {
    static const char *kNames[] = {
        "rand", "srand", "getDatetime", "getUserInfo", "getTime",
        "get_uptime_ms", "mr_getDatetime", "mr_getUserInfo", "mr_getTime",
        "mr_plat", "mr_platEx", "info", "getHostByName", "mr_registerAPP",
    };
    if (name == NULL) return false;
    for (size_t i = 0; i < sizeof(kNames) / sizeof(kNames[0]); i++) {
        if (strcmp(name, kNames[i]) == 0) return true;
    }
    return false;
}

static void diag_note_api(const char *name, uint32_t r0, uint32_t r1,
                          uint32_t r2, uint32_t r3, uint32_t ret, uint32_t hasRet) {
    uint32_t index = g_apiRingCount;
    g_apiRing[index % API_RING_SIZE].name = name;
    g_apiRing[index % API_RING_SIZE].r0 = r0;
    g_apiRing[index % API_RING_SIZE].r1 = r1;
    g_apiRing[index % API_RING_SIZE].r2 = r2;
    g_apiRing[index % API_RING_SIZE].r3 = r3;
    g_apiRing[index % API_RING_SIZE].ret = ret;
    g_apiRing[index % API_RING_SIZE].hasRet = hasRet;
    g_apiRingCount = index + 1;
}

/*
 * Instruction-level ring for the guest allocator trampoline that the game
 * uses right before the crash (game.ext +0x1bd7c..+0x1be00 in this build).
 * It records SP for every instruction so a stack imbalance is visible even
 * when it happens thousands of instructions before the fault.
 */
#define ALLOC_RING_SIZE 256
static struct {
    uint32_t pc;
    uint32_t sp;
    uint32_t lr;
    uint32_t r0;
    uint32_t insn;
} g_allocRing[ALLOC_RING_SIZE];
static volatile uint32_t g_allocRingCount;

static void diag_hook_alloc_trace(uc_engine *uc, uint64_t address, uint32_t size, void *user_data) {
    (void)size;
    (void)user_data;
    uint32_t index = g_allocRingCount;
    uint32_t sp = 0, lr = 0, r0 = 0, insn = 0;
    uc_reg_read(uc, UC_ARM_REG_SP, &sp);
    uc_reg_read(uc, UC_ARM_REG_LR, &lr);
    uc_reg_read(uc, UC_ARM_REG_R0, &r0);
    uc_mem_read(uc, address, &insn, 4);
    g_allocRing[index % ALLOC_RING_SIZE].pc = (uint32_t)address;
    g_allocRing[index % ALLOC_RING_SIZE].sp = sp;
    g_allocRing[index % ALLOC_RING_SIZE].lr = lr;
    g_allocRing[index % ALLOC_RING_SIZE].r0 = r0;
    g_allocRing[index % ALLOC_RING_SIZE].insn = insn;
    g_allocRingCount = index + 1;
}

/*
 * The guest helper at 0x2f7d70 is entered as
 *     push {r3, lr} ; bl <alloc> ; cmp r0,#0 ; ... ; pop {r3, pc}
 * so SP must be identical at the push and at the pop.  Any drift means the
 * callee failed to restore the stack, which makes pop {r3,pc} return to
 * whatever happens to be there.
 */
static uint32_t g_wrapSpAfterPush;
static void diag_hook_wrap_sp(uc_engine *uc, uint64_t address, uint32_t size, void *user_data) {
    (void)size;
    (void)user_data;
    uint32_t sp = 0;
    uc_reg_read(uc, UC_ARM_REG_SP, &sp);
    if (address == 0x2f7d74) {
        g_wrapSpAfterPush = sp;
    } else if (address == 0x2f7d8c) {
        static int driftLogs = 0;
        if (sp != g_wrapSpAfterPush && driftLogs < 30) {
            uint32_t w0 = 0, w1 = 0, lr = 0;
            uc_mem_read(uc, sp, &w0, 4);
            uc_mem_read(uc, sp + 4, &w1, 4);
            uc_reg_read(uc, UC_ARM_REG_LR, &lr);
            __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                                "wrap SP DRIFT push=%08x pop=%08x delta=%d "
                                "lr=%08x [sp]=%08x [sp+4]=%08x",
                                g_wrapSpAfterPush, sp,
                                (int)(sp - g_wrapSpAfterPush), lr, w0, w1);
            driftLogs++;
        }
    }
}

static void diag_hook_rt_free(uc_engine *uc, uint64_t address, uint32_t size, void *user_data) {
    (void)address;
    (void)size;
    (void)user_data;
    uint32_t p = 0, len = 0, lr = 0, sp = 0;
    uc_reg_read(uc, UC_ARM_REG_R0, &p);
    uc_reg_read(uc, UC_ARM_REG_R1, &len);
    uc_reg_read(uc, UC_ARM_REG_LR, &lr);
    uc_reg_read(uc, UC_ARM_REG_SP, &sp);
    diag_note_api("rt_mr_free", p, len, 0, 0, 0, 1);
    if (len >= 0x10000u || (p >= 0x2db000u && p < 0x370000u)) {
        __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                            "rt_mr_free p=%08x len=%u lr=%08x sp=%08x",
                            p, len, lr, sp);
    }
}

static uint32_t g_lastRtMallocLen;
static void diag_hook_rt_malloc(uc_engine *uc, uint64_t address, uint32_t size, void *user_data) {
    (void)address;
    (void)size;
    (void)user_data;
    uint32_t len = 0;
    uc_reg_read(uc, UC_ARM_REG_R0, &len);
    g_lastRtMallocLen = len;
    if (len >= 0x10000u) {
        uint32_t lr = 0, sp = 0;
        uc_reg_read(uc, UC_ARM_REG_LR, &lr);
        uc_reg_read(uc, UC_ARM_REG_SP, &sp);
        diag_note_api("rt_mr_malloc", len, 0, 0, 0, 0, 1);
        __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                            "rt_mr_malloc len=%u lr=%08x sp=%08x", len, lr, sp);
    }
}

/*
 * The crash is caused by a garbage function pointer at sb+0x124
 * (0x3010c0 in this run).  Trace every write to it so the writer and the
 * value it stores are visible.
 */
static void diag_hook_watch_ptr(uc_engine *uc, uc_mem_type type, uint64_t address,
                                int size, int64_t value, void *user_data) {
    (void)type;
    (void)user_data;
    static int cap = 0;
    static int readCap = 0;
    uint32_t pc = 0, lr = 0;
    uc_reg_read(uc, UC_ARM_REG_PC, &pc);
    uc_reg_read(uc, UC_ARM_REG_LR, &lr);
    if (type == UC_MEM_WRITE) {
        /* Log any write that overlaps the 4-byte hook slot. */
        if (address + (uint64_t)size <= 0x3010c0ull || address > 0x3010c3ull) {
            return;
        }
        if (cap < 80) {
            __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                                "watchW %08x size=%d value=%08x pc=%08x lr=%08x",
                                (uint32_t)address, size, (uint32_t)value, pc, lr);
            cap++;
        }
    } else if (readCap < 150) {
        uint32_t cur = 0;
        if (uc_mem_read(uc, 0x3010c0, &cur, 4) == UC_ERR_OK) {
            __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                                "watchR %08x size=%d val=%08x pc=%08x lr=%08x",
                                (uint32_t)address, size, cur, pc, lr);
            readCap++;
        }
    }
}

/*
 * The fallback allocator path dereferences the pointer stored at the module
 * header slot 0x2db2e0 and then calls the first word of that object.  Watch
 * both cells to see who turns them into data pointers.
 */
static void diag_hook_watch_chain(uc_engine *uc, uc_mem_type type, uint64_t address,
                                  int size, int64_t value, void *user_data) {
    (void)type;
    (void)user_data;
    static int cap = 0;
    if (type != UC_MEM_WRITE) {
        return;
    }
    if (address + (uint64_t)size <= 0x2d027cull || address > 0x2d027full) {
        return;
    }
    if (cap >= 60) {
        return;
    }
    uint32_t pc = 0, lr = 0;
    uc_reg_read(uc, UC_ARM_REG_PC, &pc);
    uc_reg_read(uc, UC_ARM_REG_LR, &lr);
    __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                        "watchC %08x size=%d value=%08x pc=%08x lr=%08x",
                        (uint32_t)address, size, (uint32_t)value, pc, lr);
    cap++;
}

static void diag_hook_watch_code(uc_engine *uc, uc_mem_type type, uint64_t address,
                                 int size, int64_t value, void *user_data) {
    (void)type;
    (void)user_data;
    static int cap = 0;
    if (type != UC_MEM_WRITE || cap >= 60) {
        return;
    }
    uint64_t end = address + (uint64_t)size;
    int hitA = (address <= 0x2f7063ull && end > 0x2f7060ull);
    int hitB = (address <= 0x36ae1bull && end > 0x36ae18ull);
    if (!hitA && !hitB) {
        return;
    }
    uint32_t pc = 0, lr = 0, sp = 0;
    uc_reg_read(uc, UC_ARM_REG_PC, &pc);
    uc_reg_read(uc, UC_ARM_REG_LR, &lr);
    uc_reg_read(uc, UC_ARM_REG_SP, &sp);
    __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                        "watchX %08x size=%d value=%08x pc=%08x lr=%08x sp=%08x",
                        (uint32_t)address, size, (uint32_t)value, pc, lr, sp);
    cap++;
}

static void diag_dump_hex(uc_engine *uc, uint32_t base, int rows);

/*
 * The runtime copies module segments with memcpy(dst=base+r7, src=base+r6,
 * len=r4) at 0xae09c.  One of those copies lands on the game's malloc
 * wrapper (0x2f7060) and replaces it with unrelated code.  Keep a small ring
 * of the most recent calls and dump it when that address is touched.
 */
static void diag_hook_copy(uc_engine *uc, uint64_t address, uint32_t size,
                           void *user_data) {
    (void)address;
    (void)size;
    (void)user_data;
    static struct {
        uint32_t dst, src, len, lr, sp;
    } ring[16];
    static uint32_t count = 0;
    static int dumps = 0;
    uint32_t r0 = 0, r1 = 0, r2 = 0, lr = 0, sp = 0;
    uc_reg_read(uc, UC_ARM_REG_R0, &r0);
    uc_reg_read(uc, UC_ARM_REG_R1, &r1);
    uc_reg_read(uc, UC_ARM_REG_R2, &r2);
    uc_reg_read(uc, UC_ARM_REG_LR, &lr);
    uc_reg_read(uc, UC_ARM_REG_SP, &sp);
    ring[count & 15].dst = r0;
    ring[count & 15].src = r1;
    ring[count & 15].len = r2;
    ring[count & 15].lr = lr;
    ring[count & 15].sp = sp;
    count++;
    if (r0 > 0x2f7064u || r0 + r2 <= 0x2f7060u || dumps >= 3) {
        return;
    }
    dumps++;
    uint32_t n = count < 16 ? count : 16;
    __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                        "copy hit count=%u (oldest first):", (unsigned)count);
    for (uint32_t i = 0; i < n; i++) {
        __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                            "  cp dst=%08x src=%08x len=%u lr=%08x sp=%08x",
                            ring[(count - n + i) & 15].dst, ring[(count - n + i) & 15].src,
                            ring[(count - n + i) & 15].len, ring[(count - n + i) & 15].lr,
                            ring[(count - n + i) & 15].sp);
    }
    diag_dump_hex(uc, r1 & ~3u, 2);
    diag_dump_hex(uc, r0 & ~3u, 2);
}

#endif /* Debug-only crash forensics */

/* Number of block-cache flushes triggered by self-modifying code. */
static volatile uint32_t g_codeFlushes;

/*
 * Self-modifying code support.
 *
 * The game unpacks its own code by writing into the module image while it is
 * already running code from it.  Unicorn caches translated blocks, and the
 * guest then keeps executing the *old* instructions (observed: 0x2f7060 kept
 * running `pop {r4-r7,pc}` long after it had been rewritten to
 * `ldr r0,[pc,#0x24]`, which made the guest jump into resource data).
 *
 * Writes do not drop those blocks reliably, and calling uc_ctl_flush_tb()
 * from inside a hook deadlocks.  So a write only marks the touched 4 KiB page
 * dirty when it actually hits bytes that the guest has executed before
 * (32-byte granularity); when the guest is about to execute a dirty page the
 * emulation is stopped and runCode() flushes the block cache and resumes at
 * that exact address.  The Thumb bit is taken from CPSR because
 * uc_emu_start() selects the instruction set from bit 0 of its begin
 * argument.
 */
#define SMC_PAGE_SHIFT 12
#define SMC_PAGE_COUNT 4096 /* 16 MiB of guest address space */
#define SMC_SLOT_SHIFT 5    /* tracked per 32-byte slot */
#define SMC_SLOT_COUNT (SMC_PAGE_COUNT << (SMC_PAGE_SHIFT - SMC_SLOT_SHIFT))

static uint8_t g_smcDirtyMap[SMC_SLOT_COUNT / 8];
static volatile uint32_t g_smcAnyDirty;
static volatile uint32_t g_smcNeedsFlush;
static volatile uint32_t g_smcStopAddr;
#if defined(MRPBOX_DIAGNOSTICS) && defined(__ANDROID__)
static volatile uint32_t g_smcLastWAddr, g_smcLastWPc, g_smcLastWLr;
#endif

static void smc_mark_dirty(uint32_t address) {
    uint32_t slot = address >> SMC_SLOT_SHIFT;
    if (slot >= SMC_SLOT_COUNT) {
        return;
    }
    g_smcDirtyMap[slot >> 3] |= (uint8_t)(1u << (slot & 7));
    g_smcAnyDirty = 1;
}

/*
 * Host-side writes into guest memory (file reads, struct fills, ...) never
 * reach Unicorn's store checking, so the caller has to mark the pages
 * itself.  smc_mark_dirty_range() does exactly that.
 */
static void smc_mark_dirty_range(uint32_t address, uint32_t length) {
    uint32_t firstSlot, lastSlot, slot;
    if (length == 0) {
        return;
    }
    /* A wrapped (bogus) length would dirty the whole map; just ignore it. */
    if (address + length - 1u < address) {
        return;
    }
    firstSlot = address >> SMC_SLOT_SHIFT;
    lastSlot = (address + length - 1u) >> SMC_SLOT_SHIFT;
    if (firstSlot >= SMC_SLOT_COUNT) {
        return;
    }
    if (lastSlot >= SMC_SLOT_COUNT) {
        lastSlot = SMC_SLOT_COUNT - 1u;
    }
    for (slot = firstSlot; slot <= lastSlot; slot++) {
        g_smcDirtyMap[slot >> 3] |= (uint8_t)(1u << (slot & 7));
    }
    g_smcAnyDirty = 1;
}

static void diag_hook_code_write(uc_engine *uc, uc_mem_type type, uint64_t address,
                                 int size, int64_t value, void *user_data) {
    (void)type;
    (void)value;
    (void)user_data;
    if (type != UC_MEM_WRITE) {
        return;
    }
    uint32_t first = (uint32_t)address;
    uint32_t last = (uint32_t)(address + (uint64_t)(size > 0 ? size - 1 : 0));
    for (uint32_t a = first; ; a = (a | ((1u << SMC_SLOT_SHIFT) - 1u)) + 1u) {
        smc_mark_dirty(a);
        if (a >= last) {
            break;
        }
    }
#if defined(MRPBOX_DIAGNOSTICS) && defined(__ANDROID__)
    if ((uint32_t)address >= 0x2db000u && (uint32_t)address < 0x2dc000u) {
        g_smcLastWAddr = (uint32_t)address;
        uc_reg_read(uc, UC_ARM_REG_PC, &g_smcLastWPc);
        uc_reg_read(uc, UC_ARM_REG_LR, &g_smcLastWLr);
    }
    /*
     * Track writes to the module GOT slot used by the game.ext veneer
     * (sb+0x68).  With a correct resolution it holds memset2; the startup
     * crash happened because the game cleared a 320x480 screen buffer while
     * the runtime had allocated a 240x320 one, so the clear ran into the
     * loaded module.  Keeping the log distinguishes that from a missing
     * import on other titles.
     */
    {
        if (!diag_deep_trace_enabled()) {
            return;
        }
        static int gotWriteLogs = 0;
        uint32_t r9 = 0;
        uc_reg_read(uc, UC_ARM_REG_R9, &r9);
        uint32_t a = (uint32_t)address;
        if (r9 >= 0x10000u && a >= r9 + 0x60u &&
            a + (uint32_t)(size > 0 ? size : 1) <= r9 + 0x70u &&
            gotWriteLogs < 80) {
            uint32_t pc = 0, lr = 0;
            uc_reg_read(uc, UC_ARM_REG_PC, &pc);
            uc_reg_read(uc, UC_ARM_REG_LR, &lr);
            __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                                "gotW addr=%08x size=%d value=%08x pc=%08x lr=%08x sb=%08x",
                                a, size, (uint32_t)value, pc, lr, r9);
            gotWriteLogs++;
        }
        /*
         * cfunction.ext keeps its resource-cache list head at sb+0x1fc+0xc.
         * A first-run resource overflow was seen to replace it with pixel
         * data; log every write in that neighbourhood together with the
         * writer.
         */
        if (r9 >= 0x10000u && a >= r9 + 0x1f0u &&
            a + (uint32_t)(size > 0 ? size : 1) <= r9 + 0x230u) {
            uint32_t pc = 0, lr = 0;
            uc_reg_read(uc, UC_ARM_REG_PC, &pc);
            uc_reg_read(uc, UC_ARM_REG_LR, &lr);
            __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                                "listW addr=%08x size=%d value=%08x pc=%08x lr=%08x sb=%08x",
                                a, size, (uint32_t)value, pc, lr, r9);
        }
    }
#endif
}

/* Fires once per translated block, right before it executes. */
#if defined(MRPBOX_DIAGNOSTICS) && defined(__ANDROID__)
static struct {
    uint32_t address;
    uint32_t word;
} g_blkRing[64];
static volatile uint32_t g_blkRingCount;
#endif

static void diag_hook_block_smc(uc_engine *uc, uint64_t address, uint32_t size,
                                void *user_data) {
    (void)user_data;
#if defined(MRPBOX_DIAGNOSTICS) && defined(__ANDROID__)
    if (address >= 0x2f7000ull && address < 0x2f7100ull) {
        uint32_t idx = g_blkRingCount;
        uint32_t word = 0;
        uc_mem_read(uc, address, &word, 4);
        g_blkRing[idx & 63].address = (uint32_t)address;
        g_blkRing[idx & 63].word = word;
        g_blkRingCount = idx + 1;
    }
#endif
    if (!g_smcAnyDirty) {
        return;
    }
    uint32_t first = (uint32_t)address;
    uint32_t last = first + (size > 0 ? size - 1 : 0);
    int dirty = 0;
    for (uint32_t a = first; ; a = (a | ((1u << SMC_SLOT_SHIFT) - 1u)) + 1u) {
        uint32_t slot = a >> SMC_SLOT_SHIFT;
        if (slot < SMC_SLOT_COUNT &&
            (g_smcDirtyMap[slot >> 3] & (uint8_t)(1u << (slot & 7)))) {
            dirty = 1;
            break;
        }
        if (a >= last) {
            break;
        }
    }
    if (!dirty) {
        return;
    }
    g_smcStopAddr = first;
    g_smcNeedsFlush = 1;
    uc_emu_stop(uc);
}

static void smc_clear_dirty(void) {
    memset(g_smcDirtyMap, 0, sizeof(g_smcDirtyMap));
    g_smcAnyDirty = 0;
}

#if defined(MRPBOX_DIAGNOSTICS) && defined(__ANDROID__)
static void diag_dump_freelist(uc_engine *uc, const char *why);

/* The game.ext veneer at 0x2d45f4 calls *(sb+0x68) (memset2 in this build).
 * Log each call with the live SB so a missing/wrong GOT slot is visible. */
static void diag_hook_veneer(uc_engine *uc, uint64_t address, uint32_t size,
                             void *user_data) {
    (void)size;
    (void)user_data;
    static int veneerLogs = 0;
    if (veneerLogs >= 200) {
        return;
    }
    uint32_t r9 = 0, r0 = 0, r1 = 0, r2 = 0, lr = 0, sp = 0, target = 0;
    uc_reg_read(uc, UC_ARM_REG_R9, &r9);
    uc_reg_read(uc, UC_ARM_REG_R0, &r0);
    uc_reg_read(uc, UC_ARM_REG_R1, &r1);
    uc_reg_read(uc, UC_ARM_REG_R2, &r2);
    uc_reg_read(uc, UC_ARM_REG_LR, &lr);
    uc_reg_read(uc, UC_ARM_REG_SP, &sp);
    if (r9 >= 0x10000) {
        uc_mem_read(uc, r9 + 0x68, &target, 4);
    }
    __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                        "veneer@%08x sb=%08x [sb+68]=%08x r0=%08x r1=%08x "
                        "r2=%08x lr=%08x sp=%08x",
                        (uint32_t)address, r9, target, r0, r1, r2, lr, sp);
    veneerLogs++;
}

/* Ring of calls into the runtime's byte/string helpers; the crash usually
 * follows a memset2() with a bogus length. */
#define MEMCALL_RING_SIZE 48
static struct {
    uint32_t name, r0, r1, r2, r3, lr, sp;
} g_memCallRing[MEMCALL_RING_SIZE];
static volatile uint32_t g_memCallCount;
static void diag_hook_mem_call(uc_engine *uc, uint64_t address, uint32_t size,
                               void *user_data) {
    (void)size;
    uint32_t idx = g_memCallCount;
    uint32_t r0 = 0, r1 = 0, r2 = 0, r3 = 0, lr = 0, sp = 0;
    uc_reg_read(uc, UC_ARM_REG_R0, &r0);
    uc_reg_read(uc, UC_ARM_REG_R1, &r1);
    uc_reg_read(uc, UC_ARM_REG_R2, &r2);
    uc_reg_read(uc, UC_ARM_REG_R3, &r3);
    uc_reg_read(uc, UC_ARM_REG_LR, &lr);
    uc_reg_read(uc, UC_ARM_REG_SP, &sp);
    g_memCallRing[idx % MEMCALL_RING_SIZE].name = (uint32_t)address;
    g_memCallRing[idx % MEMCALL_RING_SIZE].r0 = r0;
    g_memCallRing[idx % MEMCALL_RING_SIZE].r1 = r1;
    g_memCallRing[idx % MEMCALL_RING_SIZE].r2 = r2;
    g_memCallRing[idx % MEMCALL_RING_SIZE].r3 = r3;
    g_memCallRing[idx % MEMCALL_RING_SIZE].lr = lr;
    g_memCallRing[idx % MEMCALL_RING_SIZE].sp = sp;
    g_memCallCount = idx + 1;
    (void)user_data;
}

/* Return point of asm_mr_malloc's "bl mr_malloc": R0 holds the new block. */
static void diag_hook_asm_malloc_ret(uc_engine *uc, uint64_t address, uint32_t size, void *user_data) {
    (void)address;
    (void)size;
    (void)user_data;
    static int cap = 0;
    static int dumpedInside = 0;
    if (cap >= 80) return;
    uint32_t ret = 0;
    uc_reg_read(uc, UC_ARM_REG_R0, &ret);
    if (!dumpedInside && g_lastRtMallocLen < 0x1000u &&
        ret >= 0x2db2bcu && ret < 0x3712c4u) {
        dumpedInside = 1;
        __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                            "allocation %u landed inside module block: %08x",
                            g_lastRtMallocLen, ret);
        diag_dump_freelist(uc, "inside-module");
    }
    if (g_lastRtMallocLen >= 0x10000u ||
        (ret >= 0x2db000u && ret < 0x370000u)) {
        __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                            "asm_mr_malloc len=%u ret=%08x",
                            g_lastRtMallocLen, ret);
        cap++;
    }
}

#define SETTER_RING_SIZE 128
static struct {
    uint32_t i;
    uint32_t r1;
    uint32_t r2;
    uint32_t r3;
    uint32_t src;
    uint32_t txt[2];
} g_diagSetter[SETTER_RING_SIZE];
static volatile uint32_t g_diagSetterCount;

static void diag_hook_setter(uc_engine *uc, uint64_t address, uint32_t size, void *user_data) {
    (void)size;
    (void)user_data;
    if (address != 0x2bfba0) {
        return;
    }
    uint32_t i = 0, r1 = 0, r2 = 0, r3 = 0, sp = 0, src = 0;
    uc_reg_read(uc, UC_ARM_REG_R0, &i);
    uc_reg_read(uc, UC_ARM_REG_R1, &r1);
    uc_reg_read(uc, UC_ARM_REG_R2, &r2);
    uc_reg_read(uc, UC_ARM_REG_R3, &r3);
    uc_reg_read(uc, UC_ARM_REG_SP, &sp);
    uc_mem_read(uc, sp + 0x10, &src, 4);
    uint32_t index = g_diagSetterCount % SETTER_RING_SIZE;
    g_diagSetter[index].i = i;
    g_diagSetter[index].r1 = r1;
    g_diagSetter[index].r2 = r2;
    g_diagSetter[index].r3 = r3;
    g_diagSetter[index].src = src;
    g_diagSetter[index].txt[0] = 0;
    g_diagSetter[index].txt[1] = 0;
    if (src >= 0x10000) {
        uc_mem_read(uc, src, g_diagSetter[index].txt, 8);
    }
    g_diagSetterCount = index + 1;
}

static volatile uint32_t g_diagReadSize;
static void diag_hook_read(uc_engine *uc, uint64_t address, uint32_t size, void *user_data) {
    (void)size;
    (void)user_data;
    if (address == 0x2d1b18) {
        uint32_t f = 0, buf = 0, n = 0;
        uint32_t sb = 0, lr = 0, index = 0, slot = 0;
        uc_reg_read(uc, UC_ARM_REG_R0, &f);
        uc_reg_read(uc, UC_ARM_REG_R1, &buf);
        uc_reg_read(uc, UC_ARM_REG_R2, &n);
        uc_reg_read(uc, UC_ARM_REG_R9, &sb);
        uc_reg_read(uc, UC_ARM_REG_LR, &lr);
        g_diagReadSize = n;
        if (n == 0x2c) {
            uc_mem_read(uc, sb + 8, &index, 4);
            uc_mem_read(uc, sb + 0x1920 + index * 4, &slot, 4);
            __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                                "read enter f=%08x buf=%08x n=%u lr=%08x sb=%08x index=%u slot=%08x",
                                f, buf, n, lr, sb, index, slot);
        }
    } else if (address == 0x2d1b26) {
        if (g_diagReadSize == 0x2c) {
            uint32_t r = 0;
            uc_reg_read(uc, UC_ARM_REG_R0, &r);
            __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                                "read ret=%d", (int)r);
        }
    }
}

static void diag_hook_stream_open(uc_engine *uc, uint64_t address, uint32_t size, void *user_data) {
    (void)size;
    (void)user_data;
    if (address == 0x2c1d28) {
        uint32_t path = 0, lr = 0;
        uc_reg_read(uc, UC_ARM_REG_R0, &path);
        uc_reg_read(uc, UC_ARM_REG_LR, &lr);
        char name[96] = {0};
        if (path >= 0x10000) {
            uc_mem_read(uc, path, name, sizeof(name) - 1);
        }
        __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                            "stream open enter path=%08x name=%s lr=%08x",
                            path, name, lr);
    } else if (address == 0x2c1d44) {
        uint32_t result = 0, sb = 0, index = 0, slot = 0;
        uc_reg_read(uc, UC_ARM_REG_R0, &result);
        uc_reg_read(uc, UC_ARM_REG_R9, &sb);
        uc_mem_read(uc, sb + 8, &index, 4);
        uc_mem_read(uc, sb + 0x1920 + index * 4, &slot, 4);
        __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                            "stream open return result=%d index=%u slot=%08x",
                            (int)result, index, slot);
    }
}

/* Addresses come from the runtime ELF (vmrp.elf). */
#define RT_LG_MEM_FREE   0x000dd080u
#define RT_LG_MEM_LEFT   0x000dd088u
#define RT_LG_MEM_BASE   0x000dd08cu
#define RT_LG_MEM_END    0x000dd090u
#define RT_LG_MEM_LEN    0x000dd094u

static void diag_dump_freelist(uc_engine *uc, const char *why) {
    uint32_t base = 0, len = 0, left = 0, endAddr = 0;
    uc_mem_read(uc, RT_LG_MEM_BASE, &base, 4);
    uc_mem_read(uc, RT_LG_MEM_LEN, &len, 4);
    uc_mem_read(uc, RT_LG_MEM_LEFT, &left, 4);
    uc_mem_read(uc, RT_LG_MEM_END, &endAddr, 4);
    __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                        "freelist(%s) base=%08x len=%u left=%u end=%08x",
                        why, base, len, left, endAddr);
    if (base < 0x10000) {
        return;
    }
    uint32_t next = 0;
    uc_mem_read(uc, RT_LG_MEM_FREE, &next, 4);
    for (int i = 0; i < 400; i++) {
        uint32_t nodeAddr = base + next;
        uint32_t nodeNext = 0, nodeLen = 0;
        if (uc_mem_read(uc, nodeAddr, &nodeNext, 4) != UC_ERR_OK ||
            uc_mem_read(uc, nodeAddr + 4, &nodeLen, 4) != UC_ERR_OK) {
            __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                                "  node[%d] off=%08x unreadable", i, next);
            break;
        }
        __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                            "  node[%d] off=%08x len=%u", i, next, nodeLen);
        if (nodeNext == next || nodeNext >= len || nodeLen == 0) {
            break;
        }
        next = nodeNext;
    }
}

static void diag_dump_hex(uc_engine *uc, uint32_t base, int rows) {
    uint8_t bytes[32];
    char line[3 * 32 + 1];
    for (int row = 0; row < rows; row++) {
        uint32_t addr = base + row * 32;
        if (uc_mem_read(uc, addr, bytes, sizeof(bytes)) != UC_ERR_OK) {
            break;
        }
        int n = 0;
        for (int i = 0; i < 32; i++) {
            n += snprintf(line + n, sizeof(line) - n, "%02x", bytes[i]);
        }
        line[n] = '\0';
        __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG, "code %08x: %s", addr, line);
    }
}

static void diag_find_module(uc_engine *uc, uint32_t addr) {
    static const char kMagic[8] = {'M', 'R', 'P', 'G', 'C', 'M', 'A', 'P'};
    uint8_t sig[8];
    uint32_t limit = addr > 0x100000 ? addr - 0x100000 : 0x10000;
    for (uint32_t p = addr & ~3u; p >= limit && p >= 0x10000; p -= 4) {
        if (uc_mem_read(uc, p, sig, sizeof(sig)) == UC_ERR_OK &&
            memcmp(sig, kMagic, sizeof(sig)) == 0) {
            __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                                "module base=0x%08x offset=0x%x addr=0x%08x",
                                p, addr - p, addr);
            return;
        }
    }
    __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG, "module not found for 0x%08x", addr);
}

static void diag_dump_crash(uc_engine *uc, uint32_t startAddr, uint32_t stopAddr,
                            bool isThumb, uc_err err) {
    uint32_t pc = 0, cpsr = 0, sp = 0, lr = 0;
    uc_reg_read(uc, UC_ARM_REG_PC, &pc);
    uc_reg_read(uc, UC_ARM_REG_CPSR, &cpsr);
    uc_reg_read(uc, UC_ARM_REG_SP, &sp);
    uc_reg_read(uc, UC_ARM_REG_LR, &lr);

        __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                            "crash err=%u start=0x%08x stop=0x%08x thumb=%d "
                        "pc=0x%08x lr=0x%08x sp=0x%08x cpsr=0x%08x "
                        "mem_left=%u mem_top=%u",
                        (unsigned)err, startAddr, stopAddr, isThumb ? 1 : 0,
                        pc, lr, sp, cpsr, (unsigned)LG_mem_left, (unsigned)LG_mem_top);
    for (int i = 0; i <= 12; i++) {
        uint32_t value = 0;
        uc_reg_read(uc, UC_ARM_REG_R0 + i, &value);
        __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG, "r%d=0x%08x", i, value);
    }

    diag_dump_freelist(uc, "crash");
    __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG, "code flushes=%u",
                        (unsigned)g_codeFlushes);
    {
        uint32_t total = g_blkRingCount;
        uint32_t tail = total < 20 ? total : 20;
        __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                            "block ring total=%u", (unsigned)total);
        for (uint32_t i = 0; i < tail; i++) {
            uint32_t n = total - tail + i;
            uint32_t idx = n & 63;
            __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                                "blk[%u] %08x word=%08x", n,
                                g_blkRing[idx].address, g_blkRing[idx].word);
        }
    }
    /* The failing call chain goes through the game's own malloc wrapper. */
    diag_dump_hex(uc, 0x2f7040, 2);
    diag_dump_hex(uc, 0x2d0260, 2);
    diag_dump_hex(uc, 0x36ae00, 2);

    __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                        "module probe: MRPGCMAP at 0x%08x",
                        (unsigned)0x002db2e0u);
    diag_dump_hex(uc, 0x002db2c0, 4);
    diag_dump_hex(uc, 0x002db2e0, 4);

    if (g_allocRingCount > 0) {
        uint32_t totalAlloc = g_allocRingCount;
        uint32_t tailAlloc = totalAlloc < 128 ? totalAlloc : 128;
        __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                            "alloc trace (%u entries, newest last):", tailAlloc);
        for (uint32_t i = 0; i < tailAlloc; i++) {
            uint32_t index = (totalAlloc - tailAlloc + i) % ALLOC_RING_SIZE;
            __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                                "at[%u] pc=%08x sp=%08x lr=%08x r0=%08x insn=%08x",
                                totalAlloc - tailAlloc + i,
                                g_allocRing[index].pc, g_allocRing[index].sp,
                                g_allocRing[index].lr, g_allocRing[index].r0,
                                g_allocRing[index].insn);
        }
    }

    if (g_apiRingCount > 0) {
        uint32_t totalApi = g_apiRingCount;
        uint32_t tailApi = totalApi < API_RING_SIZE ? totalApi : API_RING_SIZE;
        __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                            "platform calls (%u entries, newest last):", tailApi);
        for (uint32_t i = 0; i < tailApi; i++) {
            uint32_t index = (totalApi - tailApi + i) % API_RING_SIZE;
            __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                                "api[%u] %s(%08x,%08x,%08x,%08x) ret=%08x%s",
                                totalApi - tailApi + i,
                                g_apiRing[index].name ? g_apiRing[index].name : "?",
                                g_apiRing[index].r0, g_apiRing[index].r1,
                                g_apiRing[index].r2, g_apiRing[index].r3,
                                g_apiRing[index].ret,
                                g_apiRing[index].hasRet ? "" : " (unimpl)");
        }
    }

    if (g_memCallCount > 0) {
        uint32_t totalMem = g_memCallCount;
        uint32_t tailMem = totalMem < MEMCALL_RING_SIZE ? totalMem : MEMCALL_RING_SIZE;
        __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                            "runtime mem calls (%u entries, newest last):",
                            tailMem);
        for (uint32_t i = 0; i < tailMem; i++) {
            uint32_t index = (totalMem - tailMem + i) % MEMCALL_RING_SIZE;
            __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                                "mem[%u] pc=%08x(%s) r0=%08x r1=%08x r2=%08x "
                                "r3=%08x lr=%08x sp=%08x",
                                totalMem - tailMem + i,
                                g_memCallRing[index].name,
                                g_memCallRing[index].name == 0xaf5c0u ? "memset2" :
                                g_memCallRing[index].name == 0xaf4d8u ? "strcmp2" :
                                g_memCallRing[index].name == 0xaf580u ? "memchr2" :
                                g_memCallRing[index].name == 0xaf5f4u ? "strlen2" : "?",
                                g_memCallRing[index].r0, g_memCallRing[index].r1,
                                g_memCallRing[index].r2, g_memCallRing[index].r3,
                                g_memCallRing[index].lr, g_memCallRing[index].sp);
        }
    }

    if (sp >= 0x10000) {
        uint32_t stack[16];
        if (uc_mem_read(uc, sp, stack, sizeof(stack)) == UC_ERR_OK) {
            for (int i = 0; i < 16; i += 4) {
                __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                                    "sp+%03x: %08x %08x %08x %08x",
                                    i * 4, stack[i], stack[i + 1], stack[i + 2], stack[i + 3]);
            }
        }
    }

    if (pc >= 0x10000) {
        __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG, "fault pc=0x%08x", pc);
        diag_dump_hex(uc, pc & ~3u, 2);
    }

    /* Hex dump around the return address so the call site can be examined. */
    if (lr >= 0x10000) {
        diag_dump_hex(uc, (lr - 32) & ~3u, 2);
    }
    if (g_diagBlockCount > 0) {
        uint32_t total = g_diagBlockCount;
        uint32_t tail = total < 24 ? total : 24;
        char line[24 * 30 + 1];
        int n = 0;
        for (uint32_t i = 0; i < tail; i++) {
            uint32_t index = (total - tail + i) % DIAG_RING_SIZE;
            n += snprintf(line + n, sizeof(line) - n, "%08x/%u/%08x ",
                          g_diagBlocks[index].address, g_diagBlocks[index].size,
                          g_diagBlocks[index].lr);
        }
        line[n] = '\0';
        __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG, "tail blocks: %s", line);
        uint32_t lastBlock = g_diagBlocks[(total - 1) % DIAG_RING_SIZE].address;
        __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                            "last block=0x%08x lr=0x%08x", lastBlock,
                            g_diagBlocks[(total - 1) % DIAG_RING_SIZE].lr);
        diag_dump_hex(uc, lastBlock & ~3u, 4);
    }

    /* Dump the module's GOT around the address used by the failing veneer. */
    {
        uint32_t sb = 0;
        uc_reg_read(uc, UC_ARM_REG_R9, &sb);
        __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG, "sb=0x%08x", sb);
        /* Dump the first GOT/RW words so a never-relocated slot is visible. */
        if (sb >= 0x10000) {
            uint32_t head[24];
            if (uc_mem_read(uc, sb, head, sizeof(head)) == UC_ERR_OK) {
                for (int i = 0; i < 24; i += 4) {
                    __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                                        "sbot+%03x: %08x %08x %08x %08x",
                                        i * 4, head[i], head[i + 1],
                                        head[i + 2], head[i + 3]);
                }
            }
            {
                uint32_t tail[16];
                if (uc_mem_read(uc, sb + 0x1e0, tail, sizeof(tail)) == UC_ERR_OK) {
                    for (int i = 0; i < 16; i += 4) {
                        __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                                            "sbtail+%03x: %08x %08x %08x %08x",
                                            0x1e0 + i * 4, tail[i], tail[i + 1],
                                            tail[i + 2], tail[i + 3]);
                    }
                }
            }
            /* Locate the MRPGCMAP image that owns sb (magic base+4 = CMAP). */
            uint32_t scan = sb & ~3u;
            uint32_t limit = scan > 0x40000u ? scan - 0x40000u : 0x10000u;
            for (; scan >= limit; scan -= 4) {
                uint32_t magic = 0;
                if (uc_mem_read(uc, scan, &magic, 4) == UC_ERR_OK &&
                    magic == 0x50414D43u) { /* "CMAP" at base+4 */
                    uint32_t base = scan - 4;
                    __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                                        "sb module base=0x%08x off=0x%x", base,
                                        sb - base);
                    diag_dump_hex(uc, base - 0x20, 2);
                    diag_dump_hex(uc, base, 2);
                    break;
                }
            }
        }
        /* List every loaded MRPGCMAP image in guest RAM. */
        {
            uint8_t *mem = getMrpMemPtr(START_ADDRESS);
            uint32_t total = (uint32_t)(MEMORY_MANAGER_ADDRESS - START_ADDRESS)
                             + getMemorySize();
            if (mem != NULL) {
                for (uint32_t off = 0; off + 8 <= total; off += 4) {
                    if (memcmp(mem + off + 4, "CMAP", 4) != 0) {
                        continue;
                    }
                    uint32_t base = START_ADDRESS + off;
                    uint32_t head[6];
                    memcpy(head, mem + off, sizeof(head));
                    __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                                        "module @%08x: %08x %08x %08x %08x %08x %08x",
                                        base, head[0], head[1], head[2],
                                        head[3], head[4], head[5]);
                    if (base <= sb && sb < base + 0x100000u) {
                        __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                                            "  ^ sb is inside this image (off=0x%x)",
                                            sb - base);
                    }
                }
            }
        }
        uint32_t got[16];
        if (sb >= 0x10000 && uc_mem_read(uc, sb + 0x100, got, sizeof(got)) == UC_ERR_OK) {
            for (int i = 0; i < 16; i += 4) {
                __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                                    "got+%03x: %08x %08x %08x %08x",
                                    0x100 + i * 4, got[i], got[i + 1], got[i + 2], got[i + 3]);
            }
        }
        uint32_t rw[24];
        if (uc_mem_read(uc, sb + 0x140, rw, sizeof(rw)) == UC_ERR_OK) {
            for (int i = 0; i < 24; i += 4) {
                __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                                    "sb+%03x: %08x %08x %08x %08x",
                                    0x140 + i * 4, rw[i], rw[i + 1], rw[i + 2], rw[i + 3]);
            }
        }
        uint32_t target = got[9];  /* sb+0x124 */
        __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG, "got[0x124]=0x%08x", target);
        if (target >= 0x10000) {
            diag_dump_hex(uc, target & ~3u, 2);
        }

        /*
         * gzssj UI-table setter (game.ext +0xa0c0) reads a signed byte
         * index table and uses it to index several pointer arrays.  Dump the
         * globals and the source buffer when that path faults, so a bad
         * index can be told apart from a bad array entry.
         */
        uint32_t ui = sb + 0x2750;
        uint32_t uiWords[16];
        if (uc_mem_read(uc, ui, uiWords, sizeof(uiWords)) == UC_ERR_OK) {
            for (int i = 0; i < 16; i += 4) {
                __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                                    "ui+%02x: %08x %08x %08x %08x",
                                    i * 4, uiWords[i], uiWords[i + 1],
                                    uiWords[i + 2], uiWords[i + 3]);
            }
            for (int k = 0; k < 4; k++) {
                static const int kOffsets[4] = {0x0c, 0x10, 0x20, 0x34};
                uint32_t base = uiWords[kOffsets[k] / 4];
                if (base >= 0x10000) {
                    uint32_t vals[8];
                    if (uc_mem_read(uc, base, vals, sizeof(vals)) == UC_ERR_OK) {
                        __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                                            "ui[%02x]->%08x: %08x %08x %08x %08x "
                                            "%08x %08x %08x %08x",
                                            kOffsets[k], base,
                                            vals[0], vals[1], vals[2], vals[3],
                                            vals[4], vals[5], vals[6], vals[7]);
                    }
                }
            }
        }
        uint32_t arg8 = 0;
        if (sp >= 0x10000 && uc_mem_read(uc, sp + 0x38, &arg8, 4) == UC_ERR_OK &&
            arg8 >= 0x10000) {
            __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                                "arg8=0x%08x", arg8);
            diag_dump_hex(uc, arg8 & ~3u, 2);
        }

        /* Dump the first row of the string-pointer array and the index table. */
        uint32_t rowsBase = uiWords[0x20 / 4];
        uint32_t row0 = 0;
        if (rowsBase >= 0x10000 &&
            uc_mem_read(uc, rowsBase, &row0, 4) == UC_ERR_OK &&
            row0 >= 0x10000) {
            __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                                "row0=0x%08x", row0);
            diag_dump_hex(uc, row0 & ~3u, 8);
        }
        uint32_t idxBase = uiWords[0x34 / 4];
        if (idxBase >= 0x10000) {
            uint8_t idx[64];
            if (uc_mem_read(uc, idxBase, idx, sizeof(idx)) == UC_ERR_OK) {
                char line[3 * 64 + 1];
                int n = 0;
                for (int i = 0; i < 64; i++) {
                    n += snprintf(line + n, sizeof(line) - n, "%02x", idx[i]);
                }
                line[n] = '\0';
                __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                                    "idx %08x: %s", idxBase, line);
            }
        }
        if (row0 >= 0x10000) {
            uint32_t hdr = 0;
            uc_mem_read(uc, row0 - 4, &hdr, 4);
            __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                                "row0 hdr=%08x", hdr);
            static const int kSlots[6] = {0, 1, 38, 39, 40, 42};
            for (int k = 0; k < 6; k++) {
                uint32_t ptr = 0;
                uc_mem_read(uc, row0 + kSlots[k] * 4, &ptr, 4);
                __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                                    "slot[%d]=%08x", kSlots[k], ptr);
                if (ptr >= 0x10000) {
                    uint8_t str[24];
                    if (uc_mem_read(uc, ptr, str, sizeof(str)) == UC_ERR_OK) {
                        char text[25];
                        memcpy(text, str, 24);
                        text[24] = '\0';
                        __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                                            "slot[%d] text: %s", kSlots[k], text);
                    }
                }
            }
        }

        if (g_diagSetterCount > 0) {
            uint32_t total = g_diagSetterCount;
            uint32_t tail = total < 80 ? total : 80;
            __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                                "setter calls total=%u tail=%u", total, tail);
            for (uint32_t i = 0; i < tail; i++) {
                uint32_t index = (total - tail + i) % SETTER_RING_SIZE;
                __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                                    "set[%u] i=%u r1=%08x r2=%08x r3=%08x "
                                    "src=%08x txt=%08x%08x",
                                    total - tail + i,
                                    g_diagSetter[index].i,
                                    g_diagSetter[index].r1,
                                    g_diagSetter[index].r2,
                                    g_diagSetter[index].r3,
                                    g_diagSetter[index].src,
                                    g_diagSetter[index].txt[0],
                                    g_diagSetter[index].txt[1]);
            }
        }

        /* The module base stores the ext_table pointer (see mrc_extLoad). */
        uint32_t extTable = 0;
        if (uc_mem_read(uc, 0x002db2e0u, &extTable, 4) == UC_ERR_OK) {
            __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                                "module table ptr=0x%08x", extTable);
            uint32_t words[0x248 / 4];
            if (extTable >= 0x10000 &&
                uc_mem_read(uc, extTable, words, sizeof(words)) == UC_ERR_OK) {
                for (int i = 0; i < (int)(sizeof(words) / sizeof(words[0])); i += 4) {
                    __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                                        "ext+%03x: %08x %08x %08x %08x",
                                        i * 4, words[i], words[i + 1], words[i + 2], words[i + 3]);
                }
                __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                                    "mr_malloc entry=0x%08x", words[0]);
                if (words[0] >= 0x10000) {
                    diag_dump_hex(uc, (words[0] & ~1u) & ~3u, 4);
                }
            }
        }
    }

    /* Find the loaded MRPGCMAP module that contains LR / the faulting block. */
    if (lr >= 0x10000) {
        diag_find_module(uc, lr);
    }
    if (g_diagBlockCount > 0) {
        diag_find_module(uc, g_diagBlocks[(g_diagBlockCount - 1) % DIAG_RING_SIZE].address);
    }

    if (g_diagCodeCount > 0) {
        uint32_t totalCode = g_diagCodeCount;
        uint32_t tailCode = totalCode < 32 ? totalCode : 32;
        char codeLine[32 * 40 + 1];
        int n = 0;
        for (uint32_t i = 0; i < tailCode; i++) {
            uint32_t index = (totalCode - tailCode + i) % CODE_RING_SIZE;
            n += snprintf(codeLine + n, sizeof(codeLine) - n,
                          "%08x(lr=%08x,r0=%08x,r1=%08x) ",
                          g_diagCode[index].address, g_diagCode[index].lr,
                          g_diagCode[index].r0, g_diagCode[index].r1);
        }
        codeLine[n] = '\0';
        __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG, "tail code: %s", codeLine);
    }

    uint32_t total = g_diagBlockCount;
    uint32_t count = total < 64 ? total : 64;
    __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                        "last %u translated blocks (oldest first):", count);
    for (uint32_t i = 0; i < count; i++) {
        uint32_t index = (total - count + i) % DIAG_RING_SIZE;
        __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG, "block 0x%08x size=%u lr=0x%08x",
                            g_diagBlocks[index].address, g_diagBlocks[index].size,
                            g_diagBlocks[index].lr);
    }
}
#endif

//////////////////////////////////////////////////////////////////////////////////////////
#define SET_RET_V(ret)                        \
    {                                         \
        uint32_t _v = ret;                    \
        uc_reg_write(uc, UC_ARM_REG_R0, &_v); \
    }
/* These objects live in the 32-bit ARM guest address space. Host pointers
 * must never appear in their layout, including on arm64 Android. */
typedef struct mr_c_function_P_t {
    uint32_t start_of_ER_RW;
    uint32_t ER_RW_Length;
    int32_t ext_type;
    uint32_t mrc_extChunk;
    int32_t stack;
} mr_c_function_P_t;
typedef struct guest_start_t {
    uint32_t filename, ext, entry;
} guest_start_t;
typedef struct guest_dsm_require_funcs_t {
    uint32_t functions[0xcc / 4];
    uint32_t flags;
    uint32_t decodeImage;
} guest_dsm_require_funcs_t;
_Static_assert(sizeof(guest_dsm_require_funcs_t) == 0xd4, "ARM guest DSM table layout");
_Static_assert(sizeof(mr_c_function_P_t) == 20, "ARM guest extension layout");
_Static_assert(sizeof(guest_start_t) == 12, "ARM guest startup layout");
_Static_assert(sizeof(event_t) == 12, "ARM guest event layout");

static void *mr_table;
static uint32_t *g_screenInfoGuest;
static mr_c_function_P_t *mr_c_function_P;
static void *dsm_require_funcs;
static event_t *mr_c_event;  // 用于mrc_event参数传递的内存
static event_t *dsm_event;   // 用于传递真实事件
static guest_start_t *mr_start_dsm_param;
static uint32_t mr_extHelper_addr;

static pthread_mutex_t mutex = PTHREAD_MUTEX_INITIALIZER;

/* Yield at an instruction boundary on the emulation thread. Repeated host
 * smoke runs with wall-clock timeouts observed resume PCs in neighbouring
 * ABI slots; count-based slicing avoids those observed failures. The
 * underlying Unicorn implementation cause has not been established. */
#ifndef MRP_INSTRUCTION_SLICE
#define MRP_INSTRUCTION_SLICE 100000u
#endif

static void runCode(uc_engine *uc, uint32_t startAddr, uint32_t stopAddr, bool isThumb);

////////////////////////////////////////////////////////////////////////////////////////////////////

static void br__mr_c_function_new(BridgeMap *o, uc_engine *uc) {
    // typedef int32 (*T__mr_c_function_new)(MR_C_FUNCTION f, int32 len);
    uint32_t p_f, p_len;
    uc_reg_read(uc, UC_ARM_REG_R0, &p_f);
    uc_reg_read(uc, UC_ARM_REG_R1, &p_len);

    mr_extHelper_addr = p_f;
    mr_c_function_P = my_mallocExt(p_len);
    memset(mr_c_function_P, 0, p_len);

    uint32_t v = toMrpMemAddr(mr_c_function_P);
    uc_mem_write(uc, CODE_ADDRESS + 4, &v, 4);
    SET_RET_V(MR_SUCCESS);
}

static void br_mr_malloc(BridgeMap *o, uc_engine *uc) {
    // typedef void* (*T_mr_malloc)(uint32 len);
    uint32_t len;
    uc_reg_read(uc, UC_ARM_REG_R0, &len);
    void *p = my_mallocExt(len);
#if defined(MRPBOX_DIAGNOSTICS) && defined(__ANDROID__)
    {
        uint32_t lr = 0;
        uc_reg_read(uc, UC_ARM_REG_LR, &lr);
        if (len >= 0x10000u ||
            (p != NULL && toMrpMemAddr(p) >= 0x2db000u && toMrpMemAddr(p) < 0x370000u)) {
            diag_note_api("mr_malloc", len, 0, 0, 0,
                          p ? toMrpMemAddr(p) : 0, 1);
        }
        static int allocLogCount = 0;
        if (len >= 0x14 && len <= 0x240 && allocLogCount < 400) {
            __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                                "malloc len=%u ret=%08x lr=%08x",
                                len, p ? toMrpMemAddr(p) : 0, lr);
            allocLogCount++;
        }
    }
#endif
    if (p) {
        uint32_t ret = toMrpMemAddr(p);
#if defined(MRPBOX_DIAGNOSTICS) && defined(__ANDROID__)
        if (len >= 0x10000u) {
            __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                                "big malloc ret len=%u addr=%08x", len, ret);
        }
#endif
        SET_RET_V(ret);
        return;
    }
    SET_RET_V((uint32_t)NULL);
}

static void br_mr_free(BridgeMap *o, uc_engine *uc) {
    // typedef void  (*T_mr_free)(void* p, uint32 len);
    uint32_t p, len;
    uc_reg_read(uc, UC_ARM_REG_R0, &p);
    uc_reg_read(uc, UC_ARM_REG_R1, &len);
#if defined(MRPBOX_DIAGNOSTICS) && defined(__ANDROID__)
    if (len >= 0x10000u || (p >= 0x2db000u && p < 0x370000u)) {
        diag_note_api("mr_free", p, len, 0, 0, 0, 1);
    }
#endif
    my_freeExt(getMrpMemPtr(p));
}

static void br_mr_realloc(BridgeMap *o, uc_engine *uc) {
    // typedef void* (*T_mr_realloc)(void* p, uint32 oldlen, uint32 len);
    uint32_t p, oldlen, len;
    uc_reg_read(uc, UC_ARM_REG_R0, &p);
    uc_reg_read(uc, UC_ARM_REG_R1, &oldlen);
    uc_reg_read(uc, UC_ARM_REG_R2, &len);
    (void)oldlen;
    if (p == 0) {
        void *block = my_mallocExt(len);
        SET_RET_V(block ? toMrpMemAddr(block) : 0);
        return;
    }
    if (len == 0) {
        my_freeExt(getMrpMemPtr(p));
        SET_RET_V(0);
        return;
    }
    void *block = my_reallocExt(getMrpMemPtr(p), len);
#if defined(MRPBOX_DIAGNOSTICS) && defined(__ANDROID__)
    {
        static int reallocLogCount = 0;
        if (reallocLogCount < 80) {
            __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                                "realloc p=%08x old=%u new=%u ret=%08x",
                                p, oldlen, len,
                                block ? toMrpMemAddr(block) : 0);
            reallocLogCount++;
        }
    }
#endif
    SET_RET_V(block ? toMrpMemAddr(block) : 0);
}

static void br_memcpy(BridgeMap *o, uc_engine *uc) {
    //  void* (*T_memcpy)(void* dst, const void* src, int n);
    uint32_t dst, src, n;
    uc_reg_read(uc, UC_ARM_REG_R0, &dst);
    uc_reg_read(uc, UC_ARM_REG_R1, &src);
    uc_reg_read(uc, UC_ARM_REG_R2, &n);
    memcpy(getMrpMemPtr(dst), getMrpMemPtr(src), n);
    smc_mark_dirty_range(dst, n);
    SET_RET_V(dst);
}

static void br_memset(BridgeMap *o, uc_engine *uc) {
    // void* (*T_memset)(void* s, int c, int n);
    uint32_t dst, value, n;
    uc_reg_read(uc, UC_ARM_REG_R0, &dst);
    uc_reg_read(uc, UC_ARM_REG_R1, &value);
    uc_reg_read(uc, UC_ARM_REG_R2, &n);
    memset(getMrpMemPtr(dst), value, n);
    smc_mark_dirty_range(dst, n);
    SET_RET_V(dst);
}

// 获取参数的工具方法，第一个参数n=0
static uint32_t getArg(uc_engine *uc, uint32_t n) {
    uint32_t v;
    if (n <= 3) {  // 前四个参数直接从寄存器读
        uc_reg_read(uc, UC_ARM_REG_R0 + n, &v);
        return v;
    }

    uint32_t addr;
    uc_reg_read(uc, UC_ARM_REG_SP, &addr);

    addr += (n - 4) * 4;
    uc_mem_read(uc, addr, &v, 4);
    return v;
}

// 实际上mrc_refreshScreen()是调用的这个方法
static void br_mr_drawBitmap(BridgeMap *o, uc_engine *uc) {
    // typedef void (*T_mr_drawBitmap)(uint16* bmp, int16 x, int16 y, uint16 w, uint16 h);
    uint32_t bmp, x, y, w, h;

    uc_reg_read(uc, UC_ARM_REG_R0, &bmp);
    uc_reg_read(uc, UC_ARM_REG_R1, &x);
    uc_reg_read(uc, UC_ARM_REG_R2, &y);
    uc_reg_read(uc, UC_ARM_REG_R3, &w);

    uint32_t sp;
    uc_reg_read(uc, UC_ARM_REG_SP, &sp);
    uc_mem_read(uc, sp, &h, 4);
    guiDrawBitmap(getMrpMemPtr(bmp), x, y, w, h);
}

/*
 * Some EXTs call the platform entry directly instead of using the
 * mythroad wrapper.  Returning MR_FAILED here makes the bridge report an
 * unimplemented function, which stops otherwise working games.
 */
static void br_mr_getScreenInfo(BridgeMap *o, uc_engine *uc) {
    // typedef int32 (*T_mr_getScreenInfo)(mr_screeninfo *info);
    uint32_t p;
    uc_reg_read(uc, UC_ARM_REG_R0, &p);

    int width = SCREEN_WIDTH;
    int height = SCREEN_HEIGHT;
    getScreenResolution(&width, &height);

    if (p != 0) {
        uint32_t info[3] = {(uint32_t)width, (uint32_t)height, 16};
        uc_mem_write(uc, p, info, sizeof(info));
    }
    SET_RET_V(MR_SUCCESS);
}

/*
 * Packed Mrp titles (Plants vs Zombies and friends) store UI graphics in a
 * small ".slg" container:
 *
 *   00 00 EF BB | uint16 width | uint16 height | uint32 gzip_len | gzip data
 *
 * The gzip stream holds raw little-endian RGB565 pixels (width*height*2
 * bytes, sometimes followed by extra metadata that we ignore).  The original
 * platform decodes this format for mr_platEx(3002); stb_image does not know
 * it, which left whole menus black.
 */
static bool decode_slg_to_rgb565(const unsigned char *data, uint32_t len,
                                 uint16_t *out, uint32_t stride,
                                 uint32_t maxWidth, uint32_t maxHeight) {
    if (data == NULL || out == NULL || len < 12) {
        return false;
    }
    if (data[0] != 0 || data[1] != 0 || data[2] != 0xef || data[3] != 0xbb) {
        return false;
    }
    uint32_t sw = (uint32_t)data[4] | ((uint32_t)data[5] << 8);
    uint32_t sh = (uint32_t)data[6] | ((uint32_t)data[7] << 8);
    uint32_t gzLen = (uint32_t)data[8] | ((uint32_t)data[9] << 8)
                   | ((uint32_t)data[10] << 16) | ((uint32_t)data[11] << 24);
    if (sw == 0 || sh == 0 || gzLen == 0 || sw > 4096 || sh > 4096) {
        return false;
    }
    if (stride == 0) {
        stride = sw;
    }
    if (gzLen > len - 12 || (uint64_t)sw * sh * 2u > 64u * 1024u * 1024u) {
        return false;
    }

    uint32_t need = sw * sh * 2u;
    unsigned char *raw = (unsigned char *)malloc(need);
    if (raw == NULL) {
        return false;
    }
    z_stream zs;
    memset(&zs, 0, sizeof(zs));
    if (inflateInit2(&zs, 16 + MAX_WBITS) != Z_OK) {
        free(raw);
        return false;
    }
    zs.next_in = (Bytef *)(uintptr_t)(data + 12);
    zs.avail_in = gzLen;
    zs.next_out = raw;
    zs.avail_out = need;
    int zr = inflate(&zs, Z_FINISH);
    uint32_t got = need - zs.avail_out;
    inflateEnd(&zs);
    if ((zr != Z_STREAM_END && zr != Z_OK && zr != Z_BUF_ERROR) || got == 0) {
        free(raw);
        return false;
    }
    if (got < need) {
        memset(raw + got, 0, need - got);
    }

    uint32_t copyW = sw < maxWidth ? sw : maxWidth;
    uint32_t copyH = sh < maxHeight ? sh : maxHeight;
    for (uint32_t y = 0; y < copyH; y++) {
        memcpy(out + (size_t)y * stride, raw + (size_t)y * sw, copyW * 2u);
    }
    free(raw);
    return true;
}

static void br_decodeImage(BridgeMap *o, uc_engine *uc) {
    /* input points at six 32-bit fields:
     *   [0] image data (or filename when type == 0)
     *   [1] data length
     *   [2] width
     *   [3] height
     *   [4] 0 = filename, 1 = raw image bytes
     *   [5] output RGB565 buffer (width * height * 2 bytes) */
    uint32_t info;
    uc_reg_read(uc, UC_ARM_REG_R0, &info);
    uint32_t f[6] = {0, 0, 0, 0, 0, 0};
    if (info == 0 || uc_mem_read(uc, info, f, sizeof(f)) != UC_ERR_OK) {
        SET_RET_V(MR_FAILED);
        return;
    }
    uint32_t dataPtr = f[0];
    uint32_t dataLen = f[1];
    uint32_t w = f[2];
    uint32_t h = f[3];
    uint32_t type = f[4];
    uint32_t outPtr = f[5];
    if (w == 0 || h == 0 || outPtr == 0 || w > 4096 || h > 4096) {
        SET_RET_V(MR_FAILED);
        return;
    }

    unsigned char *fileBuf = NULL;
    const unsigned char *data = NULL;
    uint32_t len = dataLen;
    const char *fileName = NULL;
    if (type == 0) {
        const char *name = (const char *)getMrpMemPtr(dataPtr);
        fileName = name;
        int flen = my_getLen(name);
        if (flen <= 0) {
            SET_RET_V(MR_FAILED);
            return;
        }
        fileBuf = (unsigned char *)malloc((size_t)flen);
        if (fileBuf == NULL) {
            SET_RET_V(MR_FAILED);
            return;
        }
        int fd = my_open(name, MR_FILE_RDONLY);
        if (fd == 0) {
            free(fileBuf);
            SET_RET_V(MR_FAILED);
            return;
        }
        int got = my_read(fd, fileBuf, (uint32_t)flen);
        my_close(fd);
        if (got <= 0) {
            free(fileBuf);
            SET_RET_V(MR_FAILED);
            return;
        }
        data = fileBuf;
        len = (uint32_t)got;
    } else {
        if (dataPtr == 0 || dataLen == 0) {
            SET_RET_V(MR_FAILED);
            return;
        }
        data = (const unsigned char *)getMrpMemPtr(dataPtr);
    }

    uint16_t *out = (uint16_t *)getMrpMemPtr(outPtr);
    if (out != NULL && decode_slg_to_rgb565(data, len, out, 0, w, h)) {
#if defined(MRPBOX_DIAGNOSTICS) && defined(__ANDROID__)
        __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                            "decodeImage SLG ok req=%ux%u", w, h);
#endif
        free(fileBuf);
        SET_RET_V(MR_SUCCESS);
        return;
    }

    int iw = 0;
    int ih = 0;
    int comp = 0;
#if defined(MRPBOX_DIAGNOSTICS) && defined(__ANDROID__)
    {
        static int decLogs = 0;
        if (decLogs < 120) {
            uint32_t lr = 0;
            uc_reg_read(uc, UC_ARM_REG_LR, &lr);
            __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                                "decodeImage lr=%08x type=%u w=%u h=%u len=%u data=%08x out=%08x name=%s",
                                lr, type, w, h, len, dataPtr, outPtr,
                                fileName ? fileName : "(raw)");
            decLogs++;
        }
    }
#endif
    unsigned char *rgb = stbi_load_from_memory(data, (int)len, &iw, &ih, &comp, 3);
    if (rgb == NULL) {
#if defined(MRPBOX_DIAGNOSTICS) && defined(__ANDROID__)
        {
            char hex[3 * 32 + 1];
            int n = 0;
            for (int i = 0; i < 32; i++) {
                n += snprintf(hex + n, sizeof(hex) - n, "%02x", data[i]);
            }
            int slgCount = 0, jpgCount = 0, gzCount = 0;
            uint32_t slgFirst = 0, jpgFirst = 0, gzFirst = 0;
            for (uint32_t i = 0; i + 4 <= len; i++) {
                if (data[i] == 0 && data[i + 1] == 0 &&
                    data[i + 2] == 0xef && data[i + 3] == 0xbb) {
                    if (slgCount == 0) slgFirst = i;
                    slgCount++;
                } else if (data[i] == 0xff && data[i + 1] == 0xd8 &&
                           data[i + 2] == 0xff) {
                    if (jpgCount == 0) jpgFirst = i;
                    jpgCount++;
                } else if (data[i] == 0x1f && data[i + 1] == 0x8b &&
                           data[i + 2] == 0x08) {
                    if (gzCount == 0) gzFirst = i;
                    gzCount++;
                }
            }
            __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                                "decodeImage FAIL w=%u h=%u len=%u name=%s reason=%s head=%s "
                                "slg=%d@%u jpg=%d@%u gz=%d@%u",
                                w, h, len, fileName ? fileName : "(raw)",
                                stbi_failure_reason(), hex,
                                slgCount, slgFirst, jpgCount, jpgFirst,
                                gzCount, gzFirst);
            static const uint32_t kProbe[] = {0, 12, 0x1000, 0x2000, 0x3000,
                                              0x4000, 0x8000, 0x10000,
                                              0x20000, 0x30000};
            for (size_t pi = 0; pi < sizeof(kProbe) / sizeof(kProbe[0]); pi++) {
                uint32_t off = kProbe[pi];
                if (off + 16 <= len) {
                    char ph[3 * 16 + 1];
                    int pn = 0;
                    for (int i = 0; i < 16; i++) {
                        pn += snprintf(ph + pn, sizeof(ph) - pn, "%02x", data[off + i]);
                    }
                    __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                                        "decodeImage probe +%05x: %s", off, ph);
                }
            }
            if (slgCount > 0 && slgFirst + 12 <= len) {
                uint32_t sw, sh, sl;
                memcpy(&sw, data + slgFirst + 4, 2);
                memcpy(&sh, data + slgFirst + 6, 2);
                memcpy(&sl, data + slgFirst + 8, 4);
                __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                                    "decodeImage slg hdr w=%u h=%u gzlen=%u end=%u",
                                    sw, sh, sl, slgFirst + 12 + sl);
            }
        }
#endif
        free(fileBuf);
        SET_RET_V(MR_FAILED);
        return;
    }
#if defined(MRPBOX_DIAGNOSTICS) && defined(__ANDROID__)
    __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                        "decodeImage OK iw=%d ih=%d comp=%d req=%ux%u name=%s",
                        iw, ih, comp, w, h, fileName ? fileName : "(raw)");
#endif

    if (out != NULL) {
        uint32_t cw = (iw > 0 && (uint32_t)iw < w) ? (uint32_t)iw : w;
        uint32_t ch = (ih > 0 && (uint32_t)ih < h) ? (uint32_t)ih : h;
        for (uint32_t y = 0; y < ch; y++) {
            for (uint32_t x = 0; x < cw; x++) {
                const unsigned char *p = rgb + ((size_t)y * (size_t)iw + x) * 3;
                uint16_t v = (uint16_t)(((p[0] >> 3) << 11)
                                        | ((p[1] >> 2) << 5)
                                        | (p[2] >> 3));
                out[(size_t)y * w + x] = v;
            }
        }
    }
    stbi_image_free(rgb);
    free(fileBuf);
    SET_RET_V(out != NULL ? MR_SUCCESS : MR_FAILED);
}

/* File names must be NUL-terminated inside the mapped main guest arena.
 * Never turn an untrusted 32-bit guest value into an unchecked host string. */
static char *guest_file_path(uint32_t address) {
    uint32_t end = MEMORY_MANAGER_ADDRESS + getMemorySize();
    if (address < START_ADDRESS || address >= end) return NULL;
    size_t available = end - address;
    if (available > 4096u) available = 4096u;
    char *path = getMrpMemPtr(address);
    return memchr(path, '\0', available) ? path : NULL;
}

static void br_mr_open(BridgeMap *o, uc_engine *uc) {
    // typedef int32 (*T_mr_open)(const char* filename,  uint32 mode);
    uint32_t filename, mode;
    uc_reg_read(uc, UC_ARM_REG_R0, &filename);
    uc_reg_read(uc, UC_ARM_REG_R1, &mode);
    char *filenameStr = guest_file_path(filename);
    int32_t ret = my_open(filenameStr, mode);
#if defined(MRPBOX_DIAGNOSTICS) && defined(__ANDROID__)
    __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                        "open name=%s mode=%u ret=%d",
                        filenameStr ? filenameStr : "(null)", mode, ret);
#endif
    SET_RET_V(ret);
}

static void br_mr_close(BridgeMap *o, uc_engine *uc) {
    // typedef int32 (*T_mr_close)(int32 f);
    uint32_t f, ret;
    uc_reg_read(uc, UC_ARM_REG_R0, &f);
    ret = my_close(f);
#if defined(MRPBOX_DIAGNOSTICS) && defined(__ANDROID__)
    __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                        "close f=%u ret=%d", f, ret);
#endif
    SET_RET_V(ret);
}

static void br_mr_write(BridgeMap *o, uc_engine *uc) {
    // typedef int32 (*T_mr_write)(int32 f,void *p,uint32 l);
    uint32_t f, p, l, ret;

    uc_reg_read(uc, UC_ARM_REG_R0, &f);
    uc_reg_read(uc, UC_ARM_REG_R1, &p);
    uc_reg_read(uc, UC_ARM_REG_R2, &l);

    char *buf = malloc(l);
    uc_mem_read(uc, p, buf, l);
    ret = my_write(f, buf, l);
    free(buf);

    SET_RET_V(ret);
}

static void br_mr_read(BridgeMap *o, uc_engine *uc) {
    // typedef int32 (*T_mr_read)(int32 f,void *p,uint32 l);
    uint32_t f, p, l, ret;
    uc_reg_read(uc, UC_ARM_REG_R0, &f);
    uc_reg_read(uc, UC_ARM_REG_R1, &p);
    uc_reg_read(uc, UC_ARM_REG_R2, &l);
    char *buf = getMrpMemPtr(p);
    ret = my_read(f, buf, l);
    /*
     * The buffer is written through the host pointer, so neither
     * UC_HOOK_MEM_WRITE nor Unicorn's own self-modifying-code detection
     * notices it.  Games that read code/data over an existing translation
     * block would keep running the old instructions.
     */
    if (ret > 0) {
        smc_mark_dirty_range(p, (uint32_t)ret);
    }
#if defined(MRPBOX_DIAGNOSTICS) && defined(__ANDROID__)
    if (l == 0x2c) {
        __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                            "platform read f=%u l=%u ret=%d", f, l, ret);
    }
#endif
    SET_RET_V(ret);
}

static void br_mr_seek(BridgeMap *o, uc_engine *uc) {
    // typedef int32 (*T_mr_seek)(int32 f, int32 pos, int method);
    uint32_t f, pos, method, ret;
    uc_reg_read(uc, UC_ARM_REG_R0, &f);
    uc_reg_read(uc, UC_ARM_REG_R1, &pos);
    uc_reg_read(uc, UC_ARM_REG_R2, &method);
    ret = my_seek(f, pos, method);
    SET_RET_V(ret);
}

static void br_mr_getLen(BridgeMap *o, uc_engine *uc) {
    // typedef int32 (*T_mr_getLen)(const char* filename);
    uint32_t filename;
    uc_reg_read(uc, UC_ARM_REG_R0, &filename);
    char *filenameStr = guest_file_path(filename);
    SET_RET_V(my_getLen(filenameStr));
}

static void br_mr_remove(BridgeMap *o, uc_engine *uc) {
    // typedef int32 (*T_mr_remove)(const char* filename);
    uint32_t filename;
    uc_reg_read(uc, UC_ARM_REG_R0, &filename);
    char *filenameStr = guest_file_path(filename);
    SET_RET_V(my_remove(filenameStr));
}

static void br_mr_rename(BridgeMap *o, uc_engine *uc) {
    // typedef int32 (*T_mr_rename)(const char* oldname, const char* newname);
    uint32_t oldname, newname;
    uc_reg_read(uc, UC_ARM_REG_R0, &oldname);
    uc_reg_read(uc, UC_ARM_REG_R1, &newname);
    char *oldnameStr = guest_file_path(oldname);
    char *newnameStr = guest_file_path(newname);
    SET_RET_V(my_rename(oldnameStr, newnameStr));
}

static void br_mr_mkDir(BridgeMap *o, uc_engine *uc) {
    // typedef int32 (*T_mr_mkDir)(const char* name);
    uint32_t name;
    uc_reg_read(uc, UC_ARM_REG_R0, &name);
    char *nameStr = guest_file_path(name);
    SET_RET_V(my_mkDir(nameStr));
}

static void br_mr_rmDir(BridgeMap *o, uc_engine *uc) {
    // typedef int32 (*T_mr_rmDir)(const char* name);
    uint32_t name;
    uc_reg_read(uc, UC_ARM_REG_R0, &name);
    char *nameStr = guest_file_path(name);
    SET_RET_V(my_rmDir(nameStr));
}

static uint64_t uptime_ms;
static void br_get_uptime_ms_init(BridgeMap *o, uc_engine *uc, uint32_t addr) {
    uptime_ms = (uint64_t)get_uptime_ms();
    uc_mem_write(uc, addr, &addr, 4);
}

static void br_get_uptime_ms(BridgeMap *o, uc_engine *uc) {
    // uint32 (*get_uptime_ms)(void);
    uint32_t ret = (uint32_t)((uint64_t)get_uptime_ms() - uptime_ms);
    SET_RET_V(ret);
}

static void br_log(BridgeMap *o, uc_engine *uc) {
    // Guest diagnostics are intentionally discarded in release builds.
    (void)o;
#if defined(MRPBOX_DIAGNOSTICS) && defined(__ANDROID__)
    if (!diag_deep_trace_enabled()) {
        return;
    }
    /*
     * Packed titles log their progress while they unpack resources.  Mirroring
     * those strings into logcat makes a first-run failure much easier to
     * place; release builds keep discarding them.
     */
    uint32_t ptr = 0, len = 0;
    uc_reg_read(uc, UC_ARM_REG_R0, &ptr);
    uc_reg_read(uc, UC_ARM_REG_R2, &len);
    if (ptr >= 0x10000 && len > 0 && len <= 240) {
        char text[241];
        uint32_t n = len;
        if (uc_mem_read(uc, ptr, text, n) == UC_ERR_OK) {
            text[n] = '\0';
            for (uint32_t i = 0; i < n; i++) {
                unsigned char c = (unsigned char)text[i];
                if (c < 0x20 || c > 0x7e) {
                    text[i] = '.';
                }
            }
            __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG, "gamelog: %s", text);
        }
    }
#else
    (void)uc;
#endif
}

static void br_mem_get(BridgeMap *o, uc_engine *uc) {
    // int32 (*mem_get)(char **mem_base, uint32 *mem_len);
    uint32_t mem_base, mem_len;
    uc_reg_read(uc, UC_ARM_REG_R0, &mem_base);
    uc_reg_read(uc, UC_ARM_REG_R1, &mem_len);

    /*
     * The mythroad layer uses this pool for every guest allocation.
     * Upstream always gives 4 MiB, which is not enough once a game is run at
     * 320x480 (decompressed bitmaps are more than twice as large as at
     * 240x320).  Keep 4 MiB for the runtime itself and hand the rest of the
     * configured heap to the guest.
     */
    uint32_t heap = getMemorySize();
    uint32_t len = heap / 2u;
    if (len < 4u * 1024u * 1024u) {
        len = 4u * 1024u * 1024u;
    }
    void *pool = my_mallocExt(len);
    if (pool == NULL) {
        len = 4u * 1024u * 1024u;
        pool = my_mallocExt(len);
    }
    uint32_t buffer = pool ? toMrpMemAddr(pool) : 0;

#if defined(MRPBOX_DIAGNOSTICS) && defined(__ANDROID__)
    __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                        "mem_get len=0x%x base=0x%08x", len, buffer);
#endif

    // *mem_base = buffer;
    uc_mem_write(uc, mem_base, &buffer, 4);
    // *mem_len = len;
    uc_mem_write(uc, mem_len, &len, 4);

    SET_RET_V(MR_SUCCESS);
}

static void br_mem_free(BridgeMap *o, uc_engine *uc) {
    // int32 (*mem_free)(char *mem, uint32 mem_len);
    uint32_t mem, mem_len;
    uc_reg_read(uc, UC_ARM_REG_R0, &mem);
    uc_reg_read(uc, UC_ARM_REG_R1, &mem_len);
    my_freeExt(getMrpMemPtr(mem));
    SET_RET_V(MR_SUCCESS);
}

static void br_timerStop(BridgeMap *o, uc_engine *uc) {
    // int32 (*timerStop)(void);
    SET_RET_V(timerStop());
}

static void br_timerStart(BridgeMap *o, uc_engine *uc) {
    // int32 (*timerStart)(uint16 t);
    int32_t t;
    uc_reg_read(uc, UC_ARM_REG_R0, &t);
    /*
     * Some games restore their own saved sound flag after startup and never
     * show the runtime's sound prompt.  Keep the runtime switch on; the
     * per-game mute in the app still gates the actual audio output.
     */
    extern uint32_t g_guestSoundOnAddr;
    if (g_guestSoundOnAddr != 0) {
        uint8_t *p = getMrpMemPtr(g_guestSoundOnAddr);
        if (p != NULL) {
            *p = 1;
        }
    }
    SET_RET_V(timerStart(t));
}

static void br_test(BridgeMap *o, uc_engine *uc) {
    // void (*test)(void);
}

static void br_exit(BridgeMap *o, uc_engine *uc) {
    // void (*exit)(void);
    platformExit();
    uc_emu_stop(uc);
}

static void br_srand(BridgeMap *o, uc_engine *uc) {
    // void (*srand)(uint32 seed);
    uint32_t seed;
    uc_reg_read(uc, UC_ARM_REG_R0, &seed);
    srand(seed);
}

static void br_rand(BridgeMap *o, uc_engine *uc) {
    // int32 (*rand)(void);
    SET_RET_V(rand());
}

static void br_sleep(BridgeMap *o, uc_engine *uc) {
    // int32 (*sleep)(uint32 ms);
    uint32_t ms;
    uc_reg_read(uc, UC_ARM_REG_R0, &ms);
    while (ms && !platformShouldStop()) {
        uint32_t slice=ms>10?10:ms; usleep(slice*1000); ms-=slice;
    }  //注意 usleep 传的是 微秒 ，所以要 *1000
    SET_RET_V(MR_SUCCESS);
}

static void br_info(BridgeMap *o, uc_engine *uc) {
    // int32 (*info)(const char *filename);
    uint32_t filename;
    uc_reg_read(uc, UC_ARM_REG_R0, &filename);
    SET_RET_V(my_info(guest_file_path(filename)))
}

static void br_opendir(BridgeMap *o, uc_engine *uc) {
    // int32 (*opendir)(const char *name);
    uint32_t name;
    uc_reg_read(uc, UC_ARM_REG_R0, &name);
    SET_RET_V(my_opendir(guest_file_path(name)))
}

#define READDIR_SHARED_MEM_SIZE 128
static char *readdirSharedMem;  // 文件名的共享内存
static void br_readdir_init(BridgeMap *o, uc_engine *uc, uint32_t addr) {
    readdirSharedMem = (char *)my_mallocExt(READDIR_SHARED_MEM_SIZE);
    readdirSharedMem[READDIR_SHARED_MEM_SIZE - 1] = '\0';
    uc_mem_write(uc, addr, &addr, 4);
}

static void br_readdir(BridgeMap *o, uc_engine *uc) {
    // char *(*readdir)(int32 f);
    int32_t f;
    uc_reg_read(uc, UC_ARM_REG_R0, &f);

    char *r = my_readdir(f);
    if (r != NULL) {
        strncpy(readdirSharedMem, r, READDIR_SHARED_MEM_SIZE - 1);
        SET_RET_V(toMrpMemAddr(readdirSharedMem));
    } else {
        SET_RET_V((uint32_t)NULL);
    }
}

static void br_closedir(BridgeMap *o, uc_engine *uc) {
    // int32 (*closedir)(int32 f);
    int32_t f;
    uc_reg_read(uc, UC_ARM_REG_R0, &f);
    SET_RET_V(my_closedir(f));
}

static void br_getDatetime(BridgeMap *o, uc_engine *uc) {
    // int32 (*getDatetime)(mr_datetime *datetime);
    uint32_t datetime;
    uc_reg_read(uc, UC_ARM_REG_R0, &datetime);
    SET_RET_V(getDatetime(getMrpMemPtr(datetime)));
}

static void br_mr_initNetwork(BridgeMap *o, uc_engine *uc) {
    // int32 (*initNetwork)(NETWORK_CB cb, const char *mode, void *userData);
    uint32_t cb, mode, userData;
    uc_reg_read(uc, UC_ARM_REG_R0, &cb);
    uc_reg_read(uc, UC_ARM_REG_R1, &mode);
    uc_reg_read(uc, UC_ARM_REG_R2, &userData);
    SET_RET_V(my_initNetwork(uc, (void *)cb, getMrpMemPtr(mode), (void *)userData));
}

static void br_mr_socket(BridgeMap *o, uc_engine *uc) {
    // int32 (*mr_socket)(int32 type, int32 protocol);
    int32_t type, protocol;
    uc_reg_read(uc, UC_ARM_REG_R0, &type);
    uc_reg_read(uc, UC_ARM_REG_R1, &protocol);
    int32_t ret = my_socket(type, protocol);
    SET_RET_V(ret);
}

static void br_mr_connect(BridgeMap *o, uc_engine *uc) {
    // int32 (*mr_connect)(int32 s, int32 ip, uint16 port, int32 type);
    int32_t s, ip, port, type;
    uc_reg_read(uc, UC_ARM_REG_R0, &s);
    uc_reg_read(uc, UC_ARM_REG_R1, &ip);
    uc_reg_read(uc, UC_ARM_REG_R2, &port);
    uc_reg_read(uc, UC_ARM_REG_R3, &type);
    SET_RET_V(my_connect(s, ip, (uint16)port, type));
}

static void br_mr_closeSocket(BridgeMap *o, uc_engine *uc) {
    // int32 (*mr_closeSocket)(int32 s);
    int32_t s;
    uc_reg_read(uc, UC_ARM_REG_R0, &s);
    SET_RET_V(my_closeSocket(s));
}

static void br_mr_closeNetwork(BridgeMap *o, uc_engine *uc) {
    // int32 (*mr_closeNetwork)();
    SET_RET_V(my_closeNetwork());
}

static void br_mr_getHostByName(BridgeMap *o, uc_engine *uc) {
    // int32 (*getHostByName)(const char *ptr, NETWORK_CB cb, void *userData);
    uint32_t name, cb, userData;
    uc_reg_read(uc, UC_ARM_REG_R0, &name);
    uc_reg_read(uc, UC_ARM_REG_R1, &cb);
    uc_reg_read(uc, UC_ARM_REG_R2, &userData);
    SET_RET_V(my_getHostByName(uc, getMrpMemPtr(name), (void *)cb, (void *)userData));
}

static void br_mr_sendto(BridgeMap *o, uc_engine *uc) {
    // int32 (*mr_sendto)(int32 s, const char *buf, int len, int32 ip, uint16 port);
    uint32_t s, buf, len, ip, port;
    uc_reg_read(uc, UC_ARM_REG_R0, &s);
    uc_reg_read(uc, UC_ARM_REG_R1, &buf);
    uc_reg_read(uc, UC_ARM_REG_R2, &len);
    uc_reg_read(uc, UC_ARM_REG_R3, &ip);
    port = getArg(uc, 4);
    SET_RET_V(my_sendto(s, getMrpMemPtr(buf), len, ip, (uint16_t)port));
}

static void br_mr_send(BridgeMap *o, uc_engine *uc) {
    // int32 (*mr_send)(int32 s, const char *buf, int len);
    int32_t s, buf, len;
    uc_reg_read(uc, UC_ARM_REG_R0, &s);
    uc_reg_read(uc, UC_ARM_REG_R1, &buf);
    uc_reg_read(uc, UC_ARM_REG_R2, &len);
    SET_RET_V(my_send(s, getMrpMemPtr(buf), len));
}

static void br_mr_recvfrom(BridgeMap *o, uc_engine *uc) {
    // int32 (*mr_recvfrom)(int32 s, char *buf, int len, int32 *ip, uint16 *port);
    uint32_t s, buf, len, ip, port;
    uc_reg_read(uc, UC_ARM_REG_R0, &s);
    uc_reg_read(uc, UC_ARM_REG_R1, &buf);
    uc_reg_read(uc, UC_ARM_REG_R2, &len);
    uc_reg_read(uc, UC_ARM_REG_R3, &ip);
    port = getArg(uc, 4);
    SET_RET_V(my_recvfrom(s, getMrpMemPtr(buf), len, getMrpMemPtr(ip), (uint16_t *)getMrpMemPtr(port)));
}

static void br_mr_recv(BridgeMap *o, uc_engine *uc) {
    // int32 (*mr_recv)(int32 s, char *buf, int len);
    int32_t s, buf, len;
    uc_reg_read(uc, UC_ARM_REG_R0, &s);
    uc_reg_read(uc, UC_ARM_REG_R1, &buf);
    uc_reg_read(uc, UC_ARM_REG_R2, &len);
    SET_RET_V(my_recv(s, getMrpMemPtr(buf), len));
}

/*
获取socket connect 状态（主要用于TCP的异步连接）
Syntax
int32 mrc_getSocketState(int32 s);
Parameters
s
   [IN] 打开的socket句柄，由mrc_socket创建

Return Value
   MR_SUCCESS ： 连接成功
   MR_FAILED ： 连接失败
   MR_WAITING ： 连接中
   MR_IGNORE ： 不支持该功能
*/
static void br_mr_getSocketState(BridgeMap *o, uc_engine *uc) {
    // int32 (*mr_getSocketState)(int32 s);
    int32_t s;
    uc_reg_read(uc, UC_ARM_REG_R0, &s);
    SET_RET_V(my_getSocketState(s));
}

enum {
    MR_SOUND_MIDI,
    MR_SOUND_WAV,
    MR_SOUND_MP3,
    MR_SOUND_AMR,
    MR_SOUND_PCM  // 8K 16bit PCM
} MR_SOUND_TYPE;

/*
播放声音数据
type [IN] 声音数据类型，见MR_SOUND_TYPE定义，此函数支持MR_SOUND_MIDI MR_SOUND_WAV MR_SOUND_MP3
data [IN] 声音数据指针
datalen [IN] 声音数据长度
loop [IN] 0:单次播放, 1:循环播放
Return Value MR_SUCCESS 成功 MR_FAILED 失败
*/
#ifdef __EMSCRIPTEN__
EM_JS(int32, js_mr_playSound, (int type, const void *data, uint32 dataLen, int32 loop), {
    return js_playSound(type, data, dataLen, loop);
});
#endif

static void br_mr_playSound(BridgeMap *o, uc_engine *uc) {
    // int32 (*mr_playSound)(int type, const void *data, uint32 dataLen, int32 loop);
    int32_t type, data, dataLen, loop;
    uc_reg_read(uc, UC_ARM_REG_R0, &type);
    uc_reg_read(uc, UC_ARM_REG_R1, &data);
    uc_reg_read(uc, UC_ARM_REG_R2, &dataLen);
    uc_reg_read(uc, UC_ARM_REG_R3, &loop);
#ifdef __EMSCRIPTEN__
    SET_RET_V(js_mr_playSound(type, getMrpMemPtr(data), dataLen, loop));
#else
    int32_t ret = android_playSound(type, getMrpMemPtr(data), dataLen, loop);
#if defined(MRPBOX_DIAGNOSTICS) && defined(__ANDROID__)
    {
        static int sndLogs = 0;
        if (sndLogs < 60) {
            const unsigned char *p = (const unsigned char *)getMrpMemPtr(data);
            unsigned h = 0;
            if (p != NULL && dataLen >= 4) {
                h = ((unsigned)p[0]) | ((unsigned)p[1] << 8)
                    | ((unsigned)p[2] << 16) | ((unsigned)p[3] << 24);
            }
            __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                                "playSound type=%d len=%d loop=%d ret=%d head=%08x",
                                type, dataLen, loop, ret, h);
            sndLogs++;
        }
    }
#endif
    SET_RET_V(ret);
#endif
}

/*
停止播放声音数据
type [IN] 声音数据类型，见MR_SOUND_TYPE定义，此函数支持MR_SOUND_MIDI MR_SOUND_WAV MR_SOUND_MP3
Return Value MR_SUCCESS 成功 MR_FAILED 失败
*/
#ifdef __EMSCRIPTEN__
EM_JS(int32, js_mr_stopSound, (int type), {
    return js_stopSound(type);
});
#endif

static void br_mr_stopSound(BridgeMap *o, uc_engine *uc) {
    // int32 (*mr_stopSound)(int type);
    int32_t type;
    uc_reg_read(uc, UC_ARM_REG_R0, &type);

#ifdef __EMSCRIPTEN__
    SET_RET_V(js_mr_stopSound(type));
#else
    SET_RET_V(android_stopSound(type));
#endif
}

#ifdef __EMSCRIPTEN__
EM_JS(int32, js_mr_startShake, (int32 ms), {
    return js_startShake(ms);
});
#endif

static void br_mr_startShake(BridgeMap *o, uc_engine *uc) {
    // int32 (*mr_startShake)(int32 ms);
    int32_t ms;
    uc_reg_read(uc, UC_ARM_REG_R0, &ms);
#ifdef __EMSCRIPTEN__
    SET_RET_V(js_mr_startShake(ms));
#else
    SET_RET_V(MR_SUCCESS);
#endif
}

#ifdef __EMSCRIPTEN__
EM_JS(int32, js_mr_stopShake, (), {
    return js_stopShake();
});
#endif

static void br_mr_stopShake(BridgeMap *o, uc_engine *uc) {
    // int32 (*mr_stopShake)();
#ifdef __EMSCRIPTEN__
    SET_RET_V(js_mr_stopShake());
#else
    SET_RET_V(MR_SUCCESS);
#endif
}

enum {
    MR_DIALOG_KEY_OK,     // 对话框/文本框等的"确定"键被点击(选择);
    MR_DIALOG_KEY_CANCEL  // 对话框/文本框等的"取消"("返回")键被点击(选择);
};

enum {
    MR_DIALOG_OK,         // 对话框有"确定"键;
    MR_DIALOG_OK_CANCEL,  // 对话框有"确定" "取消"键;
    MR_DIALOG_CANCEL      // 对话框有"返回"键
};

/*
创建一个对话框，并返回对话框句柄。当对话框显示时，如果用户按了对话框上的某个键，系统将构造Mythroad应用消息，通过mrc_event函数传送给Mythroad应用，
消息类型为MR_DIALOG_EVENT，参数为该按键的ID。"确定"键ID为：MR_DIALOG_KEY_OK；"取消"键ID为：MR_DIALOG_KEY_CANCEL。
title [IN]对话框的标题，unicode编码，网络字节序
text [IN]对话框内容，unicode编码，网络字节序
type [IN]对话框类型：MR_DIALOG_OK MR_DIALOG_OK_CANCEL MR_DIALOG_CANCEL

Return Value 正整数 对话框句柄 MR_FAILED 失败
*/
#ifdef __EMSCRIPTEN__
EM_JS(int32, js_mr_dialogCreate, (const char *title, const char *text, int32 type), {
    return js_dialogCreate(title, text, type);
});
#endif

static void br_mr_dialogCreate(BridgeMap *o, uc_engine *uc) {
    // int32 (*mr_dialogCreate)(const char *title, const char *text, int32 type);
    uint32_t title, text;
    int32_t type;
    uc_reg_read(uc, UC_ARM_REG_R0, &title);
    uc_reg_read(uc, UC_ARM_REG_R1, &text);
    uc_reg_read(uc, UC_ARM_REG_R2, &type);
#ifdef __EMSCRIPTEN__
    SET_RET_V(js_mr_dialogCreate(getMrpMemPtr(title), getMrpMemPtr(text), type));
#else
    SET_RET_V(dialogCreate(getMrpMemPtr(title), getMrpMemPtr(text), type));
#endif
}

#ifdef __EMSCRIPTEN__
EM_JS(int32, js_mr_dialogRelease, (int32 dialog), {
    return js_dialogRelease(dialog);
});
#endif

static void br_mr_dialogRelease(BridgeMap *o, uc_engine *uc) {
    // int32 (*mr_dialogRelease)(int32 dialog);
    int32_t dialog;
    uc_reg_read(uc, UC_ARM_REG_R0, &dialog);
#ifdef __EMSCRIPTEN__
    SET_RET_V(js_mr_dialogRelease(dialog));
#else
    SET_RET_V(dialogRelease(dialog));
#endif
}

/*
刷新对话框的显示。
dialog [IN]对话框的句柄
title [IN]对话框的标题，unicode编码，网络字节序
text [IN]对话框内容，unicode编码，网络字节序
type [IN]若type为-1，表示type不变,见定义MR_DIALOG_OK MR_DIALOG_OK_CANCEL MR_DIALOG_CANCEL
Return Value MR_SUCCESS 成功 MR_FAILED 失败
*/
#ifdef __EMSCRIPTEN__
EM_JS(int32, js_mr_dialogRefresh, (int32 dialog, const char *title, const char *text, int32 type), {
    return js_dialogRefresh(dialog, title, text, type);
});
#endif

static void br_mr_dialogRefresh(BridgeMap *o, uc_engine *uc) {
    // int32 (*mr_dialogRefresh)(int32 dialog, const char *title, const char *text, int32 type);
    int32_t dialog, type;
    uint32_t title, text;
    uc_reg_read(uc, UC_ARM_REG_R0, &dialog);
    uc_reg_read(uc, UC_ARM_REG_R1, &title);
    uc_reg_read(uc, UC_ARM_REG_R2, &text);
    uc_reg_read(uc, UC_ARM_REG_R3, &type);
#ifdef __EMSCRIPTEN__
    SET_RET_V(js_mr_dialogRefresh(dialog, getMrpMemPtr(title), getMrpMemPtr(text), type));
#else
    SET_RET_V(dialogRefresh(dialog, getMrpMemPtr(title), getMrpMemPtr(text), type));
#endif
}

/*
创建一个文本框，并返回文本框句柄
title [IN]文本框的标题，unicode编码，网络字节序
text [IN]文本框内容，unicode编码，网络字节序
type [IN]文本框按键类型,见定义MR_DIALOG_OK MR_DIALOG_OK_CANCEL MR_DIALOG_CANCEL
Return Value 正整数 文本框句柄 MR_FAILED 失败
Remarks
   文本框用来显示只读的文字信息。文本框和对话框并没有本质的区别，仅仅是显示方式上的不同，在使用上它们的主要区别是：对话框的内容一般较短，文本框的内容一般较长，
   对话框一般实现为弹出式的窗口，文本框一般实现为全屏式的窗口。也可能在手机上对话框和文本框使用了相同的方式实现。文本框和对话框的消息参数是一样的。当文本框显示时，
   如果用户选择了文本框上的某个键，系统将构造Mythroad应用消息，通过mrc_event函数传送给Mythroad 平台，消息类型为MR_DIALOG_EVENT，参数为该按键的ID。
   "确定"键ID为：MR_DIALOG_KEY_OK；"取消"键ID为：MR_DIALOG_KEY_CANCEL。
*/
#ifdef __EMSCRIPTEN__
EM_JS(int32, js_mr_textCreate, (const char *title, const char *text, int32 type), {
    return js_textCreate(title, text, type);
});
#endif

static void br_mr_textCreate(BridgeMap *o, uc_engine *uc) {
    // int32 (*mr_textCreate)(const char *title, const char *text, int32 type);
    uint32_t title, text;
    int32_t type;
    uc_reg_read(uc, UC_ARM_REG_R0, &title);
    uc_reg_read(uc, UC_ARM_REG_R1, &text);
    uc_reg_read(uc, UC_ARM_REG_R2, &type);
#ifdef __EMSCRIPTEN__
    SET_RET_V(js_mr_textCreate(getMrpMemPtr(title), getMrpMemPtr(text), type));
#else
    SET_RET_V(textCreate(getMrpMemPtr(title), getMrpMemPtr(text), type));
#endif
}

#ifdef __EMSCRIPTEN__
EM_JS(int32, js_mr_textRelease, (int32 handle), {
    return js_textRelease(handle);
});
#endif

static void br_mr_textRelease(BridgeMap *o, uc_engine *uc) {
    // int32 (*mr_textRelease)(int32 handle);
    int32_t handle;
    uc_reg_read(uc, UC_ARM_REG_R0, &handle);
#ifdef __EMSCRIPTEN__
    SET_RET_V(js_mr_textRelease(handle));
#else
    SET_RET_V(textRelease(handle));
#endif
}

#ifdef __EMSCRIPTEN__
EM_JS(int32, js_mr_textRefresh, (int32 handle, const char *title, const char *text), {
    return js_textRefresh(handle, title, text);
});
#endif

static void br_mr_textRefresh(BridgeMap *o, uc_engine *uc) {
    // int32 (*mr_textRefresh)(int32 handle, const char *title, const char *text);
    int32_t handle;
    uint32_t title, text;
    uc_reg_read(uc, UC_ARM_REG_R0, &handle);
    uc_reg_read(uc, UC_ARM_REG_R1, &title);
    uc_reg_read(uc, UC_ARM_REG_R2, &text);
#ifdef __EMSCRIPTEN__
    SET_RET_V(js_mr_textRefresh(handle, getMrpMemPtr(title), getMrpMemPtr(text)));
#else
    SET_RET_V(textRefresh(handle, getMrpMemPtr(title), getMrpMemPtr(text)));
#endif
}

enum {
    MR_EDIT_ANY,
    MR_EDIT_NUMERIC,
    MR_EDIT_PASSWORD
};

/*
创建一个编辑框，并返回编辑框句柄。
title [IN]文本框的标题，unicode编码，网络字节序
text [IN]文本框内容，unicode编码，网络字节序
type [IN]见MR_EDIT_ANY;MR_EDIT_NUMERIC;MR_EDIT_PASSWORD定义
max_size [IN]最多可以输入的字符（unicode）个数，这里每一个中文、字母、数字、符号都算一个字符
Return Value 正整数 编辑框句柄 MR_FAILED 失败
Remarks
   编辑框用来显示并提供用户编辑文字信息。text是编辑框显示的初始内容。当编辑框显示时，
如果用户选择了编辑框上的某个键，系统将构造Mythroad应用消息，通过mrc_event函数传送给
Mythroad应用，消息类型为MR_DIALOG_EVENT，参数为该按键的ID;"确定"键ID为：MR_DIALOG_KEY_OK；
"取消"键ID为：MR_DIALOG_KEY_CANCEL。
*/
#ifdef __EMSCRIPTEN__
EM_JS(int32, js_mr_editCreate, (const char *title, const char *text, int32 type, int32 max_size), {
    return js_editCreate(title, text, type, max_size);
});
#endif

static void br_mr_editCreate(BridgeMap *o, uc_engine *uc) {
    // int32 (*mr_editCreate)(const char *title, const char *text, int32 type, int32 max_size);
    int32_t type, max_size;
    uint32_t title, text;
    uc_reg_read(uc, UC_ARM_REG_R0, &title);
    uc_reg_read(uc, UC_ARM_REG_R1, &text);
    uc_reg_read(uc, UC_ARM_REG_R2, &type);
    uc_reg_read(uc, UC_ARM_REG_R3, &max_size);
#ifdef __EMSCRIPTEN__
    SET_RET_V(js_mr_editCreate(getMrpMemPtr(title), getMrpMemPtr(text), type, max_size));
#else
    SET_RET_V(editCreate(getMrpMemPtr(title), getMrpMemPtr(text), type, max_size));
#endif
}

#ifdef __EMSCRIPTEN__
EM_JS(int32, js_mr_editRelease, (int32 edit), {
    return js_editRelease(edit);
});
#endif

static void br_mr_editRelease(BridgeMap *o, uc_engine *uc) {
    // int32 (*mr_editRelease)(int32 edit);
    int32_t edit;
    uc_reg_read(uc, UC_ARM_REG_R0, &edit);
#ifdef __EMSCRIPTEN__
    SET_RET_V(js_mr_editRelease(edit));
#else
    SET_RET_V(editRelease(edit));
#endif
}

/*
获取编辑框内容，unicode编码。调用者若需在编辑框释放后仍然使用编辑框的内容，需要自行保存该内容。该函数需要在编辑框释放之前调用。
Return Value 非NULL 编辑框的内容指针，unicode编码, NULL 失败
*/
#ifdef __EMSCRIPTEN__
EM_JS(const char *, js_mr_editGetText, (int32 edit), {
    return js_editGetText(edit);
});
#endif

static void br_mr_editGetText(BridgeMap *o, uc_engine *uc) {
    // const char *(*mr_editGetText)(int32 edit);
    int32_t edit;
    uc_reg_read(uc, UC_ARM_REG_R0, &edit);
#ifdef __EMSCRIPTEN__
    char *str = (char *)js_mr_editGetText(edit);
    SET_RET_V(toMrpMemAddr(str));
#else
    char *str = editGetText(edit);
    SET_RET_V(str ? toMrpMemAddr(str) : 0);
#endif
}

// 偏移量由./mrc/[x]_offsets.c直接从mrp中导出
static BridgeMap mr_table_funcMap[] = {
    BRIDGE_FUNC_MAP(0x0, MAP_FUNC, mr_malloc, NULL, br_mr_malloc, 0),
    BRIDGE_FUNC_MAP(0x4, MAP_FUNC, mr_free, NULL, br_mr_free, 0),
    BRIDGE_FUNC_MAP(0x8, MAP_FUNC, mr_realloc, NULL, br_mr_realloc, 0),
    BRIDGE_FUNC_MAP(0xC, MAP_FUNC, memcpy, NULL, br_memcpy, 0),
    BRIDGE_FUNC_MAP(0x10, MAP_FUNC, memmove, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x14, MAP_FUNC, strcpy, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x18, MAP_FUNC, strncpy, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x1C, MAP_FUNC, strcat, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x20, MAP_FUNC, strncat, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x24, MAP_FUNC, memcmp, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x28, MAP_FUNC, strcmp, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x2C, MAP_FUNC, strncmp, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x30, MAP_FUNC, strcoll, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x34, MAP_FUNC, memchr, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x38, MAP_FUNC, memset, NULL, br_memset, 0),
    BRIDGE_FUNC_MAP(0x3C, MAP_FUNC, strlen, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x40, MAP_FUNC, strstr, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x44, MAP_FUNC, sprintf, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x48, MAP_FUNC, atoi, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x4C, MAP_FUNC, strtoul, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x50, MAP_FUNC, rand, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x54, MAP_DATA, reserve0, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x58, MAP_DATA, reserve1, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x5C, MAP_DATA, _mr_c_internal_table, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x60, MAP_DATA, _mr_c_port_table, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x64, MAP_FUNC, _mr_c_function_new, NULL, br__mr_c_function_new, 0),
    BRIDGE_FUNC_MAP(0x68, MAP_FUNC, mr_printf, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x6C, MAP_FUNC, mr_mem_get, NULL, br_mem_get, 0),
    BRIDGE_FUNC_MAP(0x70, MAP_FUNC, mr_mem_free, NULL, br_mem_free, 0),
    BRIDGE_FUNC_MAP(0x74, MAP_FUNC, mr_drawBitmap, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x78, MAP_FUNC, mr_getCharBitmap, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x7C, MAP_FUNC, mr_timerStart, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x80, MAP_FUNC, mr_timerStop, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x84, MAP_FUNC, mr_getTime, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x88, MAP_FUNC, mr_getDatetime, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x8C, MAP_FUNC, mr_getUserInfo, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x90, MAP_FUNC, mr_sleep, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x94, MAP_FUNC, mr_plat, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x98, MAP_FUNC, mr_platEx, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x9C, MAP_FUNC, mr_ferrno, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0xA0, MAP_FUNC, mr_open, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0xA4, MAP_FUNC, mr_close, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0xA8, MAP_FUNC, mr_info, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0xAC, MAP_FUNC, mr_write, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0xB0, MAP_FUNC, mr_read, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0xB4, MAP_FUNC, mr_seek, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0xB8, MAP_FUNC, mr_getLen, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0xBC, MAP_FUNC, mr_remove, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0xC0, MAP_FUNC, mr_rename, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0xC4, MAP_FUNC, mr_mkDir, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0xC8, MAP_FUNC, mr_rmDir, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0xCC, MAP_FUNC, mr_findStart, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0xD0, MAP_FUNC, mr_findGetNext, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0xD4, MAP_FUNC, mr_findStop, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0xD8, MAP_FUNC, mr_exit, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0xDC, MAP_FUNC, mr_startShake, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0xE0, MAP_FUNC, mr_stopShake, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0xE4, MAP_FUNC, mr_playSound, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0xE8, MAP_FUNC, mr_stopSound, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0xEC, MAP_FUNC, mr_sendSms, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0xF0, MAP_FUNC, mr_call, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0xF4, MAP_FUNC, mr_getNetworkID, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0xF8, MAP_FUNC, mr_connectWAP, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0xFC, MAP_FUNC, mr_menuCreate, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x100, MAP_FUNC, mr_menuSetItem, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x104, MAP_FUNC, mr_menuShow, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x108, MAP_DATA, reserve, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x10C, MAP_FUNC, mr_menuRelease, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x110, MAP_FUNC, mr_menuRefresh, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x114, MAP_FUNC, mr_dialogCreate, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x118, MAP_FUNC, mr_dialogRelease, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x11C, MAP_FUNC, mr_dialogRefresh, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x120, MAP_FUNC, mr_textCreate, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x124, MAP_FUNC, mr_textRelease, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x128, MAP_FUNC, mr_textRefresh, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x12C, MAP_FUNC, mr_editCreate, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x130, MAP_FUNC, mr_editRelease, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x134, MAP_FUNC, mr_editGetText, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x138, MAP_FUNC, mr_winCreate, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x13C, MAP_FUNC, mr_winRelease, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x140, MAP_FUNC, mr_getScreenInfo, NULL, br_mr_getScreenInfo, 0),
    BRIDGE_FUNC_MAP(0x144, MAP_FUNC, mr_initNetwork, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x148, MAP_FUNC, mr_closeNetwork, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x14C, MAP_FUNC, mr_getHostByName, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x150, MAP_FUNC, mr_socket, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x154, MAP_FUNC, mr_connect, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x158, MAP_FUNC, mr_closeSocket, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x15C, MAP_FUNC, mr_recv, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x160, MAP_FUNC, mr_recvfrom, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x164, MAP_FUNC, mr_send, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x168, MAP_FUNC, mr_sendto, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x16C, MAP_DATA, mr_screenBuf, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x170, MAP_DATA, mr_screen_w, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x174, MAP_DATA, mr_screen_h, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x178, MAP_DATA, mr_screen_bit, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x17C, MAP_DATA, mr_bitmap, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x180, MAP_DATA, mr_tile, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x184, MAP_DATA, mr_map, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x188, MAP_DATA, mr_sound, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x18C, MAP_DATA, mr_sprite, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x190, MAP_DATA, pack_filename, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x194, MAP_DATA, start_filename, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x198, MAP_DATA, old_pack_filename, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x19C, MAP_DATA, old_start_filename, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x1A0, MAP_DATA, mr_ram_file, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x1A4, MAP_DATA, mr_ram_file_len, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x1A8, MAP_DATA, mr_soundOn, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x1AC, MAP_DATA, mr_shakeOn, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x1B0, MAP_DATA, LG_mem_base, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x1B4, MAP_DATA, LG_mem_len, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x1B8, MAP_DATA, LG_mem_end, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x1BC, MAP_DATA, LG_mem_left, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x1C0, MAP_DATA, mr_sms_cfg_buf, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x1C4, MAP_FUNC, mr_md5_init, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x1C8, MAP_FUNC, mr_md5_append, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x1CC, MAP_FUNC, mr_md5_finish, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x1D0, MAP_FUNC, _mr_load_sms_cfg, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x1D4, MAP_FUNC, _mr_save_sms_cfg, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x1D8, MAP_FUNC, _DispUpEx, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x1DC, MAP_FUNC, _DrawPoint, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x1E0, MAP_FUNC, _DrawBitmap, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x1E4, MAP_FUNC, _DrawBitmapEx, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x1E8, MAP_FUNC, DrawRect, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x1EC, MAP_FUNC, _DrawText, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x1F0, MAP_FUNC, _BitmapCheck, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x1F4, MAP_FUNC, _mr_readFile, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x1F8, MAP_FUNC, mr_wstrlen, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x1FC, MAP_FUNC, mr_registerAPP, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x200, MAP_FUNC, _DrawTextEx, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x204, MAP_FUNC, _mr_EffSetCon, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x208, MAP_FUNC, _mr_TestCom, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x20C, MAP_FUNC, _mr_TestCom1, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x210, MAP_FUNC, c2u, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x214, MAP_FUNC, _mr_div, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x218, MAP_FUNC, _mr_mod, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x21C, MAP_DATA, LG_mem_min, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x220, MAP_DATA, LG_mem_top, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x224, MAP_DATA, mr_updcrc, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x228, MAP_DATA, start_fileparameter, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x22C, MAP_DATA, mr_sms_return_flag, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x230, MAP_DATA, mr_sms_return_val, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x234, MAP_DATA, mr_unzip, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x238, MAP_DATA, mr_exit_cb, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x23C, MAP_DATA, mr_exit_cb_data, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x240, MAP_DATA, mr_entry, NULL, NULL, 0),
    BRIDGE_FUNC_MAP(0x244, MAP_FUNC, mr_platDrawChar, NULL, NULL, 0),
};

static BridgeMap dsm_require_funcs_funcMap[] = {
    BRIDGE_FUNC_MAP(0x0, MAP_FUNC, test, NULL, br_test, 0),
    BRIDGE_FUNC_MAP(0x4, MAP_FUNC, log, NULL, br_log, 0),
    BRIDGE_FUNC_MAP(0x8, MAP_FUNC, exit, NULL, br_exit, 0),
    BRIDGE_FUNC_MAP(0xc, MAP_FUNC, srand, NULL, br_srand, 0),
    BRIDGE_FUNC_MAP(0x10, MAP_FUNC, rand, NULL, br_rand, 0),
    BRIDGE_FUNC_MAP(0x14, MAP_FUNC, mem_get, NULL, br_mem_get, 0),
    BRIDGE_FUNC_MAP(0x18, MAP_FUNC, mem_free, NULL, br_mem_free, 0),
    BRIDGE_FUNC_MAP(0x1c, MAP_FUNC, timerStart, NULL, br_timerStart, 0),
    BRIDGE_FUNC_MAP(0x20, MAP_FUNC, timerStop, NULL, br_timerStop, 0),
    BRIDGE_FUNC_MAP(0x24, MAP_FUNC, get_uptime_ms, br_get_uptime_ms_init, br_get_uptime_ms, 0),
    BRIDGE_FUNC_MAP(0x28, MAP_FUNC, getDatetime, NULL, br_getDatetime, 0),
    BRIDGE_FUNC_MAP(0x2c, MAP_FUNC, sleep, NULL, br_sleep, 0),
    BRIDGE_FUNC_MAP(0x30, MAP_FUNC, open, NULL, br_mr_open, 0),
    BRIDGE_FUNC_MAP(0x34, MAP_FUNC, close, NULL, br_mr_close, 0),
    BRIDGE_FUNC_MAP(0x38, MAP_FUNC, read, NULL, br_mr_read, 0),
    BRIDGE_FUNC_MAP(0x3c, MAP_FUNC, write, NULL, br_mr_write, 0),
    BRIDGE_FUNC_MAP(0x40, MAP_FUNC, seek, NULL, br_mr_seek, 0),
    BRIDGE_FUNC_MAP(0x44, MAP_FUNC, info, NULL, br_info, 0),
    BRIDGE_FUNC_MAP(0x48, MAP_FUNC, remove, NULL, br_mr_remove, 0),
    BRIDGE_FUNC_MAP(0x4c, MAP_FUNC, rename, NULL, br_mr_rename, 0),
    BRIDGE_FUNC_MAP(0x50, MAP_FUNC, mkDir, NULL, br_mr_mkDir, 0),
    BRIDGE_FUNC_MAP(0x54, MAP_FUNC, rmDir, NULL, br_mr_rmDir, 0),
    BRIDGE_FUNC_MAP(0x58, MAP_FUNC, opendir, NULL, br_opendir, 0),
    BRIDGE_FUNC_MAP(0x5c, MAP_FUNC, readdir, br_readdir_init, br_readdir, 0),
    BRIDGE_FUNC_MAP(0x60, MAP_FUNC, closedir, NULL, br_closedir, 0),
    BRIDGE_FUNC_MAP(0x64, MAP_FUNC, getLen, NULL, br_mr_getLen, 0),
    BRIDGE_FUNC_MAP(0x68, MAP_FUNC, drawBitmap, NULL, br_mr_drawBitmap, 0),

    BRIDGE_FUNC_MAP(0x6c, MAP_FUNC, getHostByName, NULL, br_mr_getHostByName, 0),
    BRIDGE_FUNC_MAP(0x70, MAP_FUNC, initNetwork, NULL, br_mr_initNetwork, 0),
    BRIDGE_FUNC_MAP(0x74, MAP_FUNC, mr_closeNetwork, NULL, br_mr_closeNetwork, 0),
    BRIDGE_FUNC_MAP(0x78, MAP_FUNC, mr_socket, NULL, br_mr_socket, 0),
    BRIDGE_FUNC_MAP(0x7c, MAP_FUNC, mr_connect, NULL, br_mr_connect, 0),
    BRIDGE_FUNC_MAP(0x80, MAP_FUNC, mr_getSocketState, NULL, br_mr_getSocketState, 0),
    BRIDGE_FUNC_MAP(0x84, MAP_FUNC, mr_closeSocket, NULL, br_mr_closeSocket, 0),
    BRIDGE_FUNC_MAP(0x88, MAP_FUNC, mr_recv, NULL, br_mr_recv, 0),
    BRIDGE_FUNC_MAP(0x8c, MAP_FUNC, mr_send, NULL, br_mr_send, 0),
    BRIDGE_FUNC_MAP(0x90, MAP_FUNC, mr_recvfrom, NULL, br_mr_recvfrom, 0),
    BRIDGE_FUNC_MAP(0x94, MAP_FUNC, mr_sendto, NULL, br_mr_sendto, 0),

    BRIDGE_FUNC_MAP(0x98, MAP_FUNC, mr_startShake, NULL, br_mr_startShake, 0),
    BRIDGE_FUNC_MAP(0x9c, MAP_FUNC, mr_stopShake, NULL, br_mr_stopShake, 0),
    BRIDGE_FUNC_MAP(0xa0, MAP_FUNC, mr_playSound, NULL, br_mr_playSound, 0),
    BRIDGE_FUNC_MAP(0xa4, MAP_FUNC, mr_stopSound, NULL, br_mr_stopSound, 0),
    BRIDGE_FUNC_MAP(0xa8, MAP_FUNC, mr_dialogCreate, NULL, br_mr_dialogCreate, 0),
    BRIDGE_FUNC_MAP(0xac, MAP_FUNC, mr_dialogRelease, NULL, br_mr_dialogRelease, 0),
    BRIDGE_FUNC_MAP(0xb0, MAP_FUNC, mr_dialogRefresh, NULL, br_mr_dialogRefresh, 0),
    BRIDGE_FUNC_MAP(0xb4, MAP_FUNC, mr_textCreate, NULL, br_mr_textCreate, 0),
    BRIDGE_FUNC_MAP(0xb8, MAP_FUNC, mr_textRelease, NULL, br_mr_textRelease, 0),
    BRIDGE_FUNC_MAP(0xbc, MAP_FUNC, mr_textRefresh, NULL, br_mr_textRefresh, 0),
    BRIDGE_FUNC_MAP(0xc0, MAP_FUNC, mr_editCreate, NULL, br_mr_editCreate, 0),
    BRIDGE_FUNC_MAP(0xc4, MAP_FUNC, mr_editRelease, NULL, br_mr_editRelease, 0),
    BRIDGE_FUNC_MAP(0xc8, MAP_FUNC, mr_editGetText, NULL, br_mr_editGetText, 0),
    BRIDGE_FUNC_MAP(0xd0, MAP_FUNC, decodeImage, NULL, br_decodeImage, 0),
    // BRIDGE_FUNC_MAP(0x98, MAP_FUNC, drawBitmap, NULL, NULL, 0),
};
//////////////////////////////////////////////////////////////////////////////////////////

static struct rb_root root = RB_ROOT;

static void hook_code(uc_engine *uc, uint64_t address, uint32_t size, void *user_data) {
    uIntMap *mobj = uIntMap_search(&root, address);
    if (mobj) {
        BridgeMap *obj = mobj->data;
        if (obj->type == MAP_FUNC) {
#if defined(MRPBOX_DIAGNOSTICS) && defined(__ANDROID__)
            uint32_t arg0 = 0, arg1 = 0, arg2 = 0, arg3 = 0;
            uc_reg_read(uc, UC_ARM_REG_R0, &arg0);
            uc_reg_read(uc, UC_ARM_REG_R1, &arg1);
            uc_reg_read(uc, UC_ARM_REG_R2, &arg2);
            uc_reg_read(uc, UC_ARM_REG_R3, &arg3);
#endif
            if (obj->fn == NULL) {
                char message[160];
                snprintf(message, sizeof(message),
                         "游戏调用了尚未实现的系统函数：%s", obj->name);
#if defined(MRPBOX_DIAGNOSTICS) && defined(__ANDROID__)
                {
                    uint32_t flr = 0;
                    uc_reg_read(uc, UC_ARM_REG_LR, &flr);
                    __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                                        "unimplemented %s lr=0x%08x pc=0x%08x",
                                        obj->name, flr, (uint32_t)address);
                }
#endif
                mrpboxRuntimeError(message);
                /*
                 * Do not fall through into the stub word: that would execute
                 * the address itself as an instruction and usually ends in a
                 * wild jump.  Return 0 to the guest instead.
                 */
                uint32_t zero = 0;
                uc_reg_write(uc, UC_ARM_REG_R0, &zero);
            } else {
                obj->fn(obj, uc);
            }

#if defined(MRPBOX_DIAGNOSTICS) && defined(__ANDROID__)
            {
                uint32_t ret = 0;
                uc_reg_read(uc, UC_ARM_REG_R0, &ret);
                diag_note_api(obj->name, arg0, arg1, arg2, arg3, ret,
                              obj->fn != NULL ? 1u : 0u);
                if (diag_api_interesting(obj->name)) {
                    static int apiCap = 0;
                    if (apiCap < 300) {
                        __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                                            "KEYAPI %s(%08x,%08x,%08x,%08x) ret=%08x%s",
                                            obj->name, arg0, arg1, arg2, arg3, ret,
                                            obj->fn ? "" : " unimpl");
                        apiCap++;
                    }
                }
            }
#endif
            uint32_t _lr;
            uc_reg_read(uc, UC_ARM_REG_LR, &_lr);
            uc_reg_write(uc, UC_ARM_REG_PC, &_lr);
            return;
        }
    }
}

static void *hooks_init(uc_engine *uc, BridgeMap *map, uint32_t mapCount, uint32_t size) {
    uc_err err;
    uc_hook trace;
    BridgeMap *obj;
    uIntMap *mobj;
    uint32_t addr;
    void *ptr = my_mallocExt(size);
    if (!ptr) { mrpboxRuntimeError("MRP bridge out of memory"); return NULL; }
    uint32_t startAddress = toMrpMemAddr(ptr);

    err = uc_hook_add(uc, &trace, UC_HOOK_CODE, hook_code, NULL, startAddress, startAddress + size, 0);
    if (err != UC_ERR_OK) {
        goto end;
    }

    for (int i = 0; i < mapCount; i++) {
        obj = &map[i];
        addr = startAddress + obj->pos;
        if (obj->initFn != NULL) {
            obj->initFn(obj, uc, addr);
        } else {
            if (obj->type == MAP_FUNC) {
                // 默认的函数初始化，初始化为地址值，当PC寄存器执行到该地址时拦截下来进入我们的回调函数
                uc_mem_write(uc, addr, &addr, 4);
            }
        }
        mobj = malloc(sizeof(uIntMap));
        mobj->key = addr;
        mobj->data = obj;
        if (uIntMap_insert(&root, mobj)) {
            free(mobj);
            goto end;
        }
    }
    return ptr;
end:
    my_freeExt(ptr);
    mrpboxRuntimeError("MRP bridge allocation failed");
    return NULL;
}

/*
 * Some MRP games call a stale or uninitialised function pointer that points
 * into a string or into zeroed heap data.  The CPU then decodes those bytes
 * as instructions and eventually raises UC_ERR_INSN_INVALID.  If the bytes at
 * the fault address clearly look like data (ASCII text or zeros), treat the
 * call as if the function returned normally and continue at LR.  This keeps
 * optional callbacks that were never installed from killing the whole game.
 */
static bool fault_pc_is_data(uc_engine *uc, uint32_t pc) {
    uint8_t bytes[4];
    if (uc_mem_read(uc, pc & ~3u, bytes, sizeof(bytes)) != UC_ERR_OK) {
        return true;
    }
    bool printable = true;
    bool zero = true;
    for (int i = 0; i < 4; i++) {
        if (bytes[i] < 0x20 || bytes[i] > 0x7e) {
            printable = false;
        }
        if (bytes[i] != 0) {
            zero = false;
        }
    }
    return printable || zero;
}

static void runCode(uc_engine *uc, uint32_t startAddr, uint32_t stopAddr, bool isThumb) {
    uc_reg_write(uc, UC_ARM_REG_LR, &stopAddr);  // 当程序执行到这里时停止运行(return)

    // Note we start at ADDRESS | 1 to indicate THUMB mode.
    startAddr = isThumb ? (startAddr | 1) : startAddr;

#if defined(MRPBOX_DIAGNOSTICS) && defined(__ANDROID__)
    {
        static int runLogCount = 0;
        if (runLogCount < 20) {
            uint32_t startSp = 0;
            uc_reg_read(uc, UC_ARM_REG_SP, &startSp);
            __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                                "runCode start=0x%08x stop=0x%08x sp=0x%08x",
                                startAddr, stopAddr, startSp);
            runLogCount++;
        }
    }
#endif

    uc_err err;
    int recovered = 0;
    for (;;) {
        if (platformShouldStop()) return;
        platformWaitWhilePaused();
        if (platformShouldStop()) return;
        err = uc_emu_start(uc, startAddr, stopAddr, 0, MRP_INSTRUCTION_SLICE);
        if (g_smcNeedsFlush) {
            uint32_t flushPc = g_smcStopAddr;
            uint32_t flushCpsr = 0;
            g_smcNeedsFlush = 0;
            uc_reg_read(uc, UC_ARM_REG_CPSR, &flushCpsr);
            smc_clear_dirty();
            uc_ctl_flush_tb(uc);
            g_codeFlushes++;
            /* uc_emu_start() picks Thumb from bit 0 of the start address. */
            startAddr = flushPc | ((flushCpsr & 0x20u) ? 1u : 0u);
#if defined(MRPBOX_DIAGNOSTICS) && defined(__ANDROID__)
            if (g_codeFlushes <= 25 || (g_codeFlushes % 2000) == 0) {
                __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                                    "smc flush #%u resume=%08x (thumb=%d) lastW=%08x/%08x",
                                    (unsigned)g_codeFlushes, startAddr,
                                    (flushCpsr & 0x20u) ? 1 : 0,
                                    g_smcLastWAddr, g_smcLastWPc);
            }
#endif
            continue;
        }
#if defined(MRPBOX_DIAGNOSTICS) && defined(__ANDROID__)
        if (err != UC_ERR_OK) {
            uint32_t faultPc = 0, faultLr = 0, faultCpsr = 0, faultSp = 0;
            uc_reg_read(uc, UC_ARM_REG_PC, &faultPc);
            uc_reg_read(uc, UC_ARM_REG_LR, &faultLr);
            uc_reg_read(uc, UC_ARM_REG_CPSR, &faultCpsr);
            uc_reg_read(uc, UC_ARM_REG_SP, &faultSp);
            __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                                "emu error err=%d recovered=%d start=%08x pc=%08x "
                                "lr=%08x cpsr=%08x sp=%08x",
                                (int)err, recovered, startAddr, faultPc, faultLr,
                                faultCpsr, faultSp);
            diag_dump_hex(uc, faultPc & ~3u, 2);
            if (recovered == 0) {
                for (int i = 0; i <= 12; i++) {
                    uint32_t value = 0;
                    uc_reg_read(uc, UC_ARM_REG_R0 + i, &value);
                    __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                                        "fault r%d=0x%08x", i, value);
                }
                diag_dump_pc_ring("fault");
            }
        }
#endif
        if (err == UC_ERR_OK && !platformShouldStop()) {
            uint32_t pc=0,cpsr=0; uc_reg_read(uc,UC_ARM_REG_PC,&pc);
            if (pc != stopAddr) {
                uc_reg_read(uc,UC_ARM_REG_CPSR,&cpsr); startAddr=pc|((cpsr&0x20u)?1u:0u); continue;
            }
        }
        if (err != UC_ERR_INSN_INVALID || recovered >= 4) {
            break;
        }
        uint32_t pc = 0, lr = 0;
        uc_reg_read(uc, UC_ARM_REG_PC, &pc);
        uc_reg_read(uc, UC_ARM_REG_LR, &lr);
        if (lr < 0x10000 || lr == pc || !fault_pc_is_data(uc, pc)) {
            break;
        }
#if defined(MRPBOX_DIAGNOSTICS) && defined(__ANDROID__)
        __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                            "recover data call pc=0x%08x lr=0x%08x", pc, lr);
#endif
        startAddr = lr;
        recovered++;
    }

#if defined(MRPBOX_DIAGNOSTICS) && defined(__ANDROID__)
    {
        static uint32_t lastLoggedSp = 0;
        static int endLogCount = 0;
        uint32_t endSp = 0;
        uc_reg_read(uc, UC_ARM_REG_SP, &endSp);
        if (endSp != lastLoggedSp && endLogCount < 60) {
            __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                                "runCode end sp=0x%08x err=%d", endSp, (int)err);
            lastLoggedSp = endSp;
            endLogCount++;
        }
    }
#endif

    if (err) {
#if defined(MRPBOX_DIAGNOSTICS) && defined(__ANDROID__)
        diag_dump_crash(uc, startAddr, stopAddr, isThumb, err);
#endif
        char message[192];
        snprintf(message, sizeof(message),
                 "游戏执行了无效内存访问，已停止运行。\n错误 %u：%s",
                 (unsigned)err, uc_strerror(err));
        mrpboxRuntimeError(message);
    }
}

uc_err bridge_init(uc_engine *uc) {

    /*
     * Self-modifying code tracking.  Always enabled: several MRP titles
     * unpack their own code in place and Unicorn would otherwise keep
     * running the stale translated blocks (0x2f705c in gzssj).
     */
    {
        uint64_t heapBegin = (uint64_t)MEMORY_MANAGER_ADDRESS;
        uint64_t heapEnd = heapBegin + (uint64_t)getMemorySize();
        uc_hook smcWrite;
        uc_hook_add(uc, &smcWrite, UC_HOOK_MEM_WRITE, diag_hook_code_write, NULL,
                    heapBegin, heapEnd - 1, 0);
        uc_hook smcBlock;
        uc_hook_add(uc, &smcBlock, UC_HOOK_BLOCK, diag_hook_block_smc, NULL,
                    (uint64_t)1, (uint64_t)0, 0);
    }
#if 0
    /* Block-level tracing is intentionally off: it slows guest code a lot. */
    {
        uc_hook diagTrace;
        uc_hook_add(uc, &diagTrace, UC_HOOK_BLOCK, diag_hook_block, NULL,
                    (uint64_t)1, (uint64_t)0, 0);
    }
#endif
#if defined(MRPBOX_DIAGNOSTICS) && defined(__ANDROID__)
    if (diag_deep_trace_enabled()) {
        uc_hook diagMalloc;
        uc_err hookErr = uc_hook_add(uc, &diagMalloc, UC_HOOK_CODE,
                                     diag_hook_setter, NULL,
                                     (uint64_t)0x2bfba0, (uint64_t)0x2bfba0, 0);
        __android_log_print(ANDROID_LOG_ERROR, DIAG_TAG,
                            "setter hook err=%d", (int)hookErr);
        uc_hook diagRead1, diagRead2;
        uc_hook_add(uc, &diagRead1, UC_HOOK_CODE, diag_hook_read, NULL,
                    (uint64_t)0x2d1b18, (uint64_t)0x2d1b18, 0);
        uc_hook_add(uc, &diagRead2, UC_HOOK_CODE, diag_hook_read, NULL,
                    (uint64_t)0x2d1b26, (uint64_t)0x2d1b26, 0);
        uc_hook diagStreamOpen1, diagStreamOpen2;
        uc_hook_add(uc, &diagStreamOpen1, UC_HOOK_CODE, diag_hook_stream_open, NULL,
                    (uint64_t)0x2c1d28, (uint64_t)0x2c1d28, 0);
        uc_hook_add(uc, &diagStreamOpen2, UC_HOOK_CODE, diag_hook_stream_open, NULL,
                    (uint64_t)0x2c1d44, (uint64_t)0x2c1d44, 0);
        uc_hook diagAsmMallocRet;
        uc_hook_add(uc, &diagAsmMallocRet, UC_HOOK_CODE, diag_hook_asm_malloc_ret, NULL,
                    (uint64_t)0xb3108, (uint64_t)0xb3108, 0);
        uc_hook diagAllocTrace;
        (void)diagAllocTrace;
        uc_hook diagWrapCode;
        uc_hook_add(uc, &diagWrapCode, UC_HOOK_CODE, diag_hook_code, NULL,
                    (uint64_t)0x2f7d60, (uint64_t)0x2f7d90, 0);
        uc_hook diagPcRing;
        uc_hook_add(uc, &diagPcRing, UC_HOOK_CODE, diag_hook_pc_ring, NULL,
                    (uint64_t)1, (uint64_t)0, 0);
        uc_hook diagRtFree;
        uc_hook_add(uc, &diagRtFree, UC_HOOK_CODE, diag_hook_rt_free, NULL,
                    (uint64_t)0xb6488, (uint64_t)0xb6488, 0);
        uc_hook diagRtMalloc;
        uc_hook_add(uc, &diagRtMalloc, UC_HOOK_CODE, diag_hook_rt_malloc, NULL,
                    (uint64_t)0xb6368, (uint64_t)0xb6368, 0);
        uc_hook diagMem1, diagMem2, diagMem3, diagMem4;
        uc_hook_add(uc, &diagMem1, UC_HOOK_CODE, diag_hook_mem_call, NULL,
                    (uint64_t)0xaf5c0, (uint64_t)0xaf5c0, 0);
        uc_hook_add(uc, &diagMem2, UC_HOOK_CODE, diag_hook_mem_call, NULL,
                    (uint64_t)0xaf4d8, (uint64_t)0xaf4d8, 0);
        uc_hook_add(uc, &diagMem3, UC_HOOK_CODE, diag_hook_mem_call, NULL,
                    (uint64_t)0xaf580, (uint64_t)0xaf580, 0);
        uc_hook_add(uc, &diagMem4, UC_HOOK_CODE, diag_hook_mem_call, NULL,
                    (uint64_t)0xaf5f4, (uint64_t)0xaf5f4, 0);
        uc_hook diagVeneer1, diagVeneer2;
        uc_hook_add(uc, &diagVeneer1, UC_HOOK_CODE, diag_hook_veneer, NULL,
                    (uint64_t)0x2d45f4, (uint64_t)0x2d45f4, 0);
        uc_hook_add(uc, &diagVeneer2, UC_HOOK_CODE, diag_hook_veneer, NULL,
                    (uint64_t)0x2d45fc, (uint64_t)0x2d45fc, 0);
    }
#endif
    uint32_t len = 4 * countof(mr_table_funcMap);  // 因为都是指针，所以直接可以算出来总内存大小
    mr_table = hooks_init(uc, mr_table_funcMap, countof(mr_table_funcMap), len);

    if (!mr_table) return UC_ERR_NOMEM;

    /*
     * mr_screen_w / mr_screen_h are MAP_DATA slots.  The platform has to
     * provide guest memory for them; leaving them NULL breaks EXTs that read
     * the resolution directly from the table.
     */
    g_screenInfoGuest = my_mallocExt(2 * sizeof(uint32_t));
    if (g_screenInfoGuest != NULL) {
        int screenW = SCREEN_WIDTH;
        int screenH = SCREEN_HEIGHT;
        getScreenResolution(&screenW, &screenH);
        g_screenInfoGuest[0] = (uint32_t)screenW;
        g_screenInfoGuest[1] = (uint32_t)screenH;
        ((uint32_t *)mr_table)[0x170 / 4] = toMrpMemAddr(&g_screenInfoGuest[0]);
        ((uint32_t *)mr_table)[0x174 / 4] = toMrpMemAddr(&g_screenInfoGuest[1]);
    }

    dsm_require_funcs = hooks_init(uc, dsm_require_funcs_funcMap, countof(dsm_require_funcs_funcMap), sizeof(guest_dsm_require_funcs_t));
    if (!dsm_require_funcs) return UC_ERR_NOMEM;
#ifdef __EMSCRIPTEN__
    ((guest_dsm_require_funcs_t *)dsm_require_funcs)->flags = FLAG_USE_UTF8_FS;  // wasm文件系统是UTF8编码
#else
    ((guest_dsm_require_funcs_t *)dsm_require_funcs)->flags = FLAG_USE_UTF8_EDIT;  // windows下文件系统是GBK编码，编辑框暂时用复制粘贴代替（需要utf8编码）
#endif

    mr_c_event = my_mallocExt(sizeof(event_t));
    dsm_event = my_mallocExt(sizeof(event_t));
    mr_start_dsm_param = my_mallocExt(sizeof(guest_start_t));
    if (!mr_c_event || !dsm_event || !mr_start_dsm_param) return UC_ERR_NOMEM;
    return UC_ERR_OK;
}

void bridge_close(void) {
    struct rb_node *node;
    while ((node=rb_first(&root))) {
        uIntMap *entry=rb_entry(node,uIntMap,node); rb_erase(node,&root); free(entry);
    }
    mr_table=NULL; g_screenInfoGuest=NULL; mr_c_function_P=NULL;
    dsm_require_funcs=NULL; mr_c_event=NULL; dsm_event=NULL; mr_start_dsm_param=NULL;
    mr_extHelper_addr=0; smc_clear_dirty(); g_smcNeedsFlush=0;
}

uc_err bridge_ext_init(uc_engine *uc) {
    uint32_t v = toMrpMemAddr(mr_table);
    uc_mem_write(uc, CODE_ADDRESS, &v, 4);  // 设置mr_table

    v = 1;  // 传参数1 使用mr_extHelper，因为mr_helper会有刷屏操作
    uc_reg_write(uc, UC_ARM_REG_R0, &v);

    // 执行ext内的mr_c_function_load()
    runCode(uc, CODE_ADDRESS + 8, CODE_ADDRESS, false);

    // mr_c_function.start_of_ER_RW 会被写入r9(SB)，指向的内存是用来存放全局变量的
    return UC_ERR_OK;
}

static int32_t bridge_mr_extHelper(uc_engine *uc, uint32_t code, uint32_t input, uint32_t input_len) {
    // int32 (*mr_extHelper)(void* P, int32 code, uint8* input, int32 input_len);
    uint32_t v = toMrpMemAddr(mr_c_function_P);
    uc_reg_write(uc, UC_ARM_REG_R0, &v);          // p
    uc_reg_write(uc, UC_ARM_REG_R1, &code);       // code
    uc_reg_write(uc, UC_ARM_REG_R2, &input);      // input
    uc_reg_write(uc, UC_ARM_REG_R3, &input_len);  // input_len

    runCode(uc, mr_extHelper_addr, CODE_ADDRESS, false);
    uc_reg_read(uc, UC_ARM_REG_R0, &v);
    return v;
}

static inline int32_t bridge_mr_event(uc_engine *uc, int32_t code, int32_t param0, int32_t param1) {
    mr_c_event->code = code;
    mr_c_event->p0 = param0;
    mr_c_event->p1 = param1;
    return bridge_mr_extHelper(uc, 1, toMrpMemAddr(mr_c_event), sizeof(event_t));
}

// 执行网络通信的回调
int32_t bridge_dsm_network_cb(uc_engine *uc, uint32_t addr, int32_t p0, uint32_t p1) {
    if (pthread_mutex_lock(&mutex) != 0) {
        mrpboxRuntimeError("MRP bridge lock failed");
        return MR_FAILED;
    }
    uint32_t ret, r9;
    uc_reg_read(uc, UC_ARM_REG_R9, &r9);

    // 因为回调不是从mr_extHelper调用，因此需要手动设置r9
    uc_reg_write(uc, UC_ARM_REG_R9, &mr_c_function_P->start_of_ER_RW);
    // 实际上这个r9值被设置成mythroad层的，因为mythroad层的lua部分也会调用
    // 因此由mythroad层去区分是mythroad层的回调函数还是mrp层的回调函数，这就是userData存在的意义

    uc_reg_write(uc, UC_ARM_REG_R0, &p0);
    uc_reg_write(uc, UC_ARM_REG_R1, &p1);
    runCode(uc, addr, CODE_ADDRESS, false);

    uc_reg_write(uc, UC_ARM_REG_R9, &r9);  // 恢复r9
    uc_reg_read(uc, UC_ARM_REG_R0, &ret);
    if (pthread_mutex_unlock(&mutex) != 0) {
        mrpboxRuntimeError("MRP bridge lock failed");
        return MR_FAILED;
    }
    return ret;
}

int32_t bridge_dsm_mr_start_dsm(uc_engine *uc, char *filename, char *ext, char *entry) {
    if (pthread_mutex_lock(&mutex) != 0) {
        mrpboxRuntimeError("MRP bridge lock failed");
        return MR_FAILED;
    }

    mr_start_dsm_param->filename = copyStrToMrp(filename);
    mr_start_dsm_param->ext = copyStrToMrp(ext);
    mr_start_dsm_param->entry = entry ? copyStrToMrp(entry) : 0;

    int32_t v = bridge_mr_event(uc, MR_START_DSM, toMrpMemAddr(mr_start_dsm_param), 0);

    my_freeExt(getMrpMemPtr((uint32_t)mr_start_dsm_param->filename));
    mr_start_dsm_param->filename = 0;

    my_freeExt(getMrpMemPtr((uint32_t)mr_start_dsm_param->ext));
    mr_start_dsm_param->ext = 0;

    if (entry) {
        my_freeExt(getMrpMemPtr((uint32_t)mr_start_dsm_param->entry));
    }

    if (pthread_mutex_unlock(&mutex) != 0) {
        mrpboxRuntimeError("MRP bridge lock failed");
        return MR_FAILED;
    }
    return v;
}

int32_t bridge_dsm_mr_pauseApp(uc_engine *uc) {
    if (pthread_mutex_lock(&mutex) != 0) {
        mrpboxRuntimeError("MRP bridge lock failed");
        return MR_FAILED;
    }
    int32_t v = bridge_mr_event(uc, MR_PAUSEAPP, 0, 0);
    if (pthread_mutex_unlock(&mutex) != 0) {
        mrpboxRuntimeError("MRP bridge lock failed");
        return MR_FAILED;
    }
    return v;
}

int32_t bridge_dsm_mr_resumeApp(uc_engine *uc) {
    if (pthread_mutex_lock(&mutex) != 0) {
        mrpboxRuntimeError("MRP bridge lock failed");
        return MR_FAILED;
    }
    int32_t v = bridge_mr_event(uc, MR_RESUMEAPP, 0, 0);
    if (pthread_mutex_unlock(&mutex) != 0) {
        mrpboxRuntimeError("MRP bridge lock failed");
        return MR_FAILED;
    }
    return v;
}

int32_t bridge_dsm_mr_timer(uc_engine *uc) {
    if (pthread_mutex_lock(&mutex) != 0) {
        mrpboxRuntimeError("MRP bridge lock failed");
        return MR_FAILED;
    }
    int32_t v = bridge_mr_event(uc, MR_TIMER, 0, 0);
    if (pthread_mutex_unlock(&mutex) != 0) {
        mrpboxRuntimeError("MRP bridge lock failed");
        return MR_FAILED;
    }
    return v;
}

int32_t bridge_dsm_mr_event(uc_engine *uc, int32_t code, int32_t p0, int32_t p1) {
    if (pthread_mutex_lock(&mutex) != 0) {
        mrpboxRuntimeError("MRP bridge lock failed");
        return MR_FAILED;
    }
    dsm_event->code = code;
    dsm_event->p0 = p0;
    dsm_event->p1 = p1;
    int32_t v = bridge_mr_event(uc, MR_EVENT, toMrpMemAddr(dsm_event), 0);
    if (pthread_mutex_unlock(&mutex) != 0) {
        mrpboxRuntimeError("MRP bridge lock failed");
        return MR_FAILED;
    }
    return v;
}

int32_t bridge_dsm_init(uc_engine *uc) {
    if (pthread_mutex_lock(&mutex) != 0) {
        mrpboxRuntimeError("MRP bridge lock failed");
        return MR_FAILED;
    }
    int32_t v = bridge_mr_event(uc, DSM_INIT, toMrpMemAddr(dsm_require_funcs), 0);

    if (pthread_mutex_unlock(&mutex) != 0) {
        mrpboxRuntimeError("MRP bridge lock failed");
        return MR_FAILED;
    }
    if (v == CORE_VER) {
        return MR_SUCCESS;
    }
    return MR_FAILED;
}
