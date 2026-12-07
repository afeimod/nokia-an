/* Standalone regression against real Unicorn; production sources stay read-only.
 * Exercises count slicing across a self-addressed ABI stub in ARM and Thumb.
 * The optional block hook simulates the production SMC stop/flush/restart path;
 * it does not test discovery of actual self-modifying guest instructions. */
#include <unicorn/unicorn.h>
#include <unicorn/arm.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>

#define CHECK(operation) do { \
    uc_err error_ = (operation); \
    if (error_) { \
        fprintf(stderr, "%s: %s\n", #operation, uc_strerror(error_)); \
        exit(1); \
    } \
} while (0)
#define STUB 0x28029c
#define SLICES 2000

static unsigned calls, last_value, wrong, smc_pending, smc_pc;
static unsigned smc_last_calls, smc_stops, enable_smc;

static void bridge(uc_engine *uc, uint64_t address, uint32_t size, void *unused) {
    (void)size;
    (void)unused;
    uint32_t r0, lr;
    CHECK(uc_reg_read(uc, UC_ARM_REG_R0, &r0));
    CHECK(uc_reg_read(uc, UC_ARM_REG_LR, &lr));
    if (address != STUB || r0 != last_value + 1) {
        fprintf(stderr, "FAIL hook address=%x R0=%u prior=%u LR=%x\n",
                (unsigned)address, r0, last_value, lr);
        wrong++;
        CHECK(uc_emu_stop(uc));
        return;
    }
    last_value = r0;
    calls++;
    CHECK(uc_reg_write(uc, UC_ARM_REG_PC, &lr));
}

static void smc_block(uc_engine *uc, uint64_t address, uint32_t size, void *unused) {
    (void)size;
    (void)unused;
    if (enable_smc && address == STUB && calls % 17 == 0 && smc_last_calls != calls) {
        smc_last_calls = calls;
        smc_pc = (uint32_t)address;
        smc_pending = 1;
        smc_stops++;
        CHECK(uc_emu_stop(uc));
    }
}

static int test(int guest_thumb, int stub_thumb, size_t count, int smc) {
    uc_engine *uc;
    uc_hook code_hook, block_hook;
    uint32_t words[64];
    calls = last_value = wrong = smc_pending = smc_stops = 0;
    smc_last_calls = ~0u;
    enable_smc = smc;
    CHECK(uc_open(UC_ARCH_ARM, UC_MODE_ARM, &uc));
    CHECK(uc_mem_map(uc, 0x10000, 0x1000, UC_PROT_ALL));
    CHECK(uc_mem_map(uc, 0x280000, 0x1000, UC_PROT_ALL));
    for (unsigned i = 0; i < 64; i++) words[i] = 0x280280 + i * 4;
    CHECK(uc_mem_write(uc, 0x280280, words, sizeof(words)));
    const uint32_t arm[] = {0xe2800001, 0xe12fff33, 0xeafffffc}; /* add; blx r3; b loop */
    const uint16_t thumb[] = {0x3001, 0x4798, 0xe7fc}; /* adds; blx r3; b loop */
    CHECK(uc_mem_write(uc, 0x10000, guest_thumb ? (const void *)thumb : (const void *)arm,
                       guest_thumb ? sizeof(thumb) : sizeof(arm)));
    CHECK(uc_hook_add(uc, &block_hook, UC_HOOK_BLOCK, smc_block, NULL, STUB, STUB));
    CHECK(uc_hook_add(uc, &code_hook, UC_HOOK_CODE, bridge, NULL, 0x280280, 0x28037f));
    uint32_t r3 = STUB | (stub_thumb ? 1 : 0);
    uint32_t start = 0x10000 | (guest_thumb ? 1 : 0);
    CHECK(uc_reg_write(uc, UC_ARM_REG_R3, &r3));
    for (int i = 0; i < SLICES; i++) {
        uc_err error = uc_emu_start(uc, start, 0x10800, 0, count);
        uint32_t pc, cpsr;
        CHECK(uc_reg_read(uc, UC_ARM_REG_PC, &pc));
        CHECK(uc_reg_read(uc, UC_ARM_REG_CPSR, &cpsr));
        if (error || wrong) {
            fprintf(stderr, "FAIL emu error=%d pc=%x CPSR=%x\n", error, pc, cpsr);
            wrong++;
            break;
        }
        if (smc_pending) {
            smc_pending = 0;
            CHECK(uc_ctl_flush_tb(uc));
            pc = smc_pc;
        }
        int guest_pc = pc == 0x10000 || pc == (guest_thumb ? 0x10002 : 0x10004) ||
                       pc == (guest_thumb ? 0x10004 : 0x10008);
        if ((!guest_pc && pc != STUB) ||
                ((cpsr & 0x20) != 0) != (guest_pc ? guest_thumb : stub_thumb)) {
            fprintf(stderr, "FAIL resume pc=%x CPSR=%x guestThumb=%d stubThumb=%d\n",
                    pc, cpsr, guest_thumb, stub_thumb);
            wrong++;
            break;
        }
        start = pc | ((cpsr & 0x20) ? 1 : 0);
    }
    uint32_t r0;
    CHECK(uc_reg_read(uc, UC_ARM_REG_R0, &r0));
    if (r0 != calls && r0 != calls + 1) {
        fprintf(stderr, "FAIL final R0=%u calls=%u\n", r0, calls);
        wrong++;
    }
    printf("guest=%s stub=%s count=%zu smc=%d calls=%u smcStops=%u wrong=%u\n",
           guest_thumb ? "Thumb" : "ARM", stub_thumb ? "Thumb" : "ARM",
           count, smc, calls, smc_stops, wrong);
    CHECK(uc_close(uc));
    return wrong ? 1 : 0;
}

int main(void) {
    for (int smc = 0; smc < 2; smc++)
        for (int guest = 0; guest < 2; guest++)
            for (int stub = 0; stub < 2; stub++)
                for (size_t count = 1; count <= 8; count++)
                    if (test(guest, stub, count, smc)) return 1;
    puts("PASS: 64 combinations, 128000 instruction-count slices");
    return 0;
}
