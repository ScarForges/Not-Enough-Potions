package com.adri.morphing.interactions;

import com.adri.morphing.Main;
import com.adri.morphing.MorphConfig;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.WaitForDataFrom;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.universe.world.WorldMapTracker;

import com.adri.morphing.util.SchedulerManager;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/**
 * Interaction that hides the player from other players' maps when invisibility effect is applied.
 * Uses WorldMapTracker's player map filter to hide the invisible player from all other players' maps.
 * Respects the INVISIBILITY_HIDE_FROM_MAP config setting.
 */
public class HideFromMapInteraction extends SimpleInstantInteraction {
    
    public static final BuilderCodec<HideFromMapInteraction> CODEC = BuilderCodec.builder(
            HideFromMapInteraction.class, 
            HideFromMapInteraction::new,
            SimpleInstantInteraction.CODEC
        ).build();
    
    private static final int DEFAULT_DURATION_SECONDS = 60;
    
    private static final Map<UUID, ScheduledFuture<?>> activeTimers = new ConcurrentHashMap<>();
    private static final Map<UUID, MapVisibilityData> activeData = new ConcurrentHashMap<>();
    
    // Set of players currently invisible (hidden from map)
    private static final Set<UUID> invisiblePlayers = ConcurrentHashMap.newKeySet();
    
    private static class MapVisibilityData {
        final Player player;
        final World world;
        final Ref<EntityStore> ref;
        final Store<EntityStore> store;
        
        MapVisibilityData(Player player, World world, Ref<EntityStore> ref, Store<EntityStore> store) {
            this.player = player;
            this.world = world;
            this.ref = ref;
            this.store = store;
        }
    }
    
    public HideFromMapInteraction() {
        super();
    }
    
    public HideFromMapInteraction(String id) {
        super(id);
    }
    
    @Override
    public WaitForDataFrom getWaitForDataFrom() {
        return WaitForDataFrom.Server;
    }
    
    @Override
    protected void firstRun(InteractionType interactionType, InteractionContext context, 
                            CooldownHandler cooldownHandler) {
        // Check if this feature is enabled in config
        if (!MorphConfig.INVISIBILITY_HIDE_FROM_MAP) {
            return;
        }
        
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
            
            // Cancel any existing timer for this player
            cancelExistingTimer(playerId);
            
            // Add player to invisible set
            invisiblePlayers.add(playerId);
            
            // Update all other players' map filters to exclude this player
            world.execute(() -> {
                try {
                    updateAllPlayersMapFilters(world);
                    
                    // Save the data for restoration
                    MapVisibilityData data = new MapVisibilityData(player, world, entityRef, store);
                    activeData.put(playerId, data);
                    
                } catch (Exception e) {
                    // Silently handle error
                }
            });
            
            // Schedule restoration after duration
            ScheduledFuture<?> future = SchedulerManager.schedule(() -> {
                restoreMapVisibility(playerId);
            }, DEFAULT_DURATION_SECONDS, TimeUnit.SECONDS);
            
            activeTimers.put(playerId, future);
            
        } catch (Exception e) {
            // Error crítico silenciado para producción
        }
    }
    
    /**
     * Updates the map filter for all players in the world to exclude invisible players
     * Does NOT modify the tracker of invisible players themselves - they should see everyone normally
     * When no players are invisible, removes the filter entirely to avoid unnecessary overhead
     */
    private static void updateAllPlayersMapFilters(World world) {
        // If no one is invisible, clear all filters
        boolean anyInvisible = !invisiblePlayers.isEmpty();
        
        // Get all player refs in the world and update their WorldMapTracker filters
        world.getPlayerRefs().forEach(playerRef -> {
            try {
                UUID thisPlayerUuid = playerRef.getUuid();
                
                // Skip invisible players - they should still see everyone on their map
                if (invisiblePlayers.contains(thisPlayerUuid)) {
                    return;
                }
                
                // Get the Player component from the PlayerRef using the proper non-deprecated method
                Ref<EntityStore> entityRef = playerRef.getReference();
                if (entityRef == null || !entityRef.isValid()) {
                    return;
                }
                
                Store<EntityStore> store = entityRef.getStore();
                if (store == null) {
                    return;
                }
                
                Player otherPlayer = store.getComponent(entityRef, Player.getComponentType());
                if (otherPlayer == null) {
                    return;
                }
                
                WorldMapTracker tracker = otherPlayer.getWorldMapTracker();
                if (tracker != null) {
                    if (anyInvisible) {
                        // Set a filter that excludes all invisible players
                        tracker.setPlayerMapFilter(pRef -> {
                            UUID uuid = pRef.getUuid();
                            // Show player on map only if they are NOT in the invisible set
                            return !invisiblePlayers.contains(uuid);
                        });
                    } else {
                        // No invisible players - remove the filter entirely
                        tracker.setPlayerMapFilter(null);
                    }
                }
            } catch (Exception e) {
                // Silently handle error
            }
        });
    }
    
    private static void restoreMapVisibility(UUID playerId) {
        MapVisibilityData data = activeData.remove(playerId);
        activeTimers.remove(playerId);
        
        // Remove from invisible set
        invisiblePlayers.remove(playerId);
        
        if (data == null) {
            return;
        }
        
        try {
            if (data.world != null) {
                data.world.execute(() -> {
                    try {
                        // Update all players' map filters
                        updateAllPlayersMapFilters(data.world);
                    } catch (Exception e) {
                        // Silently handle error
                    }
                });
            }
        } catch (Exception e) {
            // Silently handle error
        }
    }
    
    private void cancelExistingTimer(UUID playerId) {
        ScheduledFuture<?> existingFuture = activeTimers.get(playerId);
        if (existingFuture != null && !existingFuture.isDone()) {
            existingFuture.cancel(false);
            restoreMapVisibility(playerId);
        }
    }
    
    /**
     * Static method to restore map visibility immediately
     */
    public static void restoreMapVisibilityImmediately(UUID playerId) {
        ScheduledFuture<?> future = activeTimers.remove(playerId);
        if (future != null && !future.isDone()) {
            future.cancel(false);
        }
        
        MapVisibilityData data = activeData.remove(playerId);
        invisiblePlayers.remove(playerId);
        
        if (data != null && data.world != null) {
            data.world.execute(() -> {
                try {
                    updateAllPlayersMapFilters(data.world);
                } catch (Exception e) {
                    // Silently handle error
                }
            });
        }
    }
    
    /**
     * Check if a player is currently hidden from the map
     */
    public static boolean isHiddenFromMap(UUID playerId) {
        return invisiblePlayers.contains(playerId);
    }
}
