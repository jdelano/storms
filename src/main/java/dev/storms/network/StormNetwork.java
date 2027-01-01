package dev.storms.network;

import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

public final class StormNetwork {
    private StormNetwork() {
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        // Client-side handler is registered in StormsClient via RegisterClientPayloadHandlersEvent.
        registrar.playToClient(StormSyncPayload.TYPE, StormSyncPayload.CODEC);
        registrar.playToClient(QuakeSyncPayload.TYPE, QuakeSyncPayload.CODEC);
        registrar.playToClient(FireSyncPayload.TYPE, FireSyncPayload.CODEC);
        registrar.playToClient(VolcanoSyncPayload.TYPE, VolcanoSyncPayload.CODEC);
        registrar.playToClient(HazardSyncPayload.TYPE, HazardSyncPayload.CODEC);
        registrar.playToClient(LeakPayload.TYPE, LeakPayload.CODEC);
        registrar.playToClient(CoastBedPayload.TYPE, CoastBedPayload.CODEC);
    }
}
