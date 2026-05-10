package com.adri.morphing.interactions;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.MovementSettings;
import com.hypixel.hytale.protocol.WaitForDataFrom;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.movement.MovementManager;
import com.hypixel.hytale.server.core.io.PacketHandler;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.ChunkColumn;
import com.hypixel.hytale.server.core.universe.world.chunk.WorldChunk;
import com.hypixel.hytale.server.core.universe.world.chunk.section.FluidSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.math.vector.Vector3d;

import com.adri.morphing.util.SchedulerManager;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * WaterSpeedBoostInteraction - Increases player movement speed ONLY while in water.
 * 
 * This interaction checks every second if the player is in water:
 * - If in water: applies speed boost (baseSpeed, swimJumpForce)
 * - If not in water: resets to normal speed
 * 
 * Duration matches Greater Water Breathing (20 minutes = 1200 seconds).
 */
@SuppressWarnings("deprecation")
public class WaterSpeedBoostInteraction extends SimpleInstantInteraction {
    
    private static final int WATER_SPEED_DURATION_SECONDS = 1200; // 20 minutes
    private static final int CHECK_INTERVAL_MS = 500; // Check every 500ms
    
    // Boosted values (when in water)
    private static final float BOOSTED_BASE_SPEED = 7.5f;
    private static final float BOOSTED_SWIM_JUMP_FORCE = 20.0f;
    private static final float BOOSTED_DRAG = 0.3f;
    
    // Normal values (when not in water)
    private static final float NORMAL_BASE_SPEED = 4.3f;
    private static final float NORMAL_SWIM_JUMP_FORCE = 6.0f;
    private static final float NORMAL_DRAG = 0.8f;
    
    private static final Map<UUID, ScheduledFuture<?>> effectEndTimers = new ConcurrentHashMap<>();
    private static final Map<UUID, ScheduledFuture<?>> waterCheckTimers = new ConcurrentHashMap<>();
    private static final Map<UUID, WaterSpeedData> activeWaterSpeedData = new ConcurrentHashMap<>();
    private static final Map<UUID, Boolean> currentlyBoosted = new ConcurrentHashMap<>();
    
    private static class WaterSpeedData {
        final Player player;
        final World world;
        final Ref<EntityStore> entityRef;
        final Store<EntityStore> store;
        final PlayerRef playerRef;
        
        WaterSpeedData(Player player, World world, Ref<EntityStore> entityRef, 
                       Store<EntityStore> store, PlayerRef playerRef) {
            this.player = player;
            this.world = world;
            this.entityRef = entityRef;
            this.store = store;
            this.playerRef = playerRef;
        }
    }
    
    public static final BuilderCodec<WaterSpeedBoostInteraction> CODEC = BuilderCodec.builder(
            WaterSpeedBoostInteraction.class, 
            WaterSpeedBoostInteraction::new,
            SimpleInstantInteraction.CODEC
        ).build();
    
    public WaterSpeedBoostInteraction() {
        super();
    }
    
    @Override
    public WaitForDataFrom getWaitForDataFrom() {
        return WaitForDataFrom.Server;
    }
    
    @SuppressWarnings("deprecation")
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
            
            // Cancel any existing effect
            cancelWaterSpeedForPlayer(playerId);
            
            // Store player data
            activeWaterSpeedData.put(playerId, new WaterSpeedData(player, world, entityRef, store, playerRef));
            currentlyBoosted.put(playerId, false);
            
            // Start periodic water check
            startWaterCheck(playerId);
            
            // Schedule effect end
            scheduleEffectEnd(playerId);
            
        } catch (Exception e) {
            // Error handling
        }
    }
    
    @SuppressWarnings("deprecation")
    private void startWaterCheck(UUID playerId) {
        ScheduledFuture<?> checkTimer = SchedulerManager.scheduleAtFixedRate(() -> {
            try {
                WaterSpeedData data = activeWaterSpeedData.get(playerId);
                if (data == null) {
                    cancelWaterCheck(playerId);
                    return;
                }
                
                data.world.execute(() -> {
                    try {
                        if (data.entityRef == null || !data.entityRef.isValid()) {
                            cancelWaterSpeedForPlayer(playerId);
                            return;
                        }
                        
                        boolean inWater = isEntityInWater(data.world, data.store, data.entityRef);
                        boolean wasBoosted = currentlyBoosted.getOrDefault(playerId, false);
                        
                        // Only update if state changed
                        if (inWater != wasBoosted) {
                            MovementManager movementManager = data.store.getComponent(
                                data.entityRef, MovementManager.getComponentType());
                            
                            if (movementManager != null) {
                                MovementSettings settings = movementManager.getSettings();
                                if (settings != null) {
                                    if (inWater) {
                                        // Apply water speed boost
                                        settings.baseSpeed = BOOSTED_BASE_SPEED;
                                        settings.swimJumpForce = BOOSTED_SWIM_JUMP_FORCE;
                                        settings.dragCoefficient = BOOSTED_DRAG;
                                    } else {
                                        // Reset to normal
                                        settings.baseSpeed = NORMAL_BASE_SPEED;
                                        settings.swimJumpForce = NORMAL_SWIM_JUMP_FORCE;
                                        settings.dragCoefficient = NORMAL_DRAG;
                                    }
                                    
                                    PacketHandler packetHandler = data.playerRef.getPacketHandler();
                                    if (packetHandler != null) {
                                        movementManager.update(packetHandler);
                                    }
                                    currentlyBoosted.put(playerId, inWater);
                                }
                            }
                        }
                    } catch (Exception e) {
                        // Error in water check
                    }
                });
            } catch (Exception e) {
                cancelWaterCheck(playerId);
            }
        }, 0, CHECK_INTERVAL_MS, TimeUnit.MILLISECONDS);
        
        waterCheckTimers.put(playerId, checkTimer);
    }
    
    @SuppressWarnings("deprecation")
    private static boolean isEntityInWater(World world, Store<EntityStore> store, Ref<EntityStore> entityRef) {
        try {
            TransformComponent transform = store.getComponent(entityRef, TransformComponent.getComponentType());
            if (transform == null) {
                return false;
            }
            
            Vector3d position = transform.getPosition();
            int blockX = (int) Math.floor(position.x);
            int blockY = (int) Math.floor(position.y);
            int blockZ = (int) Math.floor(position.z);
            
            // Check at feet level and head level
            return isFluidAtPosition(world, blockX, blockY, blockZ) || 
                   isFluidAtPosition(world, blockX, blockY + 1, blockZ);
        } catch (Exception e) {
            return false;
        }
    }
    
    private static boolean isFluidAtPosition(World world, int blockX, int blockY, int blockZ) {
        try {
            if (blockY < 0 || blockY >= 320) {
                return false;
            }
            
            // Get the chunk at this position
            WorldChunk chunk = world.getChunkIfInMemory(ChunkUtil.indexChunkFromBlock(blockX, blockZ));
            if (chunk == null || chunk.getReference() == null || !chunk.getReference().isValid()) {
                return false;
            }
            
            // Get the chunk store
            Store<ChunkStore> chunkStore = world.getChunkStore().getStore();
            
            // Get the chunk column
            ChunkColumn column = chunkStore.getComponent(chunk.getReference(), ChunkColumn.getComponentType());
            if (column == null) {
                return false;
            }
            
            // Get the section for this Y coordinate
            int sectionY = ChunkUtil.chunkCoordinate(blockY);
            Ref<ChunkStore> section = column.getSection(sectionY);
            if (section == null) {
                return false;
            }
            
            // Get the fluid section
            FluidSection fluidSection = chunkStore.getComponent(section, FluidSection.getComponentType());
            if (fluidSection == null) {
                return false;
            }
            
            // Get the fluid ID at this position (0 = no fluid, >0 = fluid present)
            int fluidId = fluidSection.getFluidId(blockX, blockY, blockZ);
            return fluidId > 0;
            
        } catch (Exception e) {
            return false;
        }
    }
    
    private void scheduleEffectEnd(UUID playerId) {
        ScheduledFuture<?> endTimer = SchedulerManager.schedule(() -> {
            cancelWaterSpeedForPlayer(playerId);
        }, WATER_SPEED_DURATION_SECONDS, TimeUnit.SECONDS);
        
        effectEndTimers.put(playerId, endTimer);
    }
    
    private static void cancelWaterCheck(UUID playerId) {
        ScheduledFuture<?> timer = waterCheckTimers.remove(playerId);
        if (timer != null) {
            timer.cancel(false);
        }
    }
    
    @SuppressWarnings("deprecation")
    public static void cancelWaterSpeedForPlayer(UUID playerId) {
        // Cancel water check timer
        cancelWaterCheck(playerId);
        
        // Cancel effect end timer
        ScheduledFuture<?> endTimer = effectEndTimers.remove(playerId);
        if (endTimer != null) {
            endTimer.cancel(false);
        }
        
        // Reset speed if was boosted
        WaterSpeedData data = activeWaterSpeedData.remove(playerId);
        currentlyBoosted.remove(playerId);
        
        if (data != null && data.world != null && data.entityRef != null) {
            data.world.execute(() -> {
                try {
                    if (data.entityRef.isValid()) {
                        MovementManager movementManager = data.store.getComponent(
                            data.entityRef, MovementManager.getComponentType());
                        if (movementManager != null) {
                            movementManager.resetDefaultsAndUpdate(data.entityRef, data.store);
                        }
                    }
                } catch (Exception e) {
                    // Error resetting
                }
            });
        }
    }
    
    public static boolean hasActiveWaterSpeedBoost(UUID playerId) {
        return activeWaterSpeedData.containsKey(playerId);
    }
    
    /**
     * Refreshes the water speed boost timer for a player (restarts duration without interrupting the water check).
     */
    public static void refreshWaterSpeedForPlayer(Player player, World world, Store<EntityStore> store, Ref<EntityStore> entityRef) {
        PlayerRef playerRef = store.getComponent(entityRef, PlayerRef.getComponentType());
        if (playerRef == null) return;
        UUID playerId = playerRef.getUuid();
        if (!activeWaterSpeedData.containsKey(playerId)) return;
        
        // Cancel old end timer only (keep water check running)
        ScheduledFuture<?> oldEnd = effectEndTimers.remove(playerId);
        if (oldEnd != null) oldEnd.cancel(false);
        
        // Schedule new end timer with full duration
        ScheduledFuture<?> newEnd = SchedulerManager.schedule(() -> {
            cancelWaterSpeedForPlayer(playerId);
        }, WATER_SPEED_DURATION_SECONDS, TimeUnit.SECONDS);
        effectEndTimers.put(playerId, newEnd);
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
