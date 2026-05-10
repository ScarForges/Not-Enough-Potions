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
import com.hypixel.hytale.server.core.modules.entityui.UIComponentList;
import com.hypixel.hytale.server.core.modules.entity.tracker.EntityTrackerSystems;
import com.hypixel.hytale.protocol.UIComponentsUpdate;

import com.adri.morphing.util.SchedulerManager;

import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/**
 * Interaction that hides the player's health bar (and other entity UI components) from other players
 * when invisibility effect is applied.
 * Works by temporarily removing the UIComponentList and restoring it later.
 * Respects the INVISIBILITY_HIDE_HEALTH_BAR config setting.
 */
public class HideHealthBarInteraction extends SimpleInstantInteraction {
    
    public static final BuilderCodec<HideHealthBarInteraction> CODEC = BuilderCodec.builder(
            HideHealthBarInteraction.class, 
            HideHealthBarInteraction::new,
            SimpleInstantInteraction.CODEC
        ).build();
    
    private static final int DEFAULT_DURATION_SECONDS = 60;
    
    private static final Map<UUID, ScheduledFuture<?>> activeTimers = new ConcurrentHashMap<>();
    private static final Map<UUID, HealthBarData> activeData = new ConcurrentHashMap<>();
    
    private static class HealthBarData {
        final World world;
        final UUID entityId;
        final Ref<EntityStore> entityRef;  // Store ref for NPC restoration
        final String[] components;
        final int[] componentIds;
        final boolean isPlayer;
        
        HealthBarData(World world, UUID entityId, Ref<EntityStore> entityRef, String[] components, int[] componentIds, boolean isPlayer) {
            this.world = world;
            this.entityId = entityId;
            this.entityRef = entityRef;
            this.components = components;
            this.componentIds = componentIds;
            this.isPlayer = isPlayer;
        }
    }
    
    public HideHealthBarInteraction() {
        super();
    }
    
    public HideHealthBarInteraction(String id) {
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
        if (!MorphConfig.INVISIBILITY_HIDE_HEALTH_BAR) {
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
                // NPC entity - generate a stable tracking ID from the entity ref
                entityId = UUID.nameUUIDFromBytes(("npc-healthbar-" + System.identityHashCode(entityRef)).getBytes());
                isPlayer = false;
            }
            
            // Cancel any existing timer for this entity
            cancelExistingTimer(entityId);
            
            // Capture final variables for lambda
            final UUID finalEntityId = entityId;
            final boolean finalIsPlayer = isPlayer;
            
            // Execute the hide action through world.execute
            world.execute(() -> {
                try {
                    if (entityRef.isValid()) {
                        hideHealthBar(finalEntityId, world, entityRef, store, finalIsPlayer);
                    }
                } catch (Exception e) {
                    // Silently handle error
                }
            });
            
        } catch (Exception e) {
            // Error crítico silenciado para producción
        }
    }
    
    private void hideHealthBar(UUID entityId, World world, Ref<EntityStore> ref, Store<EntityStore> store, boolean isPlayer) {
        try {
            // Get the current UIComponentList
            UIComponentList uiComponentList = store.getComponent(ref, UIComponentList.getComponentType());
            
            if (uiComponentList == null) {
                return;
            }
            
            // Extract the values via reflection
            String[] components = null;
            int[] componentIds = null;
            
            try {
                Field componentsField = UIComponentList.class.getDeclaredField("components");
                componentsField.setAccessible(true);
                String[] comps = (String[]) componentsField.get(uiComponentList);
                components = comps != null ? comps.clone() : null;
                
                Field componentIdsField = UIComponentList.class.getDeclaredField("componentIds");
                componentIdsField.setAccessible(true);
                int[] ids = (int[]) componentIdsField.get(uiComponentList);
                componentIds = ids != null ? ids.clone() : null;
            } catch (Exception e) {
                // Silently handle reflection error
            }
            
            // Save the values for restoration
            HealthBarData data = new HealthBarData(world, entityId, ref, components, componentIds, isPlayer);
            activeData.put(entityId, data);
            
            // REMOVE the component completely to hide the health bar
            store.removeComponent(ref, UIComponentList.getComponentType());
            
            // Schedule restoration after duration
            ScheduledFuture<?> future = SchedulerManager.schedule(() -> {
                restoreHealthBarVisibility(entityId);
            }, DEFAULT_DURATION_SECONDS, TimeUnit.SECONDS);
            
            activeTimers.put(entityId, future);
            
        } catch (Exception e) {
            // Error silenciado para producción
        }
    }
    
    private static void restoreHealthBarVisibility(UUID entityId) {
        HealthBarData data = activeData.remove(entityId);
        activeTimers.remove(entityId);
        
        if (data == null) {
            return;
        }
        
        if (data.components == null && data.componentIds == null) {
            return;
        }
        
        try {
            if (data.world == null) {
                return;
            }
            
            data.world.execute(() -> {
                try {
                    Ref<EntityStore> entityRef;
                    Store<EntityStore> store;
                    
                    if (data.isPlayer) {
                        // Find the player fresh by UUID
                        PlayerRef playerRef = null;
                        for (PlayerRef pRef : data.world.getPlayerRefs()) {
                            if (pRef.getUuid().equals(data.entityId)) {
                                playerRef = pRef;
                                break;
                            }
                        }
                        if (playerRef == null) return;
                        entityRef = playerRef.getReference();
                    } else {
                        // NPC entity - use stored ref directly
                        entityRef = data.entityRef;
                    }
                    
                    if (entityRef == null || !entityRef.isValid()) {
                        return;
                    }
                    
                    store = entityRef.getStore();
                    if (store == null) {
                        return;
                    }
                    
                    // CREATE A NEW UIComponentList and set values via reflection
                    UIComponentList newUIComponentList = new UIComponentList();
                    
                    try {
                        if (data.components != null) {
                            Field componentsField = UIComponentList.class.getDeclaredField("components");
                            componentsField.setAccessible(true);
                            componentsField.set(newUIComponentList, data.components);
                        }
                        if (data.componentIds != null) {
                            Field componentIdsField = UIComponentList.class.getDeclaredField("componentIds");
                            componentIdsField.setAccessible(true);
                            componentIdsField.set(newUIComponentList, data.componentIds);
                        }
                    } catch (Exception e) {
                        // Silently handle reflection error
                    }
                    
                    // Put the NEW UIComponentList
                    store.putComponent(entityRef, UIComponentList.getComponentType(), newUIComponentList);
                    
                    // Force sync to clients by sending ComponentUpdate to all viewers
                    sendUIComponentUpdateToViewers(entityRef, store, data.componentIds);
                        
                } catch (Exception e) {
                    // Silently handle error
                }
            });
        } catch (Exception e) {
            // Silently handle error
        }
    }
    
    private void cancelExistingTimer(UUID entityId) {
        ScheduledFuture<?> existingFuture = activeTimers.get(entityId);
        if (existingFuture != null && !existingFuture.isDone()) {
            existingFuture.cancel(false);
            restoreHealthBarVisibility(entityId);
        }
    }
    
    /**
     * Static method to restore health bar visibility immediately
     */
    public static void restoreHealthBarVisibilityImmediately(UUID entityId) {
        ScheduledFuture<?> future = activeTimers.remove(entityId);
        if (future != null && !future.isDone()) {
            future.cancel(false);
        }
        
        HealthBarData data = activeData.remove(entityId);
        if (data == null || data.world == null || data.components == null) {
            return;
        }
        
        data.world.execute(() -> {
            try {
                Ref<EntityStore> entityRef;
                Store<EntityStore> store;
                
                if (data.isPlayer) {
                    // Find the player fresh by UUID
                    PlayerRef playerRef = null;
                    for (PlayerRef pRef : data.world.getPlayerRefs()) {
                        if (pRef.getUuid().equals(data.entityId)) {
                            playerRef = pRef;
                            break;
                        }
                    }
                    if (playerRef == null) return;
                    entityRef = playerRef.getReference();
                } else {
                    // NPC entity - use stored ref directly
                    entityRef = data.entityRef;
                }
                
                if (entityRef == null || !entityRef.isValid()) {
                    return;
                }
                
                store = entityRef.getStore();
                if (store == null) {
                    return;
                }
                
                // CREATE A NEW UIComponentList and set values via reflection
                UIComponentList newUIComponentList = new UIComponentList();
                
                Field componentsField = UIComponentList.class.getDeclaredField("components");
                componentsField.setAccessible(true);
                componentsField.set(newUIComponentList, data.components);
                
                Field componentIdsField = UIComponentList.class.getDeclaredField("componentIds");
                componentIdsField.setAccessible(true);
                componentIdsField.set(newUIComponentList, data.componentIds);
                
                store.putComponent(entityRef, UIComponentList.getComponentType(), newUIComponentList);
                
                // Force sync to clients by sending ComponentUpdate to all viewers
                sendUIComponentUpdateToViewers(entityRef, store, data.componentIds);
                    
            } catch (Exception e) {
                // Silently handle error
            }
        });
    }
    
    /**
     * Check if a player's health bar is currently hidden
     */
    public static boolean isHealthBarHidden(UUID entityId) {
        return activeData.containsKey(entityId);
    }
    
    /**
     * Send ComponentUpdate with UIComponents to all viewers of an entity.
     * This forces the client to update the UI components (health bar, etc.)
     */
    private static void sendUIComponentUpdateToViewers(Ref<EntityStore> entityRef, Store<EntityStore> store, int[] componentIds) {
        try {
            // Get the Visible component which tracks who can see this entity
            EntityTrackerSystems.Visible visible = store.getComponent(
                entityRef, EntityTrackerSystems.Visible.getComponentType());
            
            if (visible != null && visible.visibleTo != null) {
                // Create UIComponentsUpdate
                UIComponentsUpdate update = new UIComponentsUpdate(componentIds);
                
                for (var entry : visible.visibleTo.entrySet()) {
                    EntityTrackerSystems.EntityViewer viewer = entry.getValue();
                    if (viewer != null) {
                        viewer.queueUpdate(entityRef, update);
                    }
                }
            }
        } catch (Exception e) {
            // Silently handle error
        }
    }
}
