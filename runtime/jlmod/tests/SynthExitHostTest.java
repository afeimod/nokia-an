package ru.woesss.j2me.mmapi.synth;

import java.lang.reflect.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.microedition.media.*;
import ru.woesss.j2me.mmapi.FileCacheDataSource;

/** Production SynthPlayer with a deterministic Library boundary, no native synth execution. */
public final class SynthExitHostTest {
    public static void main(String[] args) throws Exception {
        javax.microedition.util.ContextHolder.cache = java.nio.file.Path.of(args[0]).toFile();
        java.nio.file.Files.createDirectories(javax.microedition.util.ContextHolder.cache.toPath());
        AtomicInteger starts = new AtomicInteger(), closes = new AtomicInteger(), drains = new AtomicInteger();
        AtomicReference<Object> listener = new AtomicReference<>();
        Method callback=SynthPlayer.class.getDeclaredMethod("postEvent",int.class,long.class); callback.setAccessible(true);
        Library library = (Library) Proxy.newProxyInstance(Library.class.getClassLoader(), new Class[]{Library.class}, (p,m,a) -> {
            switch (m.getName()) {
                case "setListener" -> listener.set(a[1]);
                case "start" -> starts.incrementAndGet();
                case "pause" -> { drainNativeCallback(callback, listener.get()); drains.incrementAndGet(); }
                case "close" -> { drainNativeCallback(callback, listener.get()); drains.incrementAndGet(); closes.incrementAndGet(); }
            }
            if (m.getReturnType()==long.class) return 1L;
            if (m.getReturnType()==int.class) return 0;
            if (m.getReturnType()==boolean.class) return true;
            return null;
        });
        var source = new FileCacheDataSource("audio/midi", "mid");
        SynthPlayer player = new SynthPlayer(library, source);
        player.addPlayerListener((p,e,d)->{}); player.start(); player.stop(); player.start(); player.close(); player.close();
        if (drains.get()!=2) throw new AssertionError("native pause/close callback drains did not complete");
        if (player.getState()!=Player.CLOSED || closes.get()!=1) throw new AssertionError("synth close not terminal/idempotent");
        for (int event=1;event<=3;event++) callback.invoke(player,event,123L);
        if (player.getState()!=Player.CLOSED) throw new AssertionError("late native callback revived a closed synth");
        try { player.start(); throw new AssertionError("closed synth restarted"); } catch (IllegalStateException expected) {}
        if (starts.get()!=2) throw new AssertionError("closed synth reached native start");
        Field field=SynthPlayer.class.getDeclaredField("callbackExecutor");field.setAccessible(true);
        ExecutorService executor=(ExecutorService)field.get(player);
        if (!executor.isShutdown() || !executor.awaitTermination(3,TimeUnit.SECONDS)) throw new AssertionError("synth callback thread leaked");
        System.out.println("SynthExitHostTest: 9 checks passed (terminal close, native callbacks, pause/close callback drains, restart gate, callback thread)");
    }

    private static void drainNativeCallback(Method callback, Object player) throws Exception {
        // Native stream stop/close waits for its render callback to return. The Java
        // callback must return even while the lifecycle caller owns the player monitor.
        FutureTask<Void> task = new FutureTask<>(() -> { callback.invoke(player, 2, 123L); return null; });
        Thread render = new Thread(task, "FakeOboeCallback");
        render.setDaemon(true);
        render.start();
        try { task.get(2, TimeUnit.SECONDS); }
        catch (TimeoutException deadlock) { throw new AssertionError("native callback waits for lifecycle monitor", deadlock); }
    }
}
