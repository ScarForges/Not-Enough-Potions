package com.adri.morphing.interactions;

import com.adri.morphing.util.SchedulerManager;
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
import com.hypixel.hytale.server.core.entity.nameplate.Nameplate;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * Interaction that hides the player's nameplate (nametag) when invisibility effect is applied.
 * Saves the original nameplate text and restores it when the effect ends.
 */
public class HideNameplateInteraction extends SimpleInstantInteraction {
    
    public static final BuilderCodec<HideNameplateInteraction> CODEC = BuilderCodec.builder(
            HideNameplateInteraction.class, 
            HideNameplateInteraction::new,
            SimpleInstantInteraction.CODEC
        ).build();
    
    private static final int DEFAULT_DURATION_SECONDS = 60;
    
    private static final Map<UUID, ScheduledFuture<?>> activeTimers = new ConcurrentHashMap<>();
    private static final Map<UUID, NameplateData> activeData = new ConcurrentHashMap<>();
    
    private static class NameplateData {
        final World world;
        final Ref<EntityStore> ref;
        final Store<EntityStore> store;
        final String originalText;
        final boolean isPlayer;
        final UUID entityId;
        
        NameplateData(World world, Ref<EntityStore> ref, Store<EntityStore> store, String originalText, boolean isPlayer, UUID entityId) {
            this.world = world;
            this.ref = ref;
            this.store = store;
            this.originalText = originalText;
            this.isPlayer = isPlayer;
            this.entityId = entityId;
        }
    }
    
    public HideNameplateInteraction() {
        super();
    }
    
    public HideNameplateInteraction(String id) {
        super(id);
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
            
            World world = store.getExternalData().getWorld();
            if (world == null) {
                return;
            }
            
            // Determine entity ID - use PlayerRef UUID for players, generate for NPCs
            UUID entityId;
            boolean isPlayer;
            Player player = store.getComponent(entityRef, Player.getComponentType());
            if (player != null) {
                PlayerRef playerRef = store.getComponent(entityRef, PlayerRef.getComponentType());
                if (playerRef == null) return;
                entityId = playerRef.getUuid();
                isPlayer = true;
            } else {
                // NPC entity - generate a stable tracking ID
                entityId = UUID.nameUUIDFromBytes(("npc-nameplate-" + System.identityHashCode(entityRef)).getBytes());
                isPlayer = false;
            }
            
            // Cancel any existing timer for this entity
            cancelExistingTimer(entityId);
            
            final UUID finalEntityId = entityId;
            final boolean finalIsPlayer = isPlayer;
            
            // Execute the hide nameplate action through world.execute to avoid store processing issues
            world.execute(() -> {
                try {
                    if (entityRef.isValid()) {
                        hideNameplate(finalEntityId, world, entityRef, store, finalIsPlayer);
                    }
                } catch (Exception e) {
                    // Error silenciado
                }
            });
            
        } catch (Exception e) {
            // Error silenciado
        }
    }
    
    private void hideNameplate(UUID entityId, World world, 
                               Ref<EntityStore> ref, Store<EntityStore> store, boolean isPlayer) {
        try {
            String originalText = "";
            
            if (isPlayer) {
                // Get player name from PlayerRef
                PlayerRef playerRef = store.getComponent(ref, PlayerRef.getComponentType());
                if (playerRef != null) {
                    originalText = playerRef.getUsername();
                }
            }
            
            // Check if there's a Nameplate component and get its text
            Nameplate nameplateComp = store.getComponent(ref, Nameplate.getComponentType());
            if (nameplateComp != null) {
                String existing = nameplateComp.getText();
                if (existing != null && !existing.isEmpty()) {
                    originalText = existing;
                }
                // Set nameplate to empty string to hide it
                nameplateComp.setText("");
            } else {
                // Create a new nameplate component with empty text
                Nameplate newNameplate = new Nameplate("");
                store.putComponent(ref, Nameplate.getComponentType(), newNameplate);
            }
            
            // Save the data for restoration
            NameplateData data = new NameplateData(world, ref, store, originalText, isPlayer, entityId);
            activeData.put(entityId, data);
            
            // Schedule restoration after duration
            ScheduledFuture<?> future = SchedulerManager.schedule(() -> {
                restoreNameplate(entityId);
            }, DEFAULT_DURATION_SECONDS, TimeUnit.SECONDS);
            
            activeTimers.put(entityId, future);
            
        } catch (Exception e) {
            // Error silenciado para producción
        }
    }
    
    private static void restoreNameplate(UUID playerId) {
        NameplateData data = activeData.remove(playerId);
        activeTimers.remove(playerId);
        
        if (data == null) {
            return;
        }
        
        try {
            if (data.world != null && data.ref != null && data.ref.isValid()) {
                data.world.execute(() -> {
                    try {
                        Nameplate nameplateComp = data.store.getComponent(data.ref, Nameplate.getComponentType());
                        if (nameplateComp != null) {
                            nameplateComp.setText(data.originalText);
                        }
                    } catch (Exception e) {
                        // Error silenciado
                    }
                });
            }
        } catch (Exception e) {
            // Error silenciado
        }
    }
    
    private void cancelExistingTimer(UUID playerId) {
        ScheduledFuture<?> existingFuture = activeTimers.get(playerId);
        if (existingFuture != null && !existingFuture.isDone()) {
            existingFuture.cancel(false);
            // Restore immediately if there was an active timer
            restoreNameplate(playerId);
        }
    }
    
    /**
     * Static method to restore nameplate immediately (called from cleanse or other effects)
     */
    public static void restoreNameplateImmediately(UUID playerId) {
        ScheduledFuture<?> future = activeTimers.remove(playerId);
        if (future != null && !future.isDone()) {
            future.cancel(false);
        }
        
        NameplateData data = activeData.remove(playerId);
        if (data != null && data.world != null && data.ref != null && data.ref.isValid()) {
            data.world.execute(() -> {
                try {
                    Nameplate nameplateComp = data.store.getComponent(data.ref, Nameplate.getComponentType());
                    if (nameplateComp != null) {
                        nameplateComp.setText(data.originalText);
                    }
                } catch (Exception e) {
                    // Error silenciado
                }
            });
        }
    }
    
    /**
     * Check if a player currently has their nameplate hidden
     */
    public static boolean isNameplateHidden(UUID playerId) {
        return activeData.containsKey(playerId);
    }
}
