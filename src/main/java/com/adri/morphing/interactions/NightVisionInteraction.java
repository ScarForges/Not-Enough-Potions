package com.adri.morphing.interactions;

import com.adri.morphing.util.SchedulerManager;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.ColorLight;
import com.hypixel.hytale.protocol.ComponentUpdateType;
import com.hypixel.hytale.protocol.DynamicLightUpdate;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.WaitForDataFrom;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.modules.entity.tracker.EntityTrackerSystems;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

public class NightVisionInteraction extends SimpleInstantInteraction {

    private static final int NIGHT_VISION_DURATION_SECONDS = 120;
    private static final byte LIGHT_RADIUS = (byte) 255;
    private static final byte LIGHT_R = 1;
    private static final byte LIGHT_G = 1;
    private static final byte LIGHT_B = 1;

    private static final Map<UUID, ScheduledFuture<?>> activeTimers = new ConcurrentHashMap<>();
    private static final Map<UUID, NightVisionData> activeData = new ConcurrentHashMap<>();

    private static class NightVisionData {
        final Player player;
        final World world;
        final Ref<EntityStore> ref;
        final Store<EntityStore> store;

        NightVisionData(Player player, World world, Ref<EntityStore> ref, Store<EntityStore> store) {
            this.player = player;
            this.world = world;
            this.ref = ref;
            this.store = store;
        }
    }

    public static final BuilderCodec<NightVisionInteraction> CODEC = BuilderCodec.builder(
            NightVisionInteraction.class, NightVisionInteraction::new, SimpleInstantInteraction.CODEC).build();

    public NightVisionInteraction() {
        super();
    }

    @Override
    public WaitForDataFrom getWaitForDataFrom() {
        return WaitForDataFrom.Server;
    }

    @Override
    protected void firstRun(InteractionType interactionType, InteractionContext context, CooldownHandler cooldownHandler) {
        try {
            Ref<EntityStore> entityRef = context.getEntity();
            if (entityRef == null || !entityRef.isValid()) return;
            Store<EntityStore> store = entityRef.getStore();
            if (store == null) return;
            Player player = store.getComponent(entityRef, Player.getComponentType());
            if (player == null) return;
            PlayerRef playerRef = store.getComponent(entityRef, PlayerRef.getComponentType());
            if (playerRef == null) return;
            World world = store.getExternalData().getWorld();
            if (world == null) return;
            UUID playerId = playerRef.getUuid();

            cancelExistingTimer(playerId);

            world.execute(() -> {
                try {
                    if (!entityRef.isValid()) return;

                    // Get this player's EntityViewer to send DynamicLight to themselves
                    EntityTrackerSystems.EntityViewer viewer = store.getComponent(
                            entityRef, EntityTrackerSystems.EntityViewer.getComponentType());
                    if (viewer == null) return;

                    // Create DynamicLightUpdate with bright white light and max radius
                    DynamicLightUpdate lightUpdate = new DynamicLightUpdate(
                            new ColorLight(LIGHT_RADIUS, LIGHT_R, LIGHT_G, LIGHT_B));

                    // Queue the update to the player's own entity
                    viewer.queueUpdate(entityRef, lightUpdate);

                    activeData.put(playerId, new NightVisionData(player, world, entityRef, store));
                } catch (Exception e) {
                    // Silently handle
                }
            });

            ScheduledFuture<?> future = SchedulerManager.schedule(
                    () -> removeNightVision(playerId),
                    NIGHT_VISION_DURATION_SECONDS, TimeUnit.SECONDS);
            activeTimers.put(playerId, future);
        } catch (Exception e) {
            // Silently handle
        }
    }

    private static void removeNightVision(UUID playerId) {
        NightVisionData data = activeData.remove(playerId);
        activeTimers.remove(playerId);
        if (data == null) return;

        try {
            if (data.world != null && data.ref != null && data.ref.isValid()) {
                data.world.execute(() -> {
                    try {
                        EntityTrackerSystems.EntityViewer viewer = data.store.getComponent(
                                data.ref, EntityTrackerSystems.EntityViewer.getComponentType());
                        if (viewer != null) {
                            viewer.queueRemove(data.ref, ComponentUpdateType.DynamicLight);
                        }
                    } catch (Exception e) {
                        // Silently handle
                    }
                });
            }
        } catch (Exception e) {
            // Silently handle
        }
    }

    private void cancelExistingTimer(UUID playerId) {
        ScheduledFuture<?> existingFuture = activeTimers.get(playerId);
        if (existingFuture != null && !existingFuture.isDone()) {
            existingFuture.cancel(false);
            removeNightVision(playerId);
        }
    }

    public static void cancelNightVisionForPlayer(UUID playerId) {
        ScheduledFuture<?> future = activeTimers.remove(playerId);
        if (future != null && !future.isDone()) future.cancel(false);
        NightVisionData data = activeData.remove(playerId);
        if (data != null && data.world != null && data.ref != null && data.ref.isValid()) {
            data.world.execute(() -> {
                try {
                    EntityTrackerSystems.EntityViewer viewer = data.store.getComponent(
                            data.ref, EntityTrackerSystems.EntityViewer.getComponentType());
                    if (viewer != null) {
                        viewer.queueRemove(data.ref, ComponentUpdateType.DynamicLight);
                    }
                } catch (Exception e) {
                    // Silently handle
                }
            });
        }
    }

    public static boolean hasActiveNightVision(UUID playerId) {
        return activeData.containsKey(playerId);
    }

    /**
     * Refreshes the night vision timer for a player (restarts duration without re-applying the light).
     */
    public static void refreshNightVisionForPlayer(Player player, World world, Store<EntityStore> store, Ref<EntityStore> entityRef) {
        PlayerRef playerRef = store.getComponent(entityRef, PlayerRef.getComponentType());
        if (playerRef == null) return;
        UUID playerId = playerRef.getUuid();
        if (!activeData.containsKey(playerId)) return;
        
        // Cancel old timer
        ScheduledFuture<?> old = activeTimers.remove(playerId);
        if (old != null) old.cancel(false);
        
        // Update stored data
        activeData.put(playerId, new NightVisionData(player, world, entityRef, store));
        
        // Schedule new timer with full duration
        ScheduledFuture<?> newTimer = SchedulerManager.schedule(
                () -> removeNightVision(playerId),
                NIGHT_VISION_DURATION_SECONDS, TimeUnit.SECONDS);
        activeTimers.put(playerId, newTimer);
    }

    @Override
    protected void simulateFirstRun(InteractionType interactionType, InteractionContext context, CooldownHandler cooldownHandler) {
    }

    @Override
    public boolean walk(com.hypixel.hytale.server.core.modules.interaction.interaction.config.data.Collector collector, InteractionContext context) {
        return false;
    }

    @Override
    public boolean needsRemoteSync() {
        return true;
    }
}
