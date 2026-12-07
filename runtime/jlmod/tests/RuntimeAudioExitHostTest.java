package javax.microedition.media;

import android.media.MediaPlayer;
import com.nokia.mid.sound.Sound;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import javax.microedition.lcdui.event.*;
import javax.microedition.util.ContextHolder;

/** Actual MMAPI factories, runtime registry and shared event queue; native audio is a fake. */
public final class RuntimeAudioExitHostTest {
    private static int checks;
    private static void check(boolean condition, String message) {
        checks++; if (!condition) throw new AssertionError(message);
    }
    private static void await(CountDownLatch latch) {
        try { if (!latch.await(3, TimeUnit.SECONDS)) throw new AssertionError("latch timed out"); }
        catch (InterruptedException failure) { throw new AssertionError(failure); }
    }
    private static MicroPlayer player() throws Exception {
        return (MicroPlayer) Manager.createPlayer(new ByteArrayInputStream(new byte[]{1,2,3}), "audio/midi");
    }
    private static ExecutorService callbacks(MicroPlayer player) throws Exception {
        Field f = MicroPlayer.class.getDeclaredField("callbackExecutor"); f.setAccessible(true);
        return (ExecutorService) f.get(player);
    }
    private static void rejected() throws Exception {
        AtomicBoolean read = new AtomicBoolean();
        try {
            Manager.createPlayer(new InputStream() { public int read() { read.set(true); return -1; } }, "audio/midi");
            throw new AssertionError("ended session created audio");
        } catch (MediaException expected) { check(!read.get(), "closed gate rejects before reading input"); }
    }
    public static void main(String[] args) throws Exception {
        ContextHolder.cache = Path.of(args[0]).toFile(); Files.createDirectories(ContextHolder.cache.toPath());
        long first = RuntimeAudio.begin();
        MicroPlayer a = player(), b = player(); a.setLoopCount(-1); a.start(); b.start();
        Path source = Path.of(a.source.getLocator());
        RuntimeAudio.end(first);
        check(a.getState()==Player.CLOSED && b.getState()==Player.CLOSED,"all live players reach terminal CLOSED");
        check(!Files.exists(source),"exit deletes player-owned cached source");
        check(a.player.nativeReleases==1 && b.player.nativeReleases==1,"looping native players released once");
        check(callbacks(a).isShutdown() && callbacks(b).isShutdown(),"callback executors shut down at close");
        try { a.start(); throw new AssertionError("closed player restarted"); }
        catch (IllegalStateException expected) { check(true,"closed player cannot restart"); }
        a.close(); RuntimeAudio.end(first); check(a.player.nativeReleases==1,"repeat close and runtime end are idempotent");
        rejected();

        // Old game threads inherit their audio identity even if they first create audio after relaunch.
        long old = RuntimeAudio.begin(); Long before = RuntimeAudio.enter(old);
        AtomicReference<Throwable> failure = new AtomicReference<>(); CountDownLatch go = new CountDownLatch(1);
        Thread obsolete = new Thread(() -> { try { await(go); rejected(); } catch (Throwable t) { failure.set(t); } });
        RuntimeAudio.restore(before); RuntimeAudio.end(old);
        long fresh = RuntimeAudio.begin(); MicroPlayer live = player(); live.start();
        obsolete.start(); go.countDown(); obsolete.join(3000);
        check(!obsolete.isAlive() && failure.get()==null,"old inherited thread cannot allocate in new session: "+failure.get());
        RuntimeAudio.end(old); check(live.getState()==Player.STARTED,"stale exit cannot close replacement session");

        // CLOSED listeners may finish after a replacement starts, on a reused callback thread.
        CountDownLatch closing = new CountDownLatch(1), allowCallback = new CountDownLatch(1), callbackDone = new CountDownLatch(1);
        live.addPlayerListener((p,event,data) -> {
            if (!PlayerListener.CLOSED.equals(event)) return;
            closing.countDown(); await(allowCallback);
            try { rejected(); } catch (Throwable t) { failure.set(t); } finally { callbackDone.countDown(); }
        });
        live.close(); await(closing); RuntimeAudio.end(fresh); fresh = RuntimeAudio.begin();
        allowCallback.countDown(); await(callbackDone);
        check(failure.get()==null,"old CLOSED listener cannot allocate in replacement session: "+failure.get());

        // A factory may finish constructing after exit. Its returned resource must be closed/rejected.
        CountDownLatch reading = new CountDownLatch(1), finishRead = new CountDownLatch(1);
        AtomicReference<Throwable> result = new AtomicReference<>();
        Thread constructing = new Thread(() -> {
            try {
                Manager.createPlayer(new InputStream() { boolean done; public int read() {
                    if (done) return -1; done=true; reading.countDown(); await(finishRead); return 1;
                } }, "audio/midi");
                result.set(new AssertionError("in-flight factory escaped gate"));
            } catch (MediaException expected) { } catch (Throwable t) { result.set(t); }
        });
        constructing.start(); await(reading); RuntimeAudio.end(fresh); finishRead.countDown(); constructing.join(3000);
        check(!constructing.isAlive() && result.get()==null,"exit closes concurrently constructed player: "+result.get());
        check(MediaPlayer.latest.nativeReleases==1,"late constructed native resource released");

        // A shared event thread must adopt each queued event's identity, then restore its binding.
        EventQueue queue = new EventQueue(); queue.startProcessing();
        try {
            long stale = RuntimeAudio.begin(); Long previous = RuntimeAudio.enter(stale);
            CountDownLatch entered = new CountDownLatch(1), unblock = new CountDownLatch(1), drained = new CountDownLatch(1);
            queue.postEvent(RunnableEvent.getInstance(() -> { entered.countDown(); await(unblock); }));
            queue.postEvent(RunnableEvent.getInstance(() -> { try { rejected(); } catch (Throwable t) { failure.set(t); } finally { drained.countDown(); } }));
            RuntimeAudio.restore(previous); await(entered); RuntimeAudio.end(stale);
            long next = RuntimeAudio.begin(); unblock.countDown(); await(drained);
            check(failure.get()==null,"queued old callback cannot allocate in next runtime: "+failure.get());
            CountDownLatch newDone = new CountDownLatch(1);
            queue.postEvent(RunnableEvent.getInstance(() -> {
                try { MicroPlayer p=player(); p.start(); p.close(); }
                catch (Throwable t) { failure.set(t); } finally { newDone.countDown(); }
            }));
            await(newDone); check(failure.get()==null,"same shared queue can play for new runtime: "+failure.get());
            RuntimeAudio.end(next);
        } finally { queue.stopProcessing(); }

        // One broken close cannot keep the other audio resources alive.
        long last = RuntimeAudio.begin(); AtomicInteger released = new AtomicInteger();
        RuntimeAudio.track(last,new BasePlayer(){public void close(){throw new IllegalStateException("expected close failure probe");}});
        RuntimeAudio.track(last,new BasePlayer(){public void close(){released.incrementAndGet();}});
        RuntimeAudio.end(last); check(released.get()==1,"broken player does not abort remaining resource release");
        RuntimeAudio.begin();
        System.out.println("RuntimeAudioExitHostTest: "+checks+" checks passed");
    }
}
