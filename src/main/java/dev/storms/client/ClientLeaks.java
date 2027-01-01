package dev.storms.client;

import dev.storms.network.LeakPayload;
import java.util.List;

/** Where flood water is forcing its way through walls near the player, as the server last said. */
public final class ClientLeaks {
    private static List<LeakPayload.Leak> leaks = List.of();

    private ClientLeaks() {
    }

    public static void apply(LeakPayload payload) {
        leaks = payload.leaks();
    }

    public static List<LeakPayload.Leak> leaks() {
        return leaks;
    }

    public static void clear() {
        leaks = List.of();
    }
}
