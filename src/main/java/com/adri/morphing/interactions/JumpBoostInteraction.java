package com.adri.morphing.interactions;

import com.adri.morphing.util.SchedulerManager;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.MovementSettings;
import com.hypixel.hytale.protocol.WaitForDataFrom;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.movement.MovementManager;
import com.hypixel.hytale.server.core.io.PacketHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

public class JumpBoostInteraction extends SimpleInstantInteraction {

    private static final int JUMP_BOOST_DURATION_SECONDS = 60;
    private static final float BOOSTED_JUMP_FORCE = 16.0f; // ~2x default

    private static final Map<UUID, ScheduledFuture<?>> activeTimers = new ConcurrentHashMap<>();
    private static final Map<UUID, JumpData> activeData = new ConcurrentHashMap<>();

    private static class JumpData {
        final Player player;
        final World world;

        JumpData(Player player, World world) {
            this.player = player;
            this.world = world;
        }
    }

    public static final BuilderCodec<JumpBoostInteraction> CODEC = BuilderCodec.builder(
            JumpBoostInteraction.class, JumpBoostInteraction::new, SimpleInstantInteraction.CODEC).build();

    public JumpBoostInteraction() {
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

            CompletableFuture.runAsync(() -> {
                try {
                    MovementManager movementManager = store.getComponent(entityRef, MovementManager.getComponentType());
                    if (movementManager != null) {
                        MovementSettings settings = movementManager.getSettings();
                        if (settings != null) {
                            settings.jumpForce = BOOSTED_JUMP_FORCE;
                            PacketHandler packetHandler = playerRef.getPacketHandler();
                            if (packetHandler != null) {
                                movementManager.update(packetHandler);
                                activeData.put(playerId, new JumpData(player, world));
                                scheduleReset(playerId);
                            }
                        }
                    }
                } catch (Exception e) {
                    // Silently handle
                }
            }, world);
        } catch (Exception e) {
            // Silently handle
        }
    }

    private void scheduleReset(UUID playerId) {
        ScheduledFuture<?> existingTimer = activeTimers.remove(playerId);
        if (existingTimer != null) existingTimer.cancel(false);

        ScheduledFuture<?> timer = SchedulerManager.schedule(() -> {
            try {
                JumpData data = activeData.remove(playerId);
                if (data == null) return;
                data.world.execute(() -> {
                    try {
                        Ref<EntityStore> ref = data.player.getReference();
                        if (ref == null || !ref.isValid()) return;
                        Store<EntityStore> store = ref.getStore();
                        if (store == null) return;
                        MovementManager movementManager = store.getComponent(ref, MovementManager.getComponentType());
                        if (movementManager != null) movementManager.resetDefaultsAndUpdate(ref, store);
                    } catch (Exception e) {
                        // Silently handle
                    }
                });
            } catch (Exception e) {
                // Silently handle
            } finally {
                activeTimers.remove(playerId);
            }
        }, JUMP_BOOST_DURATION_SECONDS, TimeUnit.SECONDS);

        activeTimers.put(playerId, timer);
    }

    public static void cancelJumpBoostForPlayer(UUID playerId) {
        activeData.remove(playerId);
        ScheduledFuture<?> timer = activeTimers.remove(playerId);
        if (timer != null) timer.cancel(false);
    }

    public static boolean hasActiveJumpBoost(UUID playerId) {
        return activeData.containsKey(playerId);
    }

    public static void refreshJumpBoostForPlayer(Player player, World world, Store<EntityStore> store, Ref<EntityStore> entityRef) {
        PlayerRef playerRef = store.getComponent(entityRef, PlayerRef.getComponentType());
        if (playerRef == null) return;
        UUID playerId = playerRef.getUuid();
        activeData.put(playerId, new JumpData(player, world));
        ScheduledFuture<?> existingTimer = activeTimers.remove(playerId);
        if (existingTimer != null) existingTimer.cancel(false);
        ScheduledFuture<?> timer = SchedulerManager.schedule(() -> {
            try {
                JumpData data = activeData.remove(playerId);
                if (data == null) return;
                world.execute(() -> {
                    try {
                        Ref<EntityStore> ref = player.getReference();
                        if (ref == null || !ref.isValid()) return;
                        Store<EntityStore> st = ref.getStore();
                        if (st == null) return;
                        MovementManager movementManager = st.getComponent(ref, MovementManager.getComponentType());
                        if (movementManager != null) movementManager.resetDefaultsAndUpdate(ref, st);
                    } catch (Exception e) {
                        // Silently handle
                    }
                });
            } catch (Exception e) {
                // Silently handle
            } finally {
                activeTimers.remove(playerId);
            }
        }, JUMP_BOOST_DURATION_SECONDS, TimeUnit.SECONDS);
        activeTimers.put(playerId, timer);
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
