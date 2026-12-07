/* Linux-only smoke harness. Production C files are included without edits so
 * lifecycle internals and the actual Unicorn engine remain under test.
 * JNI/Android Bitmap are boundary doubles, not replacements for the runtime. */
#define _GNU_SOURCE
#include <assert.h>
#include <execinfo.h>
#include <signal.h>
#include <stdarg.h>
#include <stdatomic.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>
#define editGetText platform_editGetText
#include "android_platform.c"
#undef editGetText
#define event core_event
#define pauseEmulator core_pauseEmulator
#define resumeEmulator core_resumeEmulator
#include "core/emulator.c"
#undef event
#undef pauseEmulator
#undef resumeEmulator

/* Observe, but do not replace, actual guest execution at the production API. */
static _Atomic int pauses_done,resumes_done,replies_entered,replies_done,edit_reads;
static _Atomic int operation_order,last_resume_order,last_reply_order,reply_was_paused;
static char read_text[1024];
char *editGetText(int32_t handle) {
    char *value=platform_editGetText(handle);
    if (value) {
        size_t len=g_editUtf8 ? strlen(value) : ucs2beLenBytes(value);
        if (len>sizeof(read_text)-2) len=sizeof(read_text)-2;
        memcpy(read_text,value,len);read_text[len]=read_text[len+1]=0;
    }
    atomic_fetch_add(&edit_reads,1);return value;
}
int32_t pauseEmulator(void) { int32_t result=core_pauseEmulator();atomic_fetch_add(&pauses_done,1);return result; }
int32_t resumeEmulator(void) {
    int32_t result=core_resumeEmulator();
    atomic_store(&last_resume_order,atomic_fetch_add(&operation_order,1)+1);
    atomic_fetch_add(&resumes_done,1);return result;
}
int32_t event(int32_t code,int32_t p0,int32_t p1) {
    if (code==MR_DIALOG_EVENT) {
        atomic_store(&reply_was_paused,g_paused || g_requestedPaused);
        atomic_store(&last_reply_order,atomic_fetch_add(&operation_order,1)+1);
        atomic_fetch_add(&replies_entered,1);
    }
    int32_t result=core_event(code,p0,p1);
    if (code==MR_DIALOG_EVENT) atomic_fetch_add(&replies_done,1);
    return result;
}

static _Atomic int starts, exits, errors, dialogs, edits;
struct TestString { jsize length; jchar units[]; };
static jchar last_edit_title[512], last_edit_text[512];
static int last_edit_type, last_edit_max;
static char last_error[1024];
static JNIEnv fake_env;
static JavaVM fake_vm;
static jint vm_getenv(JavaVM *vm, void **out, jint version) { *out=&fake_env; return JNI_OK; }
static jint vm_attach(JavaVM *vm, void **out, void *args) { *out=&fake_env; return JNI_OK; }
static jint vm_detach(JavaVM *vm) { return JNI_OK; }
static jint env_getvm(JNIEnv *env, JavaVM **out) { *out=&fake_vm; return JNI_OK; }
static jobject env_global(JNIEnv *env, jobject object) { return object; }
static jmethodID env_method(JNIEnv *env, jclass cls, const char *name, const char *signature) { return (jmethodID)name; }
static const char *env_chars(JNIEnv *env, jstring str, jboolean *copy) { return (const char *)str; }
static void env_release(JNIEnv *env, jstring str, const char *chars) {}
static jstring env_string(JNIEnv *env, const char *str) { return (jstring)strdup(str); }
static jstring env_unicode(JNIEnv *env, const jchar *chars, jsize length) {
    struct TestString *s=calloc(1,sizeof(*s)+(length+1)*sizeof(jchar));
    s->length=length;memcpy(s->units,chars,length*sizeof(jchar));return (jstring)s;
}
static const jchar *env_units(JNIEnv *env,jstring string,jboolean *copy) { return ((struct TestString *)string)->units; }
static jsize env_length(JNIEnv *env,jstring string) { return ((struct TestString *)string)->length; }
static void env_release_units(JNIEnv *env,jstring string,const jchar *units) {}
static void env_delete(JNIEnv *env, jobject object) { free(object); }
static void env_call(JNIEnv *env, jclass cls, jmethodID method, ...) {
    const char *name=(const char *)method;
    if (!strcmp(name,"startedFromNative")) atomic_fetch_add(&starts,1);
    else if (!strcmp(name,"exitFromNative")) atomic_fetch_add(&exits,1);
    else if (!strcmp(name,"errorFromNative")) {
        va_list args; va_start(args,method);
        snprintf(last_error,sizeof(last_error),"%s",(const char *)va_arg(args,jstring));
        va_end(args); atomic_fetch_add(&errors,1);
    } else if (!strcmp(name,"showDialogFromNative")) atomic_fetch_add(&dialogs,1);
    else if (!strcmp(name,"showEditFromNative")) {
        va_list args;va_start(args,method);
        struct TestString *title=(struct TestString *)va_arg(args,jstring), *text=(struct TestString *)va_arg(args,jstring);
        memset(last_edit_title,0,sizeof(last_edit_title));memset(last_edit_text,0,sizeof(last_edit_text));
        memcpy(last_edit_title,title->units,(title->length<511?title->length:511)*sizeof(jchar));
        memcpy(last_edit_text,text->units,(text->length<511?text->length:511)*sizeof(jchar));
        last_edit_type=va_arg(args,int);last_edit_max=va_arg(args,int);va_end(args);
        atomic_fetch_add(&edits,1);
    }
}
static jboolean env_exception(JNIEnv *env) { return JNI_FALSE; }
static jbyteArray env_bytes(JNIEnv *env,jsize size) { return (jbyteArray)calloc(1,size ? size : 1); }
static void env_region(JNIEnv *env,jbyteArray array,jsize offset,jsize size,const jbyte *data) { memcpy((char *)array+offset,data,size); }
static jint env_int(JNIEnv *env,jclass cls,jmethodID method,...) { return 0; }
static const struct JNINativeInterface_ env_table = {
    .ExceptionCheck=env_exception,.NewByteArray=env_bytes,.SetByteArrayRegion=env_region,.CallStaticIntMethod=env_int,
    .GetJavaVM=env_getvm,.NewGlobalRef=env_global,.GetStaticMethodID=env_method,
    .GetStringUTFChars=env_chars,.ReleaseStringUTFChars=env_release,
    .NewStringUTF=env_string,.NewString=env_unicode,.GetStringChars=env_units,
    .GetStringLength=env_length,.ReleaseStringChars=env_release_units,
    .DeleteLocalRef=env_delete,.CallStaticVoidMethod=env_call
};
static const struct JNIInvokeInterface_ vm_table = {
    .GetEnv=vm_getenv,.AttachCurrentThread=vm_attach,.DetachCurrentThread=vm_detach
};
struct TestBitmap { AndroidBitmapInfo info; uint16_t *pixels; int fail_info,fail_lock,fail_unlock; };
int AndroidBitmap_getInfo(JNIEnv *env,jobject bitmap,AndroidBitmapInfo *info) { *info=((struct TestBitmap *)bitmap)->info; return ((struct TestBitmap *)bitmap)->fail_info ? -1 : 0; }
int AndroidBitmap_lockPixels(JNIEnv *env,jobject bitmap,void **pixels) { *pixels=((struct TestBitmap *)bitmap)->pixels; return ((struct TestBitmap *)bitmap)->fail_lock ? -1 : 0; }
int AndroidBitmap_unlockPixels(JNIEnv *env,jobject bitmap) { return ((struct TestBitmap *)bitmap)->fail_unlock ? -1 : 0; }

static _Atomic int checks;
#define CHECK(x) do { ++checks; if (!(x)) { fprintf(stderr,"FAILED line %d: %s (error=%s)\n",__LINE__,#x,last_error); exit(2); } } while (0)
static void wait_counter(_Atomic int *counter,int target) {
    for(int i=0;i<500 && atomic_load(counter)<target;i++) usleep(10000);
    CHECK(atomic_load(counter)>=target);
}
static void stop_join(void) {
    int before=atomic_load(&exits);
    int64_t began=nowMs();
    Java_com_nokia_ultra_MrpRuntime_nativeStop(&fake_env,NULL);
    CHECK(nowMs()-began<2000);
    CHECK(g_started==0 && uc==NULL && mrpMem==NULL && g_frameStorage==NULL);
    CHECK(atomic_load(&exits)==before+1);
    CHECK(g_queueHead==g_queueTail);
}
static uint32_t frame_sequence(void) {
    pthread_mutex_lock(&g_fbLock);
    uint32_t seq=g_frameSeq;
    pthread_mutex_unlock(&g_fbLock);
    return seq;
}
static void press(int key) {
    Java_com_nokia_ultra_MrpRuntime_nativeKey(&fake_env,NULL,MR_KEY_PRESS,key);
    Java_com_nokia_ultra_MrpRuntime_nativeKey(&fake_env,NULL,MR_KEY_RELEASE,key);
}
static void editor_reply(int accepted,const jchar *text,int length) {
    int pause=atomic_load(&pauses_done),resume=atomic_load(&resumes_done);
    int entered=atomic_load(&replies_entered),done=atomic_load(&replies_done),reads=atomic_load(&edit_reads);
    Java_com_nokia_ultra_MrpRuntime_nativePause(&fake_env,NULL);
    CHECK(g_requestedPaused);
    jstring response=text ? env_unicode(&fake_env,text,length) : NULL;
    Java_com_nokia_ultra_MrpRuntime_nativeDialogResult(&fake_env,NULL,accepted?MR_DIALOG_KEY_OK:MR_DIALOG_KEY_CANCEL,response);
    if (response) env_delete(&fake_env,response);
    /* Reproduce save->reply then dismiss->resume as separate UI turns. The
     * reply must not enter guest code while the editor's pause is active. */
    usleep(50000);
    CHECK(atomic_load(&replies_entered)==entered);
    CHECK(atomic_load(&replies_done)==done);
    Java_com_nokia_ultra_MrpRuntime_nativeResume(&fake_env,NULL);
    wait_counter(&pauses_done,pause+1);wait_counter(&resumes_done,resume+1);wait_counter(&replies_done,done+1);
    CHECK(!atomic_load(&reply_was_paused));
    CHECK(atomic_load(&last_resume_order)<atomic_load(&last_reply_order));
    if (accepted) CHECK(atomic_load(&edit_reads)>reads);
}
static void real_editor_roundtrip(void) {
    wait_counter(&edits,1);
    CHECK(last_edit_type==0 && last_edit_max==255);
    CHECK(last_edit_title[0]==0x7f16); /* actual MiniPC title: 编辑 */
    CHECK(last_edit_text[0]==0x6b22); /* actual initial document: 欢迎... */
    const jchar chinese[]={0x4e2d,0x6587,'A'};
    int before=atomic_load(&edits);
    editor_reply(1,chinese,3);
    CHECK(!strcmp(read_text,"中文A"));
    press(MR_KEY_SELECT);wait_counter(&edits,before+1);
    CHECK(!memcmp(last_edit_text,chinese,sizeof(chinese)) && last_edit_text[3]==0);
    /* Cancellation leaves the actual guest document and its frame alive. */
    before=atomic_load(&edits);editor_reply(0,NULL,0);
    press(MR_KEY_SELECT);wait_counter(&edits,before+1);
    CHECK(!memcmp(last_edit_text,chinese,sizeof(chinese)) && last_edit_text[3]==0);
    const jchar ascii[]={'r','e','t','u','r','n','e','d'};
    editor_reply(1,ascii,8);CHECK(!strcmp(read_text,"returned"));
    before=atomic_load(&edits);press(MR_KEY_SELECT);wait_counter(&edits,before+1);
    CHECK(!memcmp(last_edit_text,ascii,sizeof(ascii)) && last_edit_text[8]==0);
    editor_reply(0,NULL,0);
    printf("Real MiniPC editor: Chinese + ASCII accepted, cancel preserved document; resume precedes each guest reply\n");
}

static void engine_round(const char *root,const char *game,int round) {
    int before=atomic_load(&starts), failures=atomic_load(&errors);
    Java_com_nokia_ultra_MrpRuntime_nativeConfigure(&fake_env,NULL,8,100,240,320);
    Java_com_nokia_ultra_MrpRuntime_nativeStart(&fake_env,(jclass)1,(jstring)root,(jstring)game);
    wait_counter(&starts,before+1);
    CHECK(atomic_load(&errors)==failures);
    CHECK(uc!=NULL && mrpMem!=NULL && g_started);
    CHECK(g_frameWidth==240 && g_frameHeight==320);
    Java_com_nokia_ultra_MrpRuntime_nativePause(&fake_env,NULL);
    CHECK(g_requestedPaused);
    usleep(100000);
    uint32_t seq=frame_sequence(); usleep(50000); CHECK(frame_sequence()==seq);
    Java_com_nokia_ultra_MrpRuntime_nativeResume(&fake_env,NULL);
    CHECK(!g_requestedPaused);
    Java_com_nokia_ultra_MrpRuntime_nativeKey(&fake_env,NULL,MR_KEY_PRESS,MR_KEY_SELECT);
    Java_com_nokia_ultra_MrpRuntime_nativeKey(&fake_env,NULL,MR_KEY_RELEASE,MR_KEY_SELECT);
    usleep(100000);
    if (round==3) real_editor_roundtrip();
    CHECK(atomic_load(&errors)==failures);
    pthread_mutex_lock(&g_fbLock);
    int nonzero=0; for(int i=0;i<g_framePixels;i++) nonzero+=g_frame[i]!=0;
    uint32_t rendered_seq=g_frameSeq;
    const char *frame_path=getenv("MRP_SMOKE_PPM");
    if (round==3 && frame_path) {
        FILE *out=fopen(frame_path,"wb"); CHECK(out!=NULL);
        fprintf(out,"P6\n%d %d\n255\n",g_frameWidth,g_frameHeight);
        for(int i=0;i<g_framePixels;i++) {
            uint16_t v=g_frame[i];
            unsigned char rgb[]={((v>>11)&31)*255/31,((v>>5)&63)*255/63,(v&31)*255/31};
            if(fwrite(rgb,1,3,out)!=3) CHECK(0);
        }
        CHECK(fclose(out)==0);
    }
    pthread_mutex_unlock(&g_fbLock);
    printf("round %d: starts=%d framebuffer_seq=%u nonzero_pixels=%d dialogs=%d\n",round,atomic_load(&starts),rendered_seq,nonzero,atomic_load(&dialogs)); fflush(stdout);
    CHECK(nonzero>0 && rendered_seq>0);
    struct TestBitmap bitmap={{240,320,480,ANDROID_BITMAP_FORMAT_RGB_565,0},calloc(240*320,2)};
    CHECK(bitmap.pixels!=NULL);
    uint32_t consumed=g_lastCopiedSeq;
    bitmap.fail_info=1;
    CHECK(Java_com_nokia_ultra_MrpRuntime_nativeCopyFrame(&fake_env,NULL,(jobject)&bitmap)==JNI_FALSE);
    CHECK(g_lastCopiedSeq==consumed);bitmap.fail_info=0;
    bitmap.fail_lock=1;
    CHECK(Java_com_nokia_ultra_MrpRuntime_nativeCopyFrame(&fake_env,NULL,(jobject)&bitmap)==JNI_FALSE);
    CHECK(g_lastCopiedSeq==consumed);bitmap.fail_lock=0;
    bitmap.info.stride=1;
    CHECK(Java_com_nokia_ultra_MrpRuntime_nativeCopyFrame(&fake_env,NULL,(jobject)&bitmap)==JNI_FALSE);
    CHECK(g_lastCopiedSeq==consumed);bitmap.info.stride=480;
    bitmap.fail_unlock=1;
    CHECK(Java_com_nokia_ultra_MrpRuntime_nativeCopyFrame(&fake_env,NULL,(jobject)&bitmap)==JNI_FALSE);
    CHECK(g_lastCopiedSeq==consumed);bitmap.fail_unlock=0;
    CHECK(Java_com_nokia_ultra_MrpRuntime_nativeCopyFrame(&fake_env,NULL,(jobject)&bitmap)==JNI_TRUE);
    int copied=0; for(int i=0;i<240*320;i++) copied+=bitmap.pixels[i]!=0;
    CHECK(copied>0);
    uint16_t *retained=malloc(240*320*2);CHECK(retained!=NULL);memcpy(retained,bitmap.pixels,240*320*2);
    int pause=atomic_load(&pauses_done),resume=atomic_load(&resumes_done);
    Java_com_nokia_ultra_MrpRuntime_nativePause(&fake_env,NULL);usleep(30000);
    Java_com_nokia_ultra_MrpRuntime_nativeResume(&fake_env,NULL);
    wait_counter(&pauses_done,pause+1);wait_counter(&resumes_done,resume+1);
    memset(bitmap.pixels,0,240*320*2);
    CHECK(Java_com_nokia_ultra_MrpRuntime_nativeCopyFrame(&fake_env,NULL,(jobject)&bitmap)==JNI_TRUE);
    CHECK(!memcmp(retained,bitmap.pixels,240*320*2));free(retained);free(bitmap.pixels);
    Java_com_nokia_ultra_MrpRuntime_nativePause(&fake_env,NULL);
    usleep(30000);
    stop_join();
}
static void invalid_guest_path_contracts(void) {
    /* Locate the actual DSM ABI by its self-addressed function slots. This
     * avoids exposing production internals or depending on allocator offsets. */
    uint32_t end=MEMORY_MANAGER_ADDRESS+getMemorySize(),table=0;
    for (uint32_t address=START_ADDRESS;address+0xd4<=end;address+=4) {
        uint32_t *slots=getMrpMemPtr(address);
        if (slots[0]!=address || slots[0xcc/4]>=16 ||
                slots[0xd0/4]!=address+0xd0) continue;
        int matches=1;
        for (unsigned offset=4;offset<=0xc8;offset+=4)
            if (slots[offset/4]!=address+offset) { matches=0;break; }
        if (matches) { CHECK(table==0);table=address; }
    }
    CHECK(table!=0);
    uint32_t valid=copyStrToMrp("missing-path-guard-test");
    CHECK(valid>=START_ADDRESS && valid<end);
    unsigned char saved=*(unsigned char *)getMrpMemPtr(end-1);
    *(unsigned char *)getMrpMemPtr(end-1)='x';
    const uint32_t invalid[]={0,1,START_ADDRESS-1,end,end+4,UINT32_MAX,end-1};
    const uint32_t offsets[]={0x30,0x44,0x48,0x4c,0x50,0x54,0x58,0x64};
    for (unsigned i=0;i<sizeof(invalid)/sizeof(invalid[0]);i++) {
        for (unsigned j=0;j<sizeof(offsets)/sizeof(offsets[0]);j++) {
            uint32_t arg=invalid[i],arg1=valid,lr=CODE_ADDRESS,result;
            CHECK(uc_reg_write(uc,UC_ARM_REG_R0,&arg)==UC_ERR_OK);
            CHECK(uc_reg_write(uc,UC_ARM_REG_R1,&arg1)==UC_ERR_OK);
            CHECK(uc_reg_write(uc,UC_ARM_REG_LR,&lr)==UC_ERR_OK);
            CHECK(uc_emu_start(uc,table+offsets[j],lr,0,1)==UC_ERR_OK);
            CHECK(uc_reg_read(uc,UC_ARM_REG_R0,&result)==UC_ERR_OK);
            CHECK(result==(offsets[j]==0x30?0u:(uint32_t)-1));
        }
        /* Rename must reject an invalid destination as well as source. */
        uint32_t arg=valid,arg1=invalid[i],lr=CODE_ADDRESS,result;
        CHECK(uc_reg_write(uc,UC_ARM_REG_R0,&arg)==UC_ERR_OK);
        CHECK(uc_reg_write(uc,UC_ARM_REG_R1,&arg1)==UC_ERR_OK);
        CHECK(uc_reg_write(uc,UC_ARM_REG_LR,&lr)==UC_ERR_OK);
        CHECK(uc_emu_start(uc,table+0x4c,lr,0,1)==UC_ERR_OK);
        CHECK(uc_reg_read(uc,UC_ARM_REG_R0,&result)==UC_ERR_OK);
        CHECK(result==(uint32_t)-1);
    }
    *(unsigned char *)getMrpMemPtr(end-1)=saved;
    my_freeExt(getMrpMemPtr(valid));
    printf("Guest path ABI: low/high/out-of-arena and unterminated paths rejected by all eight file entries\n");
}

static void unicode_and_queue_contracts(void) {
    /* Platform ABI checks use real mapped Unicorn guest memory and allocator;
     * this is separate from the real MiniPC application's BMP-only text library. */
    uc=initEmulator();CHECK(uc!=NULL);
    invalid_guest_path_contracts();
    const char title[]={0x68,0x07,0x98,0x98,0,0}; /* 标题, UTF-16BE */
    const char value[]={0x4e,0x2d,0x65,0x87,0,0x41,(char)0xd8,0x3d,(char)0xde,0,0,0};
    const jchar units[]={0x4e2d,0x6587,'A',0xd83d,0xde00};
    CHECK(editCreate(title,value,0,20)>0);
    CHECK(!g_editUtf8 && !memcmp(platform_editGetText(1234),value,sizeof(value)));
    CHECK(!memcmp(last_edit_text,units,sizeof(units)) && last_edit_text[5]==0);
    CHECK(editCreate(title,platform_editGetText(1234),0,20)>0);
    CHECK(!memcmp(platform_editGetText(1234),value,sizeof(value))); /* alias-safe */
    jstring text=env_unicode(&fake_env,units,5);
    Java_com_nokia_ultra_MrpRuntime_nativeDialogResult(&fake_env,NULL,MR_DIALOG_KEY_OK,text);
    env_delete(&fake_env,text);
    pthread_mutex_lock(&g_queueLock);
    CHECK(g_queueHead!=g_queueTail);
    EmuEvent reply=g_queue[g_queueHead];g_queueHead=(g_queueHead+1)%EVENT_QUEUE_SIZE;
    pthread_mutex_unlock(&g_queueLock);
    CHECK(reply.type==EV_DIALOG && !memcmp(reply.text,value,sizeof(value)));
    CHECK(setHoldTextUcs2be(reply.text)==MR_SUCCESS);free(reply.text);
    char guest[sizeof(value)];CHECK(uc_mem_read(uc,toMrpMemAddr(g_holdText),guest,sizeof(guest))==UC_ERR_OK);
    CHECK(!memcmp(guest,value,sizeof(value)));
    CHECK(editRelease(1234)==MR_SUCCESS && platform_editGetText(1234)==NULL);
    CHECK(editCreate("编辑","中文A😀",0,20)>0 && g_editUtf8);
    CHECK(!memcmp(last_edit_text,units,sizeof(units)) && last_edit_text[5]==0);
    CHECK(setHoldTextUcs2be(value)==MR_SUCCESS && !strcmp(g_holdText,"中文A😀"));
    CHECK(editRelease(1234)==MR_SUCCESS);
    CHECK(editCreate(title,"\0\0",0,20)>0 && !g_editUtf8);
    CHECK(ucs2beLenBytes(g_holdText)==0 && last_edit_text[0]==0);
    CHECK(editRelease(1234)==MR_SUCCESS);
    stopEmulator();

    /* A newer uncommitted draw must never leak into an older published frame. */
    pthread_mutex_lock(&g_fbLock);
    g_frameWidth=240;g_frameHeight=320;g_framePixels=240*320;
    g_frameStorage=calloc(g_framePixels*2,sizeof(uint16_t));CHECK(g_frameStorage!=NULL);
    g_frame=g_frameStorage;g_frameFront=g_frame+g_framePixels;
    for(int i=0;i<g_framePixels;i++) g_frame[i]=0x1234;
    g_frameDirty=1;g_frameSeq=0;g_lastCopiedSeq=0;g_frameReplay=0;
    pthread_mutex_unlock(&g_fbLock);guiCommitFrame();
    uint16_t *source=calloc(g_framePixels,sizeof(uint16_t));CHECK(source!=NULL);
    source[0]=0xf800;guiDrawBitmap(source,0,0,1,1);
    struct TestBitmap bitmap={{240,320,480,ANDROID_BITMAP_FORMAT_RGB_565,0},calloc(g_framePixels,2)};
    CHECK(bitmap.pixels!=NULL);
    CHECK(Java_com_nokia_ultra_MrpRuntime_nativeCopyFrame(&fake_env,NULL,(jobject)&bitmap)==JNI_TRUE);
    CHECK(bitmap.pixels[0]==0x1234 && bitmap.pixels[1]==0x1234);
    guiCommitFrame();
    CHECK(Java_com_nokia_ultra_MrpRuntime_nativeCopyFrame(&fake_env,NULL,(jobject)&bitmap)==JNI_TRUE);
    CHECK(bitmap.pixels[0]==0xf800 && bitmap.pixels[1]==0x1234);
    free(source);free(bitmap.pixels);free(g_frameStorage);
    g_frameStorage=NULL;g_frame=NULL;g_frameFront=NULL;

    g_requestedPaused=0;
    for(int i=0;i<1000;i++) enqueue(EV_KEY,MR_KEY_PRESS,MR_KEY_1,0,NULL);
    Java_com_nokia_ultra_MrpRuntime_nativePause(&fake_env,NULL);
    Java_com_nokia_ultra_MrpRuntime_nativePause(&fake_env,NULL); /* idempotent */
    Java_com_nokia_ultra_MrpRuntime_nativeDialogResult(&fake_env,NULL,MR_DIALOG_KEY_CANCEL,NULL);
    Java_com_nokia_ultra_MrpRuntime_nativeResume(&fake_env,NULL);
    Java_com_nokia_ultra_MrpRuntime_nativeResume(&fake_env,NULL); /* idempotent */
    int inputs=0,controls[3],count=0;
    pthread_mutex_lock(&g_queueLock);
    while(g_queueHead!=g_queueTail) {
        EmuEvent ev=g_queue[g_queueHead];g_queueHead=(g_queueHead+1)%EVENT_QUEUE_SIZE;
        if(ev.type==EV_KEY) inputs++;
        else { CHECK(count<3);controls[count++]=ev.type; }
        free(ev.text);
    }
    pthread_mutex_unlock(&g_queueLock);
    CHECK(inputs==EVENT_QUEUE_SIZE-8);
    CHECK(count==3 && controls[0]==EV_PAUSE && controls[1]==EV_DIALOG && controls[2]==EV_RESUME);
    CHECK(!g_requestedPaused);
    printf("Platform UTF16BE/Chinese/surrogate-pair guest memory and saturated-input control queue contracts passed\n");
}

static _Atomic int guest_running;
static void *busy_guest(void *unused) {
    uc_engine *engine=initEmulator(); CHECK(engine!=NULL);
    /* Actual ARM: add r0,r0,#1; b .-4. It never returns voluntarily. */
    const uint32_t code[]={0xe2800001,0xeafffffd};
    CHECK(uc_mem_write(engine,CODE_ADDRESS,code,sizeof(code))==UC_ERR_OK);
    uint32_t start=CODE_ADDRESS, end=CODE_ADDRESS+0x100;
    atomic_store(&guest_running,1);
    while (!platformShouldStop()) {
        platformWaitWhilePaused();
        if (platformShouldStop()) break;
        CHECK(uc_emu_start(engine,start,end,20000,0)==UC_ERR_OK);
        CHECK(uc_reg_read(engine,UC_ARM_REG_PC,&start)==UC_ERR_OK);
    }
    CHECK(uc_reg_read(engine,UC_ARM_REG_R0,&start)==UC_ERR_OK);
    CHECK(start>0);
    uc_close(engine); bridge_close(); free(mrpMem);mrpMem=NULL;free(zeroPage);zeroPage=NULL;free(scratchMem);scratchMem=NULL;
    return NULL;
}
static void crash_trace(int signal) { void *trace[64];int count=backtrace(trace,64);backtrace_symbols_fd(trace,count,2);_Exit(128+signal); }
int main(int argc,char **argv) {
    signal(SIGSEGV,crash_trace);signal(SIGABRT,crash_trace);
    CHECK(argc==3); fake_env=&env_table;fake_vm=&vm_table;
    unsigned major,minor;uc_version(&major,&minor);printf("Real Unicorn %u.%u; native Linux smoke\n",major,minor);
    /* A missing guest must produce an error, never a false started callback. */
    Java_com_nokia_ultra_MrpRuntime_nativeConfigure(&fake_env,NULL,8,100,240,320);
    Java_com_nokia_ultra_MrpRuntime_nativeStart(&fake_env,(jclass)1,(jstring)argv[1],(jstring)"missing.mrp");
    wait_counter(&errors,1); wait_counter(&exits,1);
    CHECK(atomic_load(&starts)==0 && atomic_load(&errors)==1);
    Java_com_nokia_ultra_MrpRuntime_nativeStop(&fake_env,NULL);
    CHECK(!g_started && uc==NULL && mrpMem==NULL && g_frameStorage==NULL);
    last_error[0]=0;
    engine_round(argv[1],argv[2],1);
    engine_round(argv[1],argv[2],2);
    engine_round(argv[1],"editor.mrp",3);
    unicode_and_queue_contracts();
    /* Independently exercise stop while a real guest is executing an endless loop. */
    g_stop=0;g_requestedPaused=0;
    pthread_t thread;CHECK(pthread_create(&thread,NULL,busy_guest,NULL)==0);
    wait_counter(&guest_running,1);usleep(50000);
    g_requestedPaused=1;usleep(50000);
    int64_t began=nowMs();
    g_stop=1;pthread_mutex_lock(&g_queueLock);pthread_cond_broadcast(&g_queueCond);pthread_mutex_unlock(&g_queueLock);
    CHECK(pthread_join(thread,NULL)==0);CHECK(nowMs()-began<2000);
    printf("PASS: %d checks, real MRP editor roundtrip, resume/reply ordering, upload retries, boot/restart/pause/stop/join plus endless ARM guest stop\n",checks);
    return 0;
}
