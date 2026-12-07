package javax.microedition.media;

import java.util.IdentityHashMap;

/** Owns MMAPI resources for one embedded MIDlet, independently of guest destroyApp(). */
public final class RuntimeAudio {
    private static final IdentityHashMap<Player, Long> players = new IdentityHashMap<>();
    private static final InheritableThreadLocal<Long> owner = new InheritableThreadLocal<>();
    private static long generation = 1;
    private static boolean accepting = true; // Standalone MMAPI users do not require an Activity.

    private RuntimeAudio() {}

    public static long currentSession() {
        Long bound = owner.get();
        if (bound != null) return bound;
        synchronized (RuntimeAudio.class) { return generation; }
    }

    /** Returns the previous binding; restore it when a shared callback thread leaves guest code. */
    public static Long enter(long session) {
        Long previous = owner.get();
        owner.set(session);
        return previous;
    }

    public static void restore(Long previous) {
        if (previous == null) owner.remove();
        else owner.set(previous);
    }

    public static long begin() {
        Player[] abandoned;
        long session;
        synchronized (RuntimeAudio.class) {
            abandoned = players.keySet().toArray(new Player[0]);
            players.clear();
            session = ++generation;
            accepting = true;
        }
        closePlayers(abandoned);
        return session;
    }

    public static void end(long session) {
        Player[] retiring;
        synchronized (RuntimeAudio.class) {
            if (session != generation || !accepting) return;
            accepting = false; // Seal before release or any guest CLOSED callback.
            retiring = players.keySet().toArray(new Player[0]);
            players.clear();
        }
        closePlayers(retiring);
    }

    static long creationTicket() throws MediaException {
        long session = currentSession();
        synchronized (RuntimeAudio.class) {
            if (!accepting || session != generation) throw new MediaException("MIDlet audio session has ended");
        }
        return session;
    }

    static Player track(long session, Player player) throws MediaException {
        synchronized (RuntimeAudio.class) {
            if (accepting && session == generation) {
                players.put(player, session);
                return player;
            }
        }
        closePlayers(new Player[]{player});
        throw new MediaException("MIDlet exited while creating audio");
    }

    public static void released(Player player) {
        synchronized (RuntimeAudio.class) { players.remove(player); }
    }

    private static void closePlayers(Player[] retiring) {
        for (Player player : retiring) {
            try { player.close(); }
            catch (Throwable failure) {
                // A defective player must not leave every remaining player audible.
                failure.printStackTrace();
            }
        }
    }
}
