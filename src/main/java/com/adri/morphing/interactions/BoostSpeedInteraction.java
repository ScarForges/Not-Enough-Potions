package com.adri.morphing.interactions;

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

import com.adri.morphing.util.SchedulerManager;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

public class BoostSpeedInteraction extends SimpleInstantInteraction {
    
    private static final int SPEED_DURATION_SECONDS = 60;
    
    private static final Map<UUID, ScheduledFuture<?>> activeSpeedTimers = new ConcurrentHashMap<>();
    private static final Map<UUID, SpeedData> activeSpeedData = new ConcurrentHashMap<>();
    
    private static class SpeedData {
        final Player player;
        final World world;
        
        SpeedData(Player player, World world) {
            this.player = player;
            this.world = world;
        }
    }
    
    public static final BuilderCodec<BoostSpeedInteraction> CODEC = BuilderCodec.builder(
            BoostSpeedInteraction.class, 
            BoostSpeedInteraction::new,
            SimpleInstantInteraction.CODEC
        ).build();
    
    public BoostSpeedInteraction() {
        super();
    }
    
    @Override
    public WaitForDataFrom getWaitForDataFrom() {
        return WaitForDataFrom.Server;
    }
    
    @Override
    protected void firstRun(InteractionType interactionType, InteractionContext context, 
                            CooldownHandler cooldownHandler) {
        try {
            Ref<EntityStore> entityRef = context.getEntity();
            if (entityRef == null || !entityRef.isValid()) {
                return;
            }
            
            Store<EntityStore> store = entityRef.getStore();
            if (store == null) {
                return;
            }
            
            Player player = store.getComponent(entityRef, Player.getComponentType());
            if (player == null) {
                return;
            }
            
            PlayerRef playerRef = store.getComponent(entityRef, PlayerRef.getComponentType());
            if (playerRef == null) {
                return;
            }
            
            World world = store.getExternalData().getWorld();
            if (world == null) {
                return;
            }
            
            UUID playerId = playerRef.getUuid();
            
            CompletableFuture.runAsync(() -> {
                try {
                    MovementManager movementManager = store.getComponent(entityRef, MovementManager.getComponentType());
                    if (movementManager != null) {
                        MovementSettings settings = movementManager.getSettings();
                        if (settings != null) {
                            settings.baseSpeed = 7.5f;
                            settings.maxSpeedMultiplier = 1.5f;
                            settings.forwardRunSpeedMultiplier = 1.3f;
                            settings.forwardSprintSpeedMultiplier = 1.5f;
                            
                            PacketHandler packetHandler = playerRef.getPacketHandler();
                            if (packetHandler != null) {
                                movementManager.update(packetHandler);
                                activeSpeedData.put(playerId, new SpeedData(player, world));
                                scheduleSpeedReset(playerId);
                            }
                        }
                    }
                } catch (Exception e) {
                    // Error in async
                }
            }, world);
            
        } catch (Exception e) {
            // Error handling
        }
    }
    
    private void scheduleSpeedReset(UUID playerId) {
        ScheduledFuture<?> existingTimer = activeSpeedTimers.remove(playerId);
        if (existingTimer != null) {
            existingTimer.cancel(false);
        }
        
        ScheduledFuture<?> timer = SchedulerManager.schedule(() -> {
            try {
                SpeedData speedData = activeSpeedData.remove(playerId);
                if (speedData == null) {
                    return;
                }
                
                Player player = speedData.player;
                World world = speedData.world;
                
                if (player == null || world == null) {
                    return;
                }
                
                world.execute(() -> {
                    try {
                        Ref<EntityStore> ref = player.getReference();
                        if (ref == null || !ref.isValid()) {
                            return;
                        }
                        
                        Store<EntityStore> store = ref.getStore();
                        if (store == null) {
                            return;
                        }
                        
                        MovementManager movementManager = store.getComponent(ref, MovementManager.getComponentType());
                        if (movementManager != null) {
                            movementManager.resetDefaultsAndUpdate(ref, store);
                        }
                    } catch (Exception e) {
                        // Error resetting
                    }
                });
                
            } catch (Exception e) {
                // Error
            } finally {
                activeSpeedTimers.remove(playerId);
            }
        }, SPEED_DURATION_SECONDS, TimeUnit.SECONDS);
        
        activeSpeedTimers.put(playerId, timer);
    }
    
    public static void cancelSpeedForPlayer(UUID playerId) {
        activeSpeedData.remove(playerId);
        ScheduledFuture<?> timer = activeSpeedTimers.remove(playerId);
        if (timer != null) {
            timer.cancel(false);
        }
    }
    
    public static boolean hasActiveSpeedBoost(UUID playerId) {
        return activeSpeedData.containsKey(playerId);
    }
    
    public static void refreshSpeedForPlayer(Player player, World world, Store<EntityStore> store, Ref<EntityStore> entityRef) {
        PlayerRef playerRef = store.getComponent(entityRef, PlayerRef.getComponentType());
        if (playerRef == null) return;
        UUID playerId = playerRef.getUuid();
        
        activeSpeedData.put(playerId, new SpeedData(player, world));
        
        ScheduledFuture<?> existingTimer = activeSpeedTimers.remove(playerId);
        if (existingTimer != null) {
            existingTimer.cancel(false);
        }
        
        ScheduledFuture<?> timer = SchedulerManager.schedule(() -> {
            try {
                SpeedData speedData = activeSpeedData.remove(playerId);
                if (speedData == null) return;
                
                world.execute(() -> {
                    try {
                        Ref<EntityStore> ref = player.getReference();
                        if (ref == null || !ref.isValid()) return;
                        
                        Store<EntityStore> st = ref.getStore();
                        if (st == null) return;
                        
                        MovementManager movementManager = st.getComponent(ref, MovementManager.getComponentType());
                        if (movementManager != null) {
                            movementManager.resetDefaultsAndUpdate(ref, st);
                        }
                    } catch (Exception e) {
                        // Error
                    }
                });
            } catch (Exception e) {
                // Error
            } finally {
                activeSpeedTimers.remove(playerId);
            }
        }, SPEED_DURATION_SECONDS, TimeUnit.SECONDS);
        
        activeSpeedTimers.put(playerId, timer);
    }
    
    @Override
    protected void simulateFirstRun(InteractionType interactionType, InteractionContext context,
                                     CooldownHandler cooldownHandler) {
    }
    
    @Override
    public boolean walk(com.hypixel.hytale.server.core.modules.interaction.interaction.config.data.Collector collector,
                        InteractionContext context) {
        return false;
    }
    
    @Override
    public boolean needsRemoteSync() {
        return true;
    }
}
