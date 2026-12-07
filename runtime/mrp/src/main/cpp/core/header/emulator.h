#ifndef __MRPBOX__H__
#define __MRPBOX__H__

#include <ctype.h>
#include <inttypes.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>

#include "utils.h"

#define SCREEN_WIDTH 240
#define SCREEN_HEIGHT 320

#define CODE_ADDRESS 0x80000       // 代码段的起始地址
#define CODE_SIZE 1024 * 1024 * 1  // 代码段长度

// cfunction.ext 的 mr_getScreenInfo() 被打补丁为从这里读取屏幕尺寸。
// 该地址位于代码段末尾，不会与 ext 文件内容或栈重叠。
#define SCREEN_INFO_ADDRESS (CODE_ADDRESS + 0x7F000)

#define STACK_ADDRESS (CODE_ADDRESS + CODE_SIZE)  // 栈开始地址
#define STACK_SIZE 1024 * 1024 * 1                // 栈大小

#define MEMORY_MANAGER_ADDRESS (STACK_ADDRESS + STACK_SIZE)  // 由malloc和free管理的模拟器内存
#define MEMORY_MANAGER_DEFAULT_SIZE (1024 * 1024 * 8)
#define MEMORY_MANAGER_MIN_SIZE (1024 * 1024 * 2)
#define MEMORY_MANAGER_MAX_SIZE (1024 * 1024 * 128)
#define MEMORY_MANAGER_SIZE MEMORY_MANAGER_DEFAULT_SIZE

#define START_ADDRESS CODE_ADDRESS

void *getMrpMemPtr(uint32_t addr);
uint32_t toMrpMemAddr(void *ptr);

int32_t event(int32_t code, int32_t p1, int32_t p2);
int32_t timer();
void pollNetwork(void);
void setStartupMrpPath(const char *path);
void mrpboxRuntimeError(const char *message);
void setMemorySizeMb(int mb);
uint32_t getMemorySize(void);
void setScreenResolution(int width, int height);
void getScreenResolution(int *width, int *height);
int startEmulator();
void stopEmulator(void);
int32_t pauseEmulator();
int32_t resumeEmulator();

#endif
