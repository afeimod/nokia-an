#include <jni.h>

#include <android/bitmap.h>
#if defined(MRPBOX_DIAGNOSTICS) && defined(__ANDROID__)
#include <android/log.h>
#endif
#include <dirent.h>
#include <errno.h>
#include <pthread.h>
#include <stdint.h>
#include <stdatomic.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/resource.h>
#include <time.h>
#include <unistd.h>

#include "./header/bridge.h"
#include "./header/memory.h"
#include "./header/types.h"
#include "./header/emulator.h"
#include "./header/fileLib.h"
#include "./header/network.h"

#define MR_DIALOG_KEY_OK 0
#define MR_DIALOG_KEY_CANCEL 1

#define FRAME_MAX_WIDTH 1280
#define FRAME_MAX_HEIGHT 1280

typedef struct {
    int type;
    int a;
    int b;
    int c;
    char *text;
} EmuEvent;

enum {
    EV_KEY = 1,
    EV_MOUSE = 2,
    EV_DIALOG = 3,
    EV_PAUSE = 4,
    EV_RESUME = 5,
    EV_EXIT_EVENT = 6,
    EV_QUIT = 7,
};

#define EVENT_QUEUE_SIZE 512

static pthread_mutex_t g_queueLock = PTHREAD_MUTEX_INITIALIZER;
static pthread_cond_t g_queueCond = PTHREAD_COND_INITIALIZER;
static EmuEvent g_queue[EVENT_QUEUE_SIZE];
static int g_queueHead = 0;
static int g_queueTail = 0;

static pthread_mutex_t g_fbLock = PTHREAD_MUTEX_INITIALIZER;
static uint16_t *g_frame = NULL;
static uint16_t *g_frameFront = NULL;
static int g_frameWidth = SCREEN_WIDTH;
static int g_frameHeight = SCREEN_HEIGHT;
static int g_framePixels = SCREEN_WIDTH * SCREEN_HEIGHT;
static uint32_t g_frameSeq = 0;
static uint32_t g_lastCopiedSeq = 0;
static int g_frameDirty = 0;
static int g_frameReplay = 0;
static int g_pendingWidth = SCREEN_WIDTH;
static int g_pendingHeight = SCREEN_HEIGHT;

static int clampDimension(int value) {
    if (value < 120) {
        return 120;
    }
    if (value > FRAME_MAX_WIDTH) {
        return FRAME_MAX_WIDTH;
    }
    return value;
}

#define MIN_SPEED_PERCENT 25
#define MAX_SPEED_PERCENT 2000

static pthread_mutex_t g_timerLock = PTHREAD_MUTEX_INITIALIZER;
static int g_timerInterval = 0;
static int g_timerBaseInterval = 0;
static int g_speedPercent = 100;
static int64_t g_nextTimer = 0;

static _Atomic int g_stop = 0;
static _Atomic int g_requestedPaused = 0;
static int g_paused = 0;
static int g_controlCallback = 0;
static uint16_t *g_frameStorage = NULL;
static volatile int g_started = 0;
static pthread_t g_emuThread;

static int scaledTimerInterval(int base);

static JavaVM *g_vm = NULL;
static jclass g_activityClass = NULL;
static jmethodID g_midShowDialog = NULL;
static jmethodID g_midShowEdit = NULL;
static jmethodID g_midHideDialog = NULL;
static jmethodID g_midExit = NULL;
static jmethodID g_midStarted = NULL;
static jmethodID g_midError = NULL;
static jmethodID g_midPlaySound = NULL;
static jmethodID g_midStopSound = NULL;

static char *g_holdText = NULL;
static int g_editUtf8 = 0;
/* Only the emulator thread owns a reply deferred across the host editor pause. */
static EmuEvent g_pendingDialog;
static int g_hasPendingDialog = 0;

int platformShouldStop(void) { return atomic_load(&g_stop); }
void platformWaitWhilePaused(void) {
    if (g_controlCallback) return;
    pthread_mutex_lock(&g_queueLock);
    while (g_requestedPaused && !g_stop) pthread_cond_wait(&g_queueCond,&g_queueLock);
    pthread_mutex_unlock(&g_queueLock);
}

static int64_t nowMs(void) {
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return (int64_t)ts.tv_sec * 1000 + ts.tv_nsec / 1000000;
}

static JNIEnv *getJniEnv(void) {
    JNIEnv *env = NULL;
    if (g_vm == NULL) {
        return NULL;
    }
    jint r = (*g_vm)->GetEnv(g_vm, (void **)&env, JNI_VERSION_1_6);
    if (r == JNI_EDETACHED) {
        if ((*g_vm)->AttachCurrentThread(g_vm, &env, NULL) != JNI_OK) {
            return NULL;
        }
    } else if (r != JNI_OK) {
        return NULL;
    }
    return env;
}

/* JNI strings are UTF-16, exactly the guest's code units with different byte
 * order. NewStringUTF/GetStringUTFChars use modified UTF-8 and corrupt non-BMP
 * text if paired with a standard UTF-8 converter. Keep the entire roundtrip in
 * UTF-16 and put the response into guest-owned memory only on its engine thread. */
#define EDIT_MAX_UNITS 65535u
static size_t ucs2beLenBytes(const char *s) {
    if (!s) return 0;
    size_t n = 0;
    while (n < EDIT_MAX_UNITS * 2 && (s[n] || s[n + 1])) n += 2;
    return n;
}

/* A few shipped applications (notably MiniPC) call the edit platform with
 * standard UTF-8 rather than the documented UTF-16BE. Recognize strictly valid
 * multibyte UTF-8; ordinary zero-prefixed UTF-16 ASCII remains unambiguous. */
static uint32_t readUtf8(const unsigned char **cursor) {
    const unsigned char *p=*cursor;
    uint32_t cp=*p++; int extra=0;
    if (cp>=0xc2 && cp<=0xdf) { cp&=0x1f; extra=1; }
    else if (cp>=0xe0 && cp<=0xef) { cp&=0x0f; extra=2; }
    else if (cp>=0xf0 && cp<=0xf4) { cp&=7; extra=3; }
    else if (cp>=0x80) return 0xffffffffu;
    for (int i=0;i<extra;i++) {
        if ((*p&0xc0)!=0x80) return 0xffffffffu;
        cp=(cp<<6)|(*p++&0x3f);
    }
    if ((extra==1 && cp<0x80) || (extra==2 && cp<0x800) ||
        (extra==3 && cp<0x10000) || cp>0x10ffff || (cp>=0xd800 && cp<=0xdfff)) return 0xffffffffu;
    *cursor=p; return cp;
}

static int isUtf8GuestText(const char *text) {
    if (!text) return 0;
    const unsigned char *p=(const unsigned char *)text, *start=p;
    int multibyte=0;
    while (*p && p-start<EDIT_MAX_UNITS*2) {
        if (*p>=0x80) multibyte=1;
        if (readUtf8(&p)==0xffffffffu) return 0;
    }
    return multibyte && p-start<EDIT_MAX_UNITS*2;
}

static jstring jniStringGuest(JNIEnv *env, const char *text, int utf8) {
    size_t capacity=utf8 ? strnlen(text ? text : "", EDIT_MAX_UNITS*2) : ucs2beLenBytes(text)/2;
    jchar *units=malloc((capacity ? capacity : 1)*sizeof(jchar));
    if (!units) return NULL;
    size_t count=0;
    if (utf8) {
        const unsigned char *p=(const unsigned char *)(text ? text : "");
        while (*p && count<capacity) {
            uint32_t cp=readUtf8(&p);
            if (cp==0xffffffffu) break;
            if (cp>=0x10000) { cp-=0x10000; units[count++]=0xd800|(cp>>10); units[count++]=0xdc00|(cp&0x3ff); }
            else units[count++]=(jchar)cp;
        }
    } else {
        for (;count<capacity;count++) units[count]=((uint16_t)(uint8_t)text[count*2]<<8)|(uint8_t)text[count*2+1];
    }
    jstring result=(*env)->NewString(env,units,(jsize)count);
    free(units);return result;
}

static void jniShowDialog(const char *title, const char *text, int type) {
    JNIEnv *env = getJniEnv();
    if (!env || !g_activityClass || !g_midShowDialog) return;
    int utf8 = isUtf8GuestText(title) || isUtf8GuestText(text);
    jstring jt = jniStringGuest(env, title, utf8), jx = jniStringGuest(env, text, utf8);
    if (jt && jx) (*env)->CallStaticVoidMethod(env, g_activityClass, g_midShowDialog, jt, jx, (jint)type);
    if (jt) (*env)->DeleteLocalRef(env, jt);
    if (jx) (*env)->DeleteLocalRef(env, jx);
}

static void jniShowEdit(const char *title, const char *text, int type, int maxSize) {
    JNIEnv *env = getJniEnv();
    if (!env || !g_activityClass || !g_midShowEdit) return;
    jstring jt = jniStringGuest(env, title, g_editUtf8), jx = jniStringGuest(env, text, g_editUtf8);
    if (jt && jx) (*env)->CallStaticVoidMethod(env, g_activityClass, g_midShowEdit, jt, jx, (jint)type, (jint)maxSize);
    if (jt) (*env)->DeleteLocalRef(env, jt);
    if (jx) (*env)->DeleteLocalRef(env, jx);
}

static void jniHideDialog(void) {
    JNIEnv *env = getJniEnv();
    if (env == NULL || g_activityClass == NULL || g_midHideDialog == NULL) {
        return;
    }
    (*env)->CallStaticVoidMethod(env, g_activityClass, g_midHideDialog);
}

static void jniExit(void) {
    JNIEnv *env = getJniEnv();
    if (env == NULL || g_activityClass == NULL || g_midExit == NULL) {
        return;
    }
    (*env)->CallStaticVoidMethod(env, g_activityClass, g_midExit);
}

/**
 * Called by the emulator core when guest code cannot continue.  Stop the
 * emulator loop and show a normal Android dialog instead of terminating the
 * process.
 */
void mrpboxRuntimeError(const char *message) {
    g_stop = 1;
    JNIEnv *env=getJniEnv();
    if (env && g_activityClass && g_midError) {
        jstring text=(*env)->NewStringUTF(env,message?message:"MRP engine error");
        if (text) { (*env)->CallStaticVoidMethod(env,g_activityClass,g_midError,text); (*env)->DeleteLocalRef(env,text); }
    }
    pthread_cond_broadcast(&g_queueCond);
}

/* ------------------------------------------------------------------ */
/* Audio bridge                                                        */
/* ------------------------------------------------------------------ */

int32_t android_playSound(int32_t type, const void *data, uint32_t dataLen, int32_t loop) {
    JNIEnv *env = getJniEnv();
    if (env == NULL || g_activityClass == NULL || g_midPlaySound == NULL ||
        data == NULL || dataLen == 0 || dataLen > 32 * 1024 * 1024) {
        return MR_FAILED;
    }

    jbyteArray bytes = (*env)->NewByteArray(env, (jsize)dataLen);
    if (bytes == NULL) {
        return MR_FAILED;
    }
    (*env)->SetByteArrayRegion(env, bytes, 0, (jsize)dataLen, (const jbyte *)data);
    jint ret = (*env)->CallStaticIntMethod(env, g_activityClass, g_midPlaySound,
                                           (jint)type, bytes, (jint)loop);
    (*env)->DeleteLocalRef(env, bytes);
    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionClear(env);
        return MR_FAILED;
    }
    return ret == 0 ? MR_SUCCESS : MR_FAILED;
}

int32_t android_stopSound(int32_t type) {
    JNIEnv *env = getJniEnv();
    if (env == NULL || g_activityClass == NULL || g_midStopSound == NULL) {
        return MR_FAILED;
    }
    jint ret = (*env)->CallStaticIntMethod(env, g_activityClass, g_midStopSound, (jint)type);
    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionClear(env);
        return MR_FAILED;
    }
    return ret == 0 ? MR_SUCCESS : MR_FAILED;
}

/* ------------------------------------------------------------------ */
/* Dialog / text / edit platform interface                              */
/* ------------------------------------------------------------------ */

int32_t dialogCreate(const char *title, const char *text, int32_t type) {
    jniShowDialog(title, text, type);
    return 1234;
}

int32_t dialogRelease(int32_t dialog) {
    jniHideDialog();
    return MR_SUCCESS;
}

int32_t dialogRefresh(int32_t dialog, const char *title, const char *text, int32_t type) {
    jniShowDialog(title, text, type);
    return MR_SUCCESS;
}

int32_t textCreate(const char *title, const char *text, int32_t type) {
    return dialogCreate(title, text, type);
}

int32_t textRelease(int32_t handle) {
    jniHideDialog();
    return MR_SUCCESS;
}

int32_t textRefresh(int32_t handle, const char *title, const char *text) {
    return dialogRefresh(handle, title, text, -1);
}

/* Allocate before releasing the previous value: a guest may pass its previous
 * editGetText() pointer as editCreate()'s initial value. This storage remains in
 * mapped guest memory until editRelease(), as required by the platform ABI. */
static int replaceHoldText(const char *text, size_t len, int terminator) {
    char *copy=my_mallocExt((uint32_t)len+terminator);
    if (!copy) return MR_FAILED;
    if (len) memcpy(copy,text,len);
    memset(copy+len,0,terminator);
    if (g_holdText) my_freeExt(g_holdText);
    g_holdText=copy;return MR_SUCCESS;
}

static int setHoldTextUcs2be(const char *text) {
    size_t len=ucs2beLenBytes(text);
    if (!g_editUtf8) return replaceHoldText(text,len,2);
    /* Return the same encoding the application used to create its editor. */
    char *utf8=malloc(len*2+1);
    if (!utf8) return MR_FAILED;
    size_t n=0;
    for (size_t i=0;i<len;i+=2) {
        uint32_t cp=((uint16_t)(uint8_t)text[i]<<8)|(uint8_t)text[i+1];
        if (cp>=0xd800 && cp<=0xdbff && i+3<len) {
            uint32_t lo=((uint16_t)(uint8_t)text[i+2]<<8)|(uint8_t)text[i+3];
            if (lo>=0xdc00 && lo<=0xdfff) { cp=0x10000+((cp-0xd800)<<10)+(lo-0xdc00);i+=2; }
        }
        if (cp>=0xd800 && cp<=0xdfff) cp=0xfffd;
        if (cp<0x80) utf8[n++]=(char)cp;
        else if (cp<0x800) { utf8[n++]=(char)(0xc0|(cp>>6));utf8[n++]=(char)(0x80|(cp&63)); }
        else if (cp<0x10000) { utf8[n++]=(char)(0xe0|(cp>>12));utf8[n++]=(char)(0x80|((cp>>6)&63));utf8[n++]=(char)(0x80|(cp&63)); }
        else { utf8[n++]=(char)(0xf0|(cp>>18));utf8[n++]=(char)(0x80|((cp>>12)&63));utf8[n++]=(char)(0x80|((cp>>6)&63));utf8[n++]=(char)(0x80|(cp&63)); }
    }
    int result=replaceHoldText(utf8,n,1);free(utf8);return result;
}

int32_t editCreate(const char *title, const char *text, int32_t type, int32_t max_size) {
    g_editUtf8=isUtf8GuestText(title)||isUtf8GuestText(text);
    size_t len=g_editUtf8 ? strnlen(text ? text : "",EDIT_MAX_UNITS*2) : ucs2beLenBytes(text);
    if (replaceHoldText(text,len,g_editUtf8?1:2)!=MR_SUCCESS) return MR_FAILED;
    jniShowEdit(title,g_holdText,type,max_size);
    return 1234;
}

int32_t editRelease(int32_t edit) {
    jniHideDialog();
    if (g_holdText != NULL) {
        my_freeExt(g_holdText);
        g_holdText = NULL;
    }
    return MR_SUCCESS;
}

char *editGetText(int32_t edit) {
    return g_holdText;
}

/* ------------------------------------------------------------------ */
/* Graphics                                                           */
/* ------------------------------------------------------------------ */

void guiDrawBitmap(uint16_t *bmp, int32_t x, int32_t y, int32_t w, int32_t h) {
    if (bmp == NULL || w <= 0 || h <= 0) {
        return;
    }
    pthread_mutex_lock(&g_fbLock);
    if (g_frame == NULL) {
        pthread_mutex_unlock(&g_fbLock);
        return;
    }

    int32_t x0 = x < 0 ? 0 : x;
    int32_t y0 = y < 0 ? 0 : y;
    int32_t x1 = x + w;
    int32_t y1 = y + h;
    if (x1 > g_frameWidth) {
        x1 = g_frameWidth;
    }
    if (y1 > g_frameHeight) {
        y1 = g_frameHeight;
    }
    if (x0 >= x1 || y0 >= y1) {
        pthread_mutex_unlock(&g_fbLock);
        return;
    }

    /*
     * mr_drawBitmap() hands us the mythroad screen cache: a screen-sized
     * 16bpp RGB565 buffer addressed with absolute x/y coordinates, not a
     * tightly packed w*h sprite.  Its stride is the *runtime* screen width,
     * which the patched cfunction.ext reads from SCREEN_INFO_ADDRESS.  The
     * Java side uses an RGB_565 bitmap too, so the rows can be copied
     * directly without a per-pixel 565->ARGB conversion.
     */
    size_t rowBytes = (size_t)(x1 - x0) * sizeof(uint16_t);
    for (int32_t dy = y0; dy < y1; dy++) {
        const uint16_t *src = bmp + dy * g_frameWidth + x0;
        uint16_t *dst = g_frame + dy * g_frameWidth + x0;
        memcpy(dst, src, rowBytes);
    }
    g_frameDirty = 1;
    pthread_mutex_unlock(&g_fbLock);
}

/* ------------------------------------------------------------------ */
/* Timer (runs on the emulator thread)                                 */
/* ------------------------------------------------------------------ */

int32_t timerStart(uint16_t t) {
    pthread_mutex_lock(&g_queueLock);
    pthread_mutex_lock(&g_timerLock);
    g_timerBaseInterval = (t == 0) ? 1 : t;
    g_timerInterval = scaledTimerInterval(g_timerBaseInterval);
    g_nextTimer = nowMs() + g_timerInterval;
#if defined(MRPBOX_DIAGNOSTICS) && defined(__ANDROID__)
    {
        static int timerLogs = 0;
        if (timerLogs < 40) {
            __android_log_print(ANDROID_LOG_ERROR, "MRPBoxDiag",
                                "timerStart t=%u scaled=%d speed=%d",
                                (unsigned)t, g_timerInterval, g_speedPercent);
            timerLogs++;
        }
    }
#endif
    pthread_mutex_unlock(&g_timerLock);
    pthread_cond_signal(&g_queueCond);
    pthread_mutex_unlock(&g_queueLock);
    return MR_SUCCESS;
}

int32_t timerStop() {
    pthread_mutex_lock(&g_queueLock);
    pthread_mutex_lock(&g_timerLock);
    g_timerBaseInterval = 0;
    g_timerInterval = 0;
    g_nextTimer = 0;
    pthread_mutex_unlock(&g_timerLock);
    pthread_mutex_unlock(&g_queueLock);
    return MR_SUCCESS;
}

static int scaledTimerInterval(int base) {
    int speed = g_speedPercent;
    if (speed < MIN_SPEED_PERCENT) {
        speed = MIN_SPEED_PERCENT;
    } else if (speed > MAX_SPEED_PERCENT) {
        speed = MAX_SPEED_PERCENT;
    }
    int interval = (int)((int64_t)base * 100 / speed);
    if (interval < 1) {
        interval = 1;
    }
    return interval;
}

/* ------------------------------------------------------------------ */
/* Input queue                                                         */
/* ------------------------------------------------------------------ */

static void enqueue(int type, int a, int b, int c, char *text) {
    pthread_mutex_lock(&g_queueLock);
    /*
     * Touch screens emit far more ACTION_MOVE events than the guest needs.
     * Coalesce consecutive mouse-move events so a slow device does not spend
     * its time replaying every intermediate pixel of a swipe.
     */
    if (type == EV_MOUSE && a == MR_MOUSE_MOVE && g_queueHead != g_queueTail) {
        int last = (g_queueTail + EVENT_QUEUE_SIZE - 1) % EVENT_QUEUE_SIZE;
        if (g_queue[last].type == EV_MOUSE && g_queue[last].a == MR_MOUSE_MOVE) {
            g_queue[last].b = b;
            g_queue[last].c = c;
            pthread_cond_signal(&g_queueCond);
            pthread_mutex_unlock(&g_queueLock);
            free(text);
            return;
        }
    }
    int queued=(g_queueTail-g_queueHead+EVENT_QUEUE_SIZE)%EVENT_QUEUE_SIZE;
    if ((type==EV_KEY || type==EV_MOUSE) && queued>=EVENT_QUEUE_SIZE-8) {
        pthread_mutex_unlock(&g_queueLock);free(text);return;
    }
    int next = (g_queueTail + 1) % EVENT_QUEUE_SIZE;
    if (next == g_queueHead) {
        pthread_mutex_unlock(&g_queueLock);free(text);
        /* A control event must never disappear silently and leave DSM paused. */
        mrpboxRuntimeError("MRP control event queue overflow");
        return;
    }
    g_queue[g_queueTail].type = type;
    g_queue[g_queueTail].a = a;
    g_queue[g_queueTail].b = b;
    g_queue[g_queueTail].c = c;
    g_queue[g_queueTail].text = text;
    g_queueTail = next;
    pthread_cond_signal(&g_queueCond);
    pthread_mutex_unlock(&g_queueLock);
}

/* ------------------------------------------------------------------ */
/* Emulator thread                                                     */
/* ------------------------------------------------------------------ */

/*
 * A game frame may consist of many mr_drawBitmap() calls (background,
 * sprites, text).  Publish the completed frame only after the timer/event
 * callback that produced it has returned, so the render thread never
 * snapshots a half-drawn screen.
 */
static void guiCommitFrame(void) {
    pthread_mutex_lock(&g_fbLock);
    if (g_frameDirty && g_frame && g_frameFront) {
        memcpy(g_frameFront,g_frame,(size_t)g_framePixels*sizeof(uint16_t));
        g_frameDirty = 0;
        g_frameSeq++;
    }
    pthread_mutex_unlock(&g_fbLock);
}

static void dispatchEvent(EmuEvent *ev) {
    switch (ev->type) {
        case EV_KEY:
            event(ev->a, ev->b, 0);
            break;
        case EV_MOUSE:
            event(ev->a, ev->b, ev->c);
            break;
        case EV_DIALOG:
            /* DSM ignores normal application events while paused. Do not enter
             * guest code (or block runCode waiting for resume) from this reply:
             * resumeApp must finish before MR_DIALOG_EVENT is delivered. */
            if (g_paused || g_requestedPaused) {
                if (!g_hasPendingDialog) {
                    g_pendingDialog = *ev;
                    g_hasPendingDialog = 1;
                    ev->text = NULL;
                }
                break;
            }
            if (ev->text && setHoldTextUcs2be(ev->text) != MR_SUCCESS) {
                mrpboxRuntimeError("MRP editor response allocation failed");
                break;
            }
            event(MR_DIALOG_EVENT, ev->a, 0);
            break;
        case EV_PAUSE:
            if (!g_paused) {
                g_paused=1; g_controlCallback=1; pauseEmulator(); g_controlCallback=0;
            }
            break;
        case EV_RESUME:
            /* Static screens need the last completed frame after an overlay,
             * even when resumeApp does not draw anything. Keep it available
             * while the resume callback itself is still running. */
            pthread_mutex_lock(&g_fbLock);
            g_frameReplay = 1;
            pthread_mutex_unlock(&g_fbLock);
            if (g_paused) {
                g_paused=0; g_controlCallback=1; resumeEmulator(); g_controlCallback=0;
            }
            break;
        case EV_EXIT_EVENT:
            event(MR_EVENT_EXIT, 0, 0);
            break;
        default:
            break;
    }
    free(ev->text);
    ev->text = NULL;
    if (!g_stop && !g_paused && !g_requestedPaused && g_hasPendingDialog) {
        EmuEvent reply = g_pendingDialog;
        g_hasPendingDialog = 0;
        memset(&g_pendingDialog, 0, sizeof(g_pendingDialog));
        dispatchEvent(&reply);
    }
}

static void *emuThreadMain(void *arg) {
    char *dir = (char *)arg;
    int rootResult=mrpSetFileRoot(dir);
    free(dir);
    if (rootResult) { mrpboxRuntimeError("MRP filesystem root unavailable"); goto finished; }

    /*
     * Leave the emulator thread at the process default priority.  Several
     * titles busy-poll the platform time APIs; a negative nice value made the
     * polling thread starve the UI and frame uploads on slower devices.
     */
    setpriority(PRIO_PROCESS, 0, 0);

    int r = startEmulator();
    if (r != MR_SUCCESS) {
        if (!g_stop) mrpboxRuntimeError("无法初始化 MRP / Mythroad 运行时");
        goto finished;
    }
    guiCommitFrame();
    JNIEnv *env=getJniEnv();
    if (env && g_midStarted && !g_stop) (*env)->CallStaticVoidMethod(env,g_activityClass,g_midStarted);

    for (;;) {
        pthread_mutex_lock(&g_queueLock);
        while (!g_stop && g_queueHead == g_queueTail) {
            pthread_mutex_lock(&g_timerLock);
            int interval = g_timerInterval;
            int64_t next = g_nextTimer;
            pthread_mutex_unlock(&g_timerLock);

            if (mrpNetworkPending() && !g_paused && !g_requestedPaused) {
                /* DNS completions wake this bounded engine-thread poll. No worker
                 * enters Unicorn; pauses defer delivery and stop cancels results. */
                struct timespec ts; clock_gettime(CLOCK_REALTIME,&ts);
                ts.tv_nsec += 50000000L;
                if (ts.tv_nsec>=1000000000L) { ts.tv_sec++; ts.tv_nsec-=1000000000L; }
                pthread_cond_timedwait(&g_queueCond,&g_queueLock,&ts);
                break;
            }
            if (interval > 0 && !g_paused) {
                int64_t now = nowMs();
                if (next > now) {
                    int64_t delta = next - now;
                    struct timespec ts;
                    clock_gettime(CLOCK_REALTIME, &ts);
                    ts.tv_sec += delta / 1000;
                    ts.tv_nsec += (delta % 1000) * 1000000L;
                    if (ts.tv_nsec >= 1000000000L) {
                        ts.tv_sec++;
                        ts.tv_nsec -= 1000000000L;
                    }
                    pthread_cond_timedwait(&g_queueCond, &g_queueLock, &ts);
                    continue;
                }
                break;
            } else {
                pthread_cond_wait(&g_queueCond, &g_queueLock);
            }
        }
        if (g_stop) {
            pthread_mutex_unlock(&g_queueLock);
            break;
        }

        EmuEvent evs[64];
        int n = 0;
        while (g_queueHead != g_queueTail && n < 64) {
            evs[n++] = g_queue[g_queueHead];
            g_queueHead = (g_queueHead + 1) % EVENT_QUEUE_SIZE;
        }

        int doTimer = 0;
        pthread_mutex_lock(&g_timerLock);
        if (!g_paused && g_timerInterval > 0 && nowMs() >= g_nextTimer) {
            doTimer = 1;
            g_nextTimer = nowMs() + g_timerInterval;
        }
        pthread_mutex_unlock(&g_timerLock);
        pthread_mutex_unlock(&g_queueLock);

        for (int i = 0; i < n; i++) {
            if (!g_stop) dispatchEvent(&evs[i]);
            else free(evs[i].text);
        }
        if (!g_stop && !g_paused && !g_requestedPaused) pollNetwork();
        if (doTimer && !g_stop && !g_requestedPaused) {
            timer();
        }
        guiCommitFrame();
    }

finished:
    if (g_hasPendingDialog) free(g_pendingDialog.text);
    memset(&g_pendingDialog, 0, sizeof(g_pendingDialog)); g_hasPendingDialog = 0;
    if (g_holdText) { my_freeExt(g_holdText); g_holdText=NULL; }
    stopEmulator();
    jniExit();
    if (g_vm) (*g_vm)->DetachCurrentThread(g_vm);
    return NULL;
}

/* ------------------------------------------------------------------ */
/* JNI entry points                                                    */
/* ------------------------------------------------------------------ */

JNIEXPORT void JNICALL
Java_com_nokia_ultra_MrpRuntime_nativeStart(JNIEnv *env, jclass clazz,
                                                   jstring filesDir, jstring mrpPath) {
    if (g_started) {
        return;
    }
    (*env)->GetJavaVM(env, &g_vm);
    if (g_activityClass == NULL) {
        g_activityClass = (jclass)(*env)->NewGlobalRef(env, clazz);
        g_midShowDialog = (*env)->GetStaticMethodID(env, clazz, "showDialogFromNative",
                                                    "(Ljava/lang/String;Ljava/lang/String;I)V");
        g_midShowEdit = (*env)->GetStaticMethodID(env, clazz, "showEditFromNative",
                                                  "(Ljava/lang/String;Ljava/lang/String;II)V");
        g_midHideDialog = (*env)->GetStaticMethodID(env, clazz, "hideDialogFromNative", "()V");
        g_midExit = (*env)->GetStaticMethodID(env, clazz, "exitFromNative", "()V");
        g_midStarted = (*env)->GetStaticMethodID(env,clazz,"startedFromNative","()V");
        g_midError = (*env)->GetStaticMethodID(env,clazz,"errorFromNative","(Ljava/lang/String;)V");
        g_midPlaySound = (*env)->GetStaticMethodID(env, clazz, "playSoundFromNative", "(I[BI)I");
        g_midStopSound = (*env)->GetStaticMethodID(env, clazz, "stopSoundFromNative", "(I)I");
        // Callback lookup failure is handled by the per-call null checks.
    }

    const char *dir = (*env)->GetStringUTFChars(env, filesDir, NULL);
    char *dirCopy = strdup(dir ? dir : "");
    (*env)->ReleaseStringUTFChars(env, filesDir, dir);

    if (mrpPath != NULL) {
        const char *path = (*env)->GetStringUTFChars(env, mrpPath, NULL);
        if (path != NULL) {
            setStartupMrpPath(path);
            (*env)->ReleaseStringUTFChars(env, mrpPath, path);
        }
    } else {
        setStartupMrpPath(NULL);
    }

    g_stop = 0; g_requestedPaused=0; g_paused=0;
    pthread_mutex_lock(&g_queueLock);
    while (g_queueHead!=g_queueTail) { free(g_queue[g_queueHead].text); g_queueHead=(g_queueHead+1)%EVENT_QUEUE_SIZE; }
    g_queueHead=g_queueTail=0;
    pthread_mutex_unlock(&g_queueLock);
    g_timerInterval=g_timerBaseInterval=0; g_nextTimer=0;
    g_started = 1;

    int frameWidth = clampDimension(g_pendingWidth);
    int frameHeight = clampDimension(g_pendingHeight);
    int framePixels = frameWidth * frameHeight;

    pthread_mutex_lock(&g_fbLock);
    free(g_frameStorage); g_frameStorage=NULL;
    g_frame = NULL;
    g_frameFront = NULL;
    g_frame = (uint16_t *)malloc((size_t)framePixels * 2 * sizeof(uint16_t));
    if (g_frame == NULL) {
        g_frameWidth = SCREEN_WIDTH;
        g_frameHeight = SCREEN_HEIGHT;
        g_framePixels = SCREEN_WIDTH * SCREEN_HEIGHT;
        frameWidth = g_frameWidth;
        frameHeight = g_frameHeight;
        framePixels = g_framePixels;
        g_frame = (uint16_t *)malloc((size_t)framePixels * 2 * sizeof(uint16_t));
    }
    if (g_frame != NULL) {
        g_frameWidth = frameWidth;
        g_frameHeight = frameHeight;
        g_framePixels = framePixels;
        g_frameFront = g_frame + g_framePixels;
        memset(g_frame, 0, (size_t)g_framePixels * 2 * sizeof(uint16_t));
    }
    g_frameStorage=g_frame;
    g_frameSeq = 0;
    g_lastCopiedSeq = 0;
    g_frameDirty = 0;
    g_frameReplay = 0;
    pthread_mutex_unlock(&g_fbLock);

    setScreenResolution(g_frameWidth, g_frameHeight);

    pthread_attr_t attr;
    pthread_attr_init(&attr);
    pthread_attr_setstacksize(&attr, 2 * 1024 * 1024);
    int ret = pthread_create(&g_emuThread, &attr, emuThreadMain, dirCopy);
    pthread_attr_destroy(&attr);
    if (ret != 0) {
        free(dirCopy); g_started=0; mrpboxRuntimeError("无法创建MRP引擎线程"); jniExit();
    }
}

JNIEXPORT void JNICALL
Java_com_nokia_ultra_MrpRuntime_nativeStop(JNIEnv *env, jclass clazz) {
    g_stop = 1;
    pthread_mutex_lock(&g_queueLock);
    pthread_cond_broadcast(&g_queueCond);
    pthread_mutex_unlock(&g_queueLock);
    if (g_started && !pthread_equal(pthread_self(),g_emuThread)) {
        pthread_join(g_emuThread,NULL); g_started=0;
    }
    pthread_mutex_lock(&g_queueLock);
    while (g_queueHead!=g_queueTail) { free(g_queue[g_queueHead].text); g_queueHead=(g_queueHead+1)%EVENT_QUEUE_SIZE; }
    g_queueHead=g_queueTail=0;
    pthread_mutex_unlock(&g_queueLock);
    pthread_mutex_lock(&g_fbLock);
    free(g_frameStorage); g_frameStorage=NULL; g_frame=NULL; g_frameFront=NULL;
    pthread_mutex_unlock(&g_fbLock);
}

JNIEXPORT void JNICALL
Java_com_nokia_ultra_MrpRuntime_nativeConfigure(JNIEnv *env, jclass clazz,
                                                       jint memoryMb, jint speedPercent,
                                                       jint screenWidth, jint screenHeight) {
    setMemorySizeMb((int)memoryMb);
    if (speedPercent < MIN_SPEED_PERCENT) {
        speedPercent = MIN_SPEED_PERCENT;
    } else if (speedPercent > MAX_SPEED_PERCENT) {
        speedPercent = MAX_SPEED_PERCENT;
    }
    g_speedPercent = (int)speedPercent;
    g_pendingWidth = clampDimension((int)screenWidth);
    g_pendingHeight = clampDimension((int)screenHeight);
    setScreenResolution(g_pendingWidth, g_pendingHeight);
}

JNIEXPORT void JNICALL
Java_com_nokia_ultra_MrpRuntime_nativeSetSpeed(JNIEnv *env, jclass clazz,
                                                      jint speedPercent) {
    if (speedPercent < MIN_SPEED_PERCENT) {
        speedPercent = MIN_SPEED_PERCENT;
    } else if (speedPercent > MAX_SPEED_PERCENT) {
        speedPercent = MAX_SPEED_PERCENT;
    }
    pthread_mutex_lock(&g_queueLock);
    pthread_mutex_lock(&g_timerLock);
    g_speedPercent = (int)speedPercent;
    if (g_timerBaseInterval > 0) {
        g_timerInterval = scaledTimerInterval(g_timerBaseInterval);
        g_nextTimer = nowMs() + g_timerInterval;
    }
    pthread_mutex_unlock(&g_timerLock);
    pthread_cond_broadcast(&g_queueCond);
    pthread_mutex_unlock(&g_queueLock);
}

JNIEXPORT void JNICALL
Java_com_nokia_ultra_MrpRuntime_nativeKey(JNIEnv *env, jclass clazz, jint action, jint key) {
    enqueue(EV_KEY, action, key, 0, NULL);
}

JNIEXPORT void JNICALL
Java_com_nokia_ultra_MrpRuntime_nativeMouse(JNIEnv *env, jclass clazz, jint action, jint x, jint y) {
    enqueue(EV_MOUSE, action, x, y, NULL);
}

JNIEXPORT void JNICALL
Java_com_nokia_ultra_MrpRuntime_nativeDialogResult(JNIEnv *env, jclass clazz, jint key, jstring text) {
    char *copy = NULL;
    if (text != NULL) {
        const jchar *units = (*env)->GetStringChars(env, text, NULL);
        if (!units) return;
        size_t count = (size_t)(*env)->GetStringLength(env, text);
        if (count > EDIT_MAX_UNITS) count = EDIT_MAX_UNITS;
        copy = malloc(count * 2 + 2);
        if (copy) {
            for (size_t i = 0; i < count; i++) {
                copy[i * 2] = (char)(units[i] >> 8);
                copy[i * 2 + 1] = (char)(units[i] & 0xff);
            }
            copy[count * 2] = copy[count * 2 + 1] = 0;
        }
        (*env)->ReleaseStringChars(env, text, units);
        if (!copy) return;
    }
    enqueue(EV_DIALOG, key, 0, 0, copy);
}

JNIEXPORT void JNICALL
Java_com_nokia_ultra_MrpRuntime_nativePause(JNIEnv *env, jclass clazz) {
    if (atomic_exchange(&g_requestedPaused,1)) return;
    enqueue(EV_PAUSE, 0, 0, 0, NULL);
}

JNIEXPORT void JNICALL
Java_com_nokia_ultra_MrpRuntime_nativeResume(JNIEnv *env, jclass clazz) {
    if (!atomic_exchange(&g_requestedPaused,0)) return;
    enqueue(EV_RESUME, 0, 0, 0, NULL);
}

JNIEXPORT jobjectArray JNICALL
Java_com_mrpbox_emulator_SafeFiles_nativeListDir(JNIEnv *env, jclass clazz, jstring path) {
    if (path == NULL) {
        return NULL;
    }
    const char *dirPath = (*env)->GetStringUTFChars(env, path, NULL);
    if (dirPath == NULL) {
        return NULL;
    }
    DIR *dir = opendir(dirPath);
    (*env)->ReleaseStringUTFChars(env, path, dirPath);
    if (dir == NULL) {
        return NULL;
    }

    int count = 0;
    struct dirent *entry;
    while ((entry = readdir(dir)) != NULL) {
        if (strcmp(entry->d_name, ".") == 0 || strcmp(entry->d_name, "..") == 0) {
            continue;
        }
        count++;
    }
    rewinddir(dir);

    jclass byteArrayClass = (*env)->FindClass(env, "[B");
    if (byteArrayClass == NULL) {
        closedir(dir);
        return NULL;
    }
    jobjectArray result = (*env)->NewObjectArray(env, count, byteArrayClass, NULL);
    if (result == NULL) {
        closedir(dir);
        return NULL;
    }

    int index = 0;
    while (index < count && (entry = readdir(dir)) != NULL) {
        if (strcmp(entry->d_name, ".") == 0 || strcmp(entry->d_name, "..") == 0) {
            continue;
        }
        jsize length = (jsize)strlen(entry->d_name);
        jbyteArray bytes = (*env)->NewByteArray(env, length);
        if (bytes == NULL) {
            break;
        }
        (*env)->SetByteArrayRegion(env, bytes, 0, length,
                                   (const jbyte *)entry->d_name);
        (*env)->SetObjectArrayElement(env, result, index, bytes);
        (*env)->DeleteLocalRef(env, bytes);
        index++;
    }
    closedir(dir);
    return result;
}

JNIEXPORT jboolean JNICALL
Java_com_nokia_ultra_MrpRuntime_nativeCopyFrame(JNIEnv *env, jclass clazz, jobject bitmap) {
    if (bitmap == NULL) {
        return JNI_FALSE;
    }
    pthread_mutex_lock(&g_fbLock);
    if (g_frame == NULL || g_frameFront == NULL || (g_frameSeq == g_lastCopiedSeq && !g_frameReplay)) {
        pthread_mutex_unlock(&g_fbLock);
        return JNI_FALSE;
    }

    int snapshotWidth = g_frameWidth;
    int snapshotHeight = g_frameHeight;
    AndroidBitmapInfo info;
    if (AndroidBitmap_getInfo(env, bitmap, &info) != ANDROID_BITMAP_RESULT_SUCCESS ||
        info.format != ANDROID_BITMAP_FORMAT_RGB_565 ||
        (int)info.width < snapshotWidth || (int)info.height < snapshotHeight ||
        info.stride < (uint32_t)snapshotWidth * sizeof(uint16_t)) {
        pthread_mutex_unlock(&g_fbLock); return JNI_FALSE;
    }
    void *pixels = NULL;
    if (AndroidBitmap_lockPixels(env, bitmap, &pixels) != ANDROID_BITMAP_RESULT_SUCCESS || !pixels) {
        pthread_mutex_unlock(&g_fbLock); return JNI_FALSE;
    }

    /* Validate/lock before consuming the frame. A failed upload must remain
     * retryable, especially for a static game screen after an input overlay. */
    /* guiCommitFrame owns publication. Never expose a new callback's partial
     * draws merely because an older completed sequence has not been uploaded. */
    const uint16_t *snapshot = g_frameFront;
    size_t rowBytes = (size_t)snapshotWidth * sizeof(uint16_t);
    for (int y = 0; y < snapshotHeight; y++) {
        memcpy((uint8_t *)pixels + (size_t)y * info.stride,
               snapshot + (size_t)y * snapshotWidth, rowBytes);
    }
    int uploaded = AndroidBitmap_unlockPixels(env, bitmap) == ANDROID_BITMAP_RESULT_SUCCESS;
    if (uploaded) { g_lastCopiedSeq = g_frameSeq; g_frameReplay = 0; }
    pthread_mutex_unlock(&g_fbLock);
    return uploaded ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jint JNICALL
Java_com_nokia_ultra_MrpRuntime_nativeGetFrameWidth(JNIEnv *env, jclass clazz) {
    return g_frameWidth;
}

JNIEXPORT jint JNICALL
Java_com_nokia_ultra_MrpRuntime_nativeGetFrameHeight(JNIEnv *env, jclass clazz) {
    return g_frameHeight;
}

/* ------------------------------------------------------------------ */
/* Hooks used by the shared emulator core                              */
/* ------------------------------------------------------------------ */

void platformExit(void) {
    g_stop = 1;
    pthread_mutex_lock(&g_queueLock);
    pthread_cond_broadcast(&g_queueCond);
    pthread_mutex_unlock(&g_queueLock);
}
