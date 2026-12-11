package com.nokia.ultra.consolecore;

import android.graphics.Bitmap;
import com.nesstation.app.core.jni.*;
import java.util.Collections;
import java.util.Map;

/** Unified pull-model API over the retained NesStation JNI symbols. Call on one engine thread. */
public final class ConsoleCore {
    public enum System { FC, SFC, GB, GBC, GBA, MD, PCE }
    private System system;
    private int width, height;
    private int[] pixels;
    private Bitmap bitmap;
    private String lastError = "";

    static String dynamicCoreLibrary(System type) {
        if (type == System.MD) return "genesis_plus_gx_libretro_android";
        if (type == System.PCE) return "geargrafx_libretro_android";
        return null;
    }
    private static String nativeShim(System type) {
        return type == System.FC ? "nescore" : type == System.SFC ? "snescore" :
                (type == System.GB || type == System.GBC || type == System.GBA) ? "gbacore" :
                type == System.MD ? "genesicore" : "pcecore";
    }
    public String lastError() { return lastError; }

    private boolean loaded(String name) {
        try { java.lang.System.loadLibrary(name); return true; }
        catch (UnsatisfiedLinkError | SecurityException e) {
            lastError = "Cannot load " + name + ": " + e.getMessage();
            return false;
        }
    }
    public boolean load(System type, String romPath, String systemDir, String saveDir, String saveName) {
        return load(type, romPath, systemDir, saveDir, saveName, Collections.emptyMap());
    }
    /** Load with core options configured before native ROM initialization. */
    public boolean load(System type, String romPath, String systemDir, String saveDir, String saveName,
                        Map<String, String> options) {
        close();
        lastError = "";
        if (type == null || romPath == null || romPath.isEmpty()) {
            lastError = "A console system and ROM path are required";
            return false;
        }
        String lib = nativeShim(type);
        String dynamicCore = dynamicCoreLibrary(type);
        // Genesis Plus GX and Geargrafx are loaded with dlopen() by the native
        // shims. Pin their APK-installed sonames through this app ClassLoader first.
        if (dynamicCore != null && !loaded(dynamicCore)) return false;
        if (!loaded(lib)) return false;
        try {
            paths(type, systemDir, saveDir, saveName);
            system = type;
            if (options != null) {
                for (Map.Entry<String, String> option : options.entrySet()) {
                    if ("@region".equals(option.getKey())) {
                        if (type == System.FC && option.getValue() != null) {
                            try { setRegion(Integer.parseInt(option.getValue())); }
                            catch (NumberFormatException ignored) { }
                        }
                    } else if (option.getKey() != null && option.getValue() != null) {
                        setOption(option.getKey(), option.getValue());
                    }
                }
            }
            if (!loadRom(type, romPath)) {
                lastError = nativeError(type);
                if (lastError == null || lastError.isEmpty()) lastError = type + " core rejected the ROM";
                close();
                return false;
            }
            if (!refreshFrameStorage()) {
                lastError = type + " core returned invalid video geometry: " + width(type) + "x" + height(type);
                close();
                return false;
            }
            return true;
        } catch (UnsatisfiedLinkError | SecurityException error) {
            lastError = type + " native initialization failed: " + error.getMessage();
            try { close(); } catch (UnsatisfiedLinkError | SecurityException ignored) { system = null; }
            return false;
        }
    }
    public void stepFrame() { if (system != null) { runFrame(system); refreshFrameStorage(); } }
    public Bitmap frame() {
        if (system == null || !refreshFrameStorage() || !getFrame(system, pixels)) return null;
        bitmap.setPixels(pixels, 0, width, 0, 0, width, height);
        return bitmap;
    }
    private boolean refreshFrameStorage() {
        int w = width(system), h = height(system);
        if (w <= 0 || h <= 0 || w > 2048 || h > 2048) return false;
        if (w != width || h != height || pixels == null || bitmap == null) {
            if (bitmap != null && !bitmap.isRecycled()) bitmap.recycle();
            width = w; height = h; pixels = new int[w * h];
            bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        }
        return true;
    }
    public int width() { return width; }
    public int height() { return height; }
    /** UI bit layout: B0,Y1,SELECT2,START3,UP4,DOWN5,LEFT6,RIGHT7,A8,X9,L10,R11. */
    public void input(int player, int bits) { if(system!=null) pad(system, player, nativeButtons(system,bits)); }
    private static int nativeButtons(System s,int b) {
        int d = b & 0xFC; // select/start/directions
        if (s == System.MD || s == System.PCE) return b; // standard libretro layout
        int m = d | ((b >>> 8) & 1) | ((b & 1) << 1); // A/B -> bridge A0/B1
        if (s == System.SFC) m |= ((b >>> 9) & 1) << 8 | ((b & 2) >>> 1) << 9 | ((b >>> 10) & 1) << 10 | ((b >>> 11) & 1) << 11;
        else if (s == System.GBA || s == System.GB || s == System.GBC) m |= ((b >>> 10) & 1) << 8 | ((b >>> 11) & 1) << 9;
        return m;
    }
    /** Actual core refresh rate where reported by native; values are Hz. */
    public double videoRefreshRate() { if(system==null)return 0; switch(system) { case FC:return NesNative.videoRefreshRate(); case SFC:return SnesNative.videoRefreshRate(); case GB:case GBC:case GBA:return GbaNative.videoRefreshRate(); case MD:return GenesisNative.videoRefreshRate(); case PCE:return PceNative.videoRefreshRate(); default:return 0; } }
    /** Set a genuine libretro core option, using that core's documented option key. */
    public void setOption(String key,String value) { if(system==null)return; switch(system) { case FC:NesNative.setCoreOption(key,value);break;case SFC:SnesNative.setCoreOption(key,value);break;case GB:case GBC:case GBA:GbaNative.setCoreOption(key,value);break;case MD:GenesisNative.setCoreOption(key,value);break;case PCE:PceNative.setCoreOption(key,value); } }
    public void setRegion(int region) { if(system==null)return; switch(system) { case FC:NesNative.setRegion(region);break;case SFC:SnesNative.setRegion(region);break;case GB:case GBC:case GBA:GbaNative.setRegion(region);break;case MD:GenesisNative.setRegion(region);break;case PCE:PceNative.setRegion(region); } }
    /** Returns stereo sample frames written to the interleaved L/R array. */
    public int readAudio(short[] interleavedStereo) { return system == null ? 0 : audio(system, interleavedStereo); }
    public int audioSampleRate() { return system == null ? 0 : rate(system); }
    public boolean saveState(int slot, String path) { return system != null && save(system, slot, path); }
    public boolean loadState(int slot, String path) { return system != null && loadStateNative(system, slot, path); }
    public void reset(boolean hard) { if(system!=null) resetNative(system, hard); }
    public void close() {
        if (system != null) { if (system == System.GB || system == System.GBC || system == System.GBA) GbaNative.flushSave(); unload(system); }
        if (bitmap != null && !bitmap.isRecycled()) bitmap.recycle();
        system = null; width = height = 0; pixels = null; bitmap = null;
    }
    /** FDS side count (two sides per disk); zero for cartridge games. */
    public int diskCount() { return system == System.FC ? NesNative.diskCount() : 0; }
    public boolean diskInserted() { return system == System.FC && NesNative.diskInserted(); }
    public int diskSide() { return system == System.FC ? NesNative.diskSide() : -1; }
    public boolean setDiskInserted(boolean inserted) { return system == System.FC && NesNative.setDiskInserted(inserted); }
    /** Select a zero-based FDS side while the disk is ejected. */
    public boolean setDiskSide(int side) { return system == System.FC && NesNative.setDiskSide(side); }

    private static String nativeError(System s) {
        switch (s) {
            case FC: return NesNative.lastError();
            case SFC: return SnesNative.lastError();
            case GB: case GBC: case GBA: return GbaNative.lastError();
            case MD: return GenesisNative.lastError();
            default: return PceNative.lastError();
        }
    }
    private static void paths(System s,String sys,String save,String name) {
        switch(s) { case FC: NesNative.setPaths(sys,save); NesNative.setSaveName(name); break; case SFC: SnesNative.setPaths(sys,save); SnesNative.setSaveName(name); break; case GB: case GBC: case GBA: GbaNative.setPaths(sys,save); GbaNative.setSaveName(name); break; case MD: GenesisNative.setPaths(sys,save); GenesisNative.setSaveName(name); break; case PCE: PceNative.setPaths(sys,save); PceNative.setSaveName(name); }
    }
    private static boolean loadRom(System s,String p) { switch(s) { case FC:return NesNative.loadRom(p); case SFC:return SnesNative.loadRom(p); case GB:case GBC:case GBA:return GbaNative.loadRom(p); case MD:return GenesisNative.loadRom(p); default:return PceNative.loadRom(p); } }
    private static int width(System s) { switch(s) { case FC:return NesNative.videoWidth(); case SFC:return SnesNative.videoWidth(); case GB:case GBC:case GBA:return GbaNative.videoWidth(); case MD:return GenesisNative.videoWidth(); default:return PceNative.videoWidth(); } }
    private static int height(System s) { switch(s) { case FC:return 240; case SFC:return SnesNative.videoHeight(); case GB:case GBC:case GBA:return GbaNative.videoHeight(); case MD:return GenesisNative.videoHeight(); default:return PceNative.videoHeight(); } }
    private static boolean getFrame(System s,int[] p) { switch(s) { case FC:return NesNative.getFrameBuffer(p); case SFC:return SnesNative.getFrameBuffer(p); case GB:case GBC:case GBA:return GbaNative.getFrameBuffer(p); case MD:return GenesisNative.getFrameBuffer(p); default:return PceNative.getFrameBuffer(p); } }
    private static void runFrame(System s) { switch(s) { case FC:NesNative.runFrame();break; case SFC:SnesNative.runFrame();break; case GB:case GBC:case GBA:GbaNative.runFrame();break; case MD:GenesisNative.runFrame();break; case PCE:PceNative.runFrame(); } }
    private static void pad(System s,int p,int b) { switch(s) { case FC: if(p==0)NesNative.setPad1(b);else NesNative.setPad2(b);break; case SFC:if(p==0)SnesNative.setPad1(b);else SnesNative.setPad2(b);break; case GB:case GBC:case GBA:if(p==0)GbaNative.setPad1(b);else GbaNative.setPad2(b);break; case MD:if(p==0)GenesisNative.setPad1(b);else GenesisNative.setPad2(b);break; case PCE:if(p==0)PceNative.setPad1(b);else PceNative.setPad2(b); } }
    private static int audio(System s,short[] a) { switch(s) { case FC:return NesNative.readAudio(a); case SFC:return SnesNative.readAudio(a); case GB:case GBC:case GBA:return GbaNative.readAudio(a); case MD:return GenesisNative.readAudio(a); default:return PceNative.readAudio(a); } }
    private static int rate(System s) { switch(s) { case FC:return NesNative.audioSampleRate(); case SFC:return SnesNative.audioSampleRate(); case GB:case GBC:case GBA:return GbaNative.audioSampleRate(); case MD:return GenesisNative.audioSampleRate(); default:return PceNative.audioSampleRate(); } }
    private static boolean save(System s,int slot,String p) { switch(s) { case FC:return NesNative.saveState(slot,p); case SFC:return SnesNative.saveState(slot,p); case GB:case GBC:case GBA:return GbaNative.saveState(slot,p); case MD:return GenesisNative.saveState(slot,p); default:return PceNative.saveState(slot,p); } }
    private static boolean loadStateNative(System s,int slot,String p) { switch(s) { case FC:return NesNative.loadState(slot,p); case SFC:return SnesNative.loadState(slot,p); case GB:case GBC:case GBA:return GbaNative.loadState(slot,p); case MD:return GenesisNative.loadState(slot,p); default:return PceNative.loadState(slot,p); } }
    private static void resetNative(System s,boolean h) { switch(s) { case FC:NesNative.reset(h);break;case SFC:SnesNative.reset(h);break;case GB:case GBC:case GBA:GbaNative.reset(h);break;case MD:GenesisNative.reset(h);break;case PCE:PceNative.reset(h); } }
    private static void unload(System s) { switch(s) { case FC:NesNative.unload();break;case SFC:SnesNative.unload();break;case GB:case GBC:case GBA:GbaNative.unload();break;case MD:GenesisNative.unload();break;case PCE:PceNative.unload(); } }
}
