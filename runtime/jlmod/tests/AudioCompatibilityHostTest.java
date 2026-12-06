package javax.microedition.media;

import android.media.MediaPlayer;
import com.nokia.mid.sound.Sound;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import javax.microedition.amms.control.PanControl;
import javax.microedition.io.Connector;
import javax.microedition.media.control.VolumeControl;
import javax.microedition.media.protocol.ContentDescriptor;
import javax.microedition.media.protocol.DataSource;
import javax.microedition.media.protocol.SourceStream;
import javax.microedition.util.ContextHolder;
import ru.woesss.j2me.mmapi.synth.SynthPluginFactory;

/** Routing/state regressions using actual production MMAPI classes, not a codec test. */
public final class AudioCompatibilityHostTest {
    private static final byte[] MIDI = {
        'M', 'T', 'h', 'd', 0, 0, 0, 6, 0, 0, 0, 1, 0, 96,
        'M', 'T', 'r', 'k', 0, 0, 0, 12,
        0, (byte) 0x90, 60, 100, 96, (byte) 0x80, 60, 0,
        0, (byte) 0xff, 0x2f, 0
    };
    private static final byte[] WAV = {
        'R', 'I', 'F', 'F', 38, 0, 0, 0, 'W', 'A', 'V', 'E',
        'f', 'm', 't', ' ', 16, 0, 0, 0, 1, 0, 1, 0,
        64, 31, 0, 0, 64, 31, 0, 0, 1, 0, 8, 0,
        'd', 'a', 't', 'a', 2, 0, 0, 0, 0, (byte) 255
    };
    private static int checks;
    private static final List<String> failures = new ArrayList<>();
    private static final List<Player> players = new ArrayList<>();
    private interface Case { void run() throws Exception; }

    private static void check(boolean ok, String message) {
        checks++;
        if (!ok) throw new AssertionError(message);
    }

    private static void test(String name, Case action) throws Exception {
        try {
            action.run();
            System.out.println("PASS " + name);
        } catch (Throwable e) {
            failures.add(name + ": " + e);
            System.err.println("FAIL " + name + ": " + e);
        } finally {
            for (Player p : players) {
                p.close();
                if (p instanceof MicroPlayer) {
                    Field field = MicroPlayer.class.getDeclaredField("callbackExecutor");
                    field.setAccessible(true);
                    ExecutorService executor = (ExecutorService) field.get(p);
                    executor.shutdown();
                    check(executor.awaitTermination(3, TimeUnit.SECONDS), "callbacks terminate in host cleanup");
                }
            }
            players.clear();
            SynthPluginFactory.acceptMidi = false;
            MediaPlayer.failNextSource = MediaPlayer.failNextPrepare = false;
        }
    }

    private static Player track(Player p) { players.add(p); return p; }
    private static Player create(String type) throws Exception {
        return track(Manager.createPlayer(new ByteArrayInputStream(MIDI), type));
    }
    private static MicroPlayer micro(String type) throws Exception {
        Player p = create(type);
        check(p instanceof MicroPlayer, "must select a real decoder for " + type);
        return (MicroPlayer) p;
    }

    public static void main(String[] args) throws Exception {
        ContextHolder.cache = Path.of(args[0]).toFile();
        Files.createDirectories(ContextHolder.cache.toPath());
        test("missing MIME uses decoder and preserves bytes", () -> {
            MicroPlayer p = micro(null);
            check(Arrays.equals(MIDI, Files.readAllBytes(Path.of(p.source.getLocator()))), "cached bytes unchanged");
            p.start();
            check(p.getState() == Player.STARTED && ((MediaPlayer) p.player).nativeStarts == 1, "decoder actually starts");
        });
        test("MIDI WAV and MPEG MIME aliases reach decoder", () -> {
            for (String type : new String[]{"audio/mid", "audio/x-mid", "audio/sp-midi", "audio/x-sp-midi",
                    "audio/wave", "audio/vnd.wave", "audio/x-mp3", "audio/mpeg3", "audio/x-mpeg",
                    " AUDIO/MIDI ; charset=binary "}) {
                MicroPlayer p = micro(type);
                p.realize();
                check(p.getContentType().equals(type.toLowerCase(Locale.ROOT).contains("midi")
                        || type.contains("/mid") || type.contains("/x-mid") ? "audio/midi"
                        : type.contains("wave") ? "audio/wav" : "audio/mpeg"), "canonical MIME " + type);
            }
            check(Arrays.asList(Manager.getSupportedContentTypes(null)).contains("audio/sp-midi"), "alias advertised to probing games");
        });
        test("MIME matching is independent of Turkish default locale", () -> {
            Locale previous = Locale.getDefault();
            try {
                Locale.setDefault(Locale.forLanguageTag("tr-TR"));
                micro("AUDIO/MIDI").start();
            } finally { Locale.setDefault(previous); }
        });
        test("uppercase and unknown resource extensions close their streams", () -> {
            for (String name : new String[]{"resource://music.MID", "resource://music.bin"}) {
                final boolean[] closed = {false};
                Connector.next = new ByteArrayInputStream(MIDI) {
                    @Override public void close() { closed[0] = true; }
                };
                Player p = track(Manager.createPlayer(name));
                check(p instanceof MicroPlayer, "resource selects decoder " + name);
                check(closed[0], "manager-owned stream closed after caching");
                p.realize();
                if (name.endsWith("MID")) check("audio/midi".equals(p.getContentType()), "uppercase suffix resolved");
            }
        });
        test("custom DataSource shares MIDI plugin routing", () -> {
            SynthPluginFactory.acceptMidi = true;
            MemorySource source = new MemorySource("audio/sp-midi", MIDI);
            Player p = track(Manager.createPlayer(source));
            check(p instanceof SynthPluginFactory.ProbePlayer, "same plugin as InputStream overload");
            check(source.connected && source.disconnected, "original source released after caching");
            check(Arrays.equals(MIDI, Files.readAllBytes(Path.of(SynthPluginFactory.accepted.getLocator()))), "plugin receives exact bytes");
        });
        test("DataSource resolves type after connect", () -> {
            SynthPluginFactory.acceptMidi = true;
            MemorySource source = new MemorySource(null, MIDI) {
                @Override public String getContentType() { return connected ? "audio/x-midi" : null; }
            };
            check(track(Manager.createPlayer(source)) instanceof SynthPluginFactory.ProbePlayer, "connected MIME passed to plugin");
            check(source.disconnected, "late-typed source released");
        });
        test("empty and failing sources disconnect", () -> {
            MemorySource empty = new MemorySource("audio/midi", MIDI) {
                @Override public SourceStream[] getStreams() { return new SourceStream[0]; }
            };
            try { Manager.createPlayer(empty); throw new AssertionError("empty source accepted"); }
            catch (MediaException expected) { check(empty.disconnected, "empty source released"); }
            MemorySource failed = new MemorySource("audio/midi", MIDI) {
                @Override public int read(byte[] b, int o, int n) throws IOException { throw new IOException("broken stream"); }
            };
            try { Manager.createPlayer(failed); throw new AssertionError("broken source accepted"); }
            catch (IOException expected) { check(failed.disconnected, "failed source released"); }
        });
        test("caller owns InputStream and unknown MIME keeps stub behavior", () -> {
            final boolean[] closed = {false};
            InputStream stream = new ByteArrayInputStream(MIDI) { @Override public void close() { closed[0] = true; } };
            track(Manager.createPlayer(stream, "audio/midi"));
            check(!closed[0], "caller stream remains open");
            long before;
            try (var files = Files.list(ContextHolder.cache.toPath())) { before = files.count(); }
            Player unsupported = create("application/x-unsupported");
            check(unsupported.getClass() == BasePlayer.class, "unsupported explicit type remains compatible stub");
            try (var files = Files.list(ContextHolder.cache.toPath())) { check(files.count() == before, "rejected cache removed"); }
        });
        test("source setup failure retries instead of poisoning native state", () -> {
            AndroidPlayer p = new AndroidPlayer();
            try {
                p.setDataSource("test.mid"); p.setVolume(0.3f, 0.7f); p.setLooping(true); p.seekTo(25);
                MediaPlayer.failNextSource = true;
                try { p.start(); throw new AssertionError("source failure hidden"); }
                catch (IllegalStateException expected) { check(expected.getCause() instanceof IOException, "cause preserved"); }
                check(p.nativeStarts == 0, "native start skipped on setup failure");
                p.start();
                check(p.nativeStarts == 1 && p.nativeResets == 1, "retry reinitializes source");
                check(p.left == 0.3f && p.right == 0.7f && ((MediaPlayer) p).looping && p.position == 25, "volume loop seek preserved across failure");
            } finally { p.release(); }
        });
        test("MMAPI prepare failure surfaces and next start recovers", () -> {
            MicroPlayer p = micro("audio/midi");
            MediaPlayer.failNextPrepare = true;
            try { p.start(); throw new AssertionError("prepare failure hidden"); }
            catch (MediaException expected) { check(expected.getCause() instanceof IllegalStateException, "checked MMAPI error preserves cause"); }
            check(p.getState() == Player.PREFETCHED, "failed start does not report STARTED");
            p.start();
            check(p.player.nativePrepares == 2 && p.player.nativeStarts == 1, "second start prepares and starts");
        });
        test("reset clears a pending seek before first load", () -> {
            AndroidPlayer p = new AndroidPlayer();
            try {
                p.setDataSource("test.mid"); p.seekTo(200); p.reset(); p.start();
                check(p.position == 0, "reset discards queued seek");
            } finally { p.release(); }
        });
        test("mute pan level stop deallocate and replay remain functional", () -> {
            MicroPlayer p = micro("audio/midi"); p.realize();
            VolumeControl volume = (VolumeControl) p.getControl("VolumeControl");
            PanControl pan = (PanControl) p.getControl(PanControl.class.getName());
            volume.setLevel(65); pan.setPan(-40); volume.setMute(true); p.start();
            check(p.player.left == 0 && p.player.right == 0, "mute applied on first load");
            p.stop(); volume.setLevel(80); p.start();
            check(p.player.left == 0 && p.player.right == 0, "level change while muted stays silent");
            volume.setMute(false);
            check(p.player.left > p.player.right && p.player.right > 0, "unmute restores volume and pan");
            p.stop(); p.deallocate(); p.start();
            check(p.player.nativeStarts == 3 && p.player.left > p.player.right, "deallocate/start preserves controls");
            p.player.complete(); p.start();
            check(p.player.nativeStarts == 4 && p.getState() == Player.STARTED, "completed sound can replay");
        });
        test("Nokia Sound gain and finite-loop replay use same working player", () -> {
            Sound sound = new Sound(WAV, Sound.FORMAT_WAV);
            Field field = Sound.class.getDeclaredField("player"); field.setAccessible(true);
            MicroPlayer p = (MicroPlayer) track((Player) field.get(sound));
            sound.setGain(0); sound.play(2);
            check(p.player.left == 0 && p.player.nativeStarts == 1, "Nokia gain zero applied");
            sound.setGain(255);
            check(p.player.left == 1 && p.player.right == 1, "Nokia gain restored");
            p.player.complete(); check(p.player.nativeStarts == 2, "second finite loop starts");
            p.player.complete(); check(p.getState() == Player.PREFETCHED, "finite loops stop");
            sound.play(1); check(p.player.nativeStarts == 3, "Nokia sound replays after completion");
        });
        System.out.println("AudioCompatibilityHostTest: " + checks + " checks, " + failures.size() + " failed cases");
        if (!failures.isEmpty()) throw new AssertionError(String.join("\n", failures));
    }

    private static class MemorySource extends DataSource implements SourceStream {
        private final String type;
        private final ByteArrayInputStream data;
        boolean connected, disconnected;
        MemorySource(String type, byte[] bytes) { super(null); this.type = type; data = new ByteArrayInputStream(bytes); }
        public String getContentType() { return type; }
        public void connect() { connected = true; }
        public void disconnect() { disconnected = true; }
        public void start() {}
        public void stop() {}
        public SourceStream[] getStreams() { return new SourceStream[]{this}; }
        public Control getControl(String name) { return null; }
        public Control[] getControls() { return new Control[0]; }
        public ContentDescriptor getContentDescriptor() { return new ContentDescriptor(type); }
        public long getContentLength() { return MIDI.length; }
        public int getSeekType() { return NOT_SEEKABLE; }
        public int getTransferSize() { return 1; }
        public int read(byte[] b, int o, int n) throws IOException { return data.read(b, o, Math.min(n, 1)); }
        public long seek(long pos) { return 0; }
        public long tell() { return 0; }
    }
}
