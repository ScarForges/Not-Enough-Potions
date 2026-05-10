package com.adri.morphing.interactions;

import com.adri.morphing.Main;
import com.adri.morphing.MorphConfig;
import com.adri.morphing.util.SchedulerManager;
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
import com.hypixel.hytale.server.core.asset.type.model.config.Model;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
import com.hypixel.hytale.server.core.modules.entity.player.PlayerSkinComponent;
import com.hypixel.hytale.server.core.cosmetics.CosmeticsModule;
import com.hypixel.hytale.protocol.PlayerSkin;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/**
 * Base class for scale interactions.
 * Uses CosmeticsModule.createModel(PlayerSkin, float) to properly scale the player model.
 * This is the same approach used by /model reset [scale] command.
 */
public abstract class ScaleModelInteraction extends SimpleInstantInteraction {
    
    protected static final int DEFAULT_DURATION_SECONDS = 60;
    
    private static final Map<UUID, ScheduledFuture<?>> activeScaleTimers = new ConcurrentHashMap<>();
    private static final Map<UUID, ScaleData> activeScaleData = new ConcurrentHashMap<>();
    
    protected static class ScaleData {
        final Player player;
        final World world;
        final Ref<EntityStore> ref;
        final Store<EntityStore> store;
        
        ScaleData(Player player, World world, Ref<EntityStore> ref, Store<EntityStore> store) {
            this.player = player;
            this.world = world;
            this.ref = ref;
            this.store = store;
        }
    }
    
    public ScaleModelInteraction() {
        super();
    }
    
    public ScaleModelInteraction(String id) {
        super(id);
    }
    
    /**
     * Override this method to define the scale factor.
     */
    protected abstract float getScale();
    
    /**
     * Override this method to define the duration in seconds.
     */
    protected int getDuration() {
        return DEFAULT_DURATION_SECONDS;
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
            float scale = getScale();
            int duration = getDuration();
            
            // Solo log en modo debug
            if (MorphConfig.DEBUG_MODE) {
                Main.getInstance().getLogger().at(Level.INFO).log(
                    "[ScaleModel] Applying scale " + scale + " for " + duration + "s to player: " + playerId);
            }
            
            // Cancelar timer anterior si existe
            cancelScaleForPlayer(playerId);
            
            // Guardar datos para el reset
            activeScaleData.put(playerId, new ScaleData(player, world, entityRef, store));
            
            // Usar world.execute() para diferir la modificación del store
            // Esto evita el error "Store is currently processing"
            world.execute(() -> {
                try {
                    if (entityRef.isValid()) {
                        applyScale(entityRef, store, scale);
                    }
                } catch (Exception e) {
                    // Error silenciado - el jugador pudo desconectarse
                }
            });
            
            // Programar reset después de la duración
            scheduleScaleReset(playerId, player, entityRef, store, world, duration);
            
            // NO enviamos mensaje al chat - solo aplicamos el efecto silenciosamente
            
        } catch (Exception e) {
            // Solo log en modo debug para errores críticos
            if (MorphConfig.DEBUG_MODE) {
                Main.getInstance().getLogger().at(Level.SEVERE).log("[ScaleModel] Error: " + e.getMessage());
            }
        }
    }
    
    /**
     * Aplica un scale al modelo del jugador usando CosmeticsModule.createModel
     * Este es el mismo enfoque que usa el comando /model reset [scale]
     */
    protected static void applyScale(Ref<EntityStore> ref, Store<EntityStore> store, float targetScale) {
        try {
            // Obtener el PlayerSkinComponent del jugador
            PlayerSkinComponent skinComponent = store.getComponent(ref, PlayerSkinComponent.getComponentType());
            
            if (skinComponent == null) {
                // Component no encontrado - silenciado
                return;
            }
            
            // Obtener el skin del jugador
            PlayerSkin playerSkin = skinComponent.getPlayerSkin();
            if (playerSkin == null) {
                // Skin null - silenciado
                return;
            }
            
            // Usar CosmeticsModule para crear el modelo con scale
            CosmeticsModule cosmeticsModule = CosmeticsModule.get();
            Model scaledModel = cosmeticsModule.createModel(playerSkin, targetScale);
            
            if (scaledModel != null) {
                // Aplicar el modelo escalado
                store.putComponent(ref, ModelComponent.getComponentType(), new ModelComponent(scaledModel));
                
                // Marcar el skin como actualizado para sincronizar con el cliente
                skinComponent.setNetworkOutdated();
                
                // Log solo en debug mode
                if (MorphConfig.DEBUG_MODE) {
                    Main.getInstance().getLogger().at(Level.INFO).log(
                        "[ScaleModel] Applied scale " + targetScale + " to player model");
                }
            }
            // No log si falla - silenciado
        } catch (Exception e) {
            // Error silenciado para producción
            if (MorphConfig.DEBUG_MODE) {
                Main.getInstance().getLogger().at(Level.SEVERE).log("[ScaleModel] Error applying scale: " + e.getMessage());
            }
        }
    }
    
    private void scheduleScaleReset(UUID playerId, Player player, Ref<EntityStore> ref, 
                                     Store<EntityStore> store, World world, int durationSeconds) {
        ScheduledFuture<?> timer = SchedulerManager.schedule(() -> {
            try {
                if (ref.isValid()) {
                    world.execute(() -> {
                        try {
                            // Resetear al scale 1.0 (tamaño normal)
                            applyScale(ref, store, 1.0f);
                            // Log solo en debug mode
                        } catch (Exception e) {
                            // Player may have disconnected
                        }
                    });
                }
            } catch (Exception e) {
                // Player disconnected
            } finally {
                activeScaleTimers.remove(playerId);
                activeScaleData.remove(playerId);
            }
        }, durationSeconds, TimeUnit.SECONDS);
        
        activeScaleTimers.put(playerId, timer);
    }
    
    /**
     * Cancela el timer de scale para un jugador específico.
     */
    public static void cancelScaleForPlayer(UUID playerId) {
        ScheduledFuture<?> timer = activeScaleTimers.remove(playerId);
        if (timer != null) {
            timer.cancel(false);
        }
        activeScaleData.remove(playerId);
    }
    
    /**
     * Verifica si un jugador tiene un efecto de scale activo.
     */
    public static boolean hasActiveScale(UUID playerId) {
        return activeScaleTimers.containsKey(playerId);
    }
    
    /**
     * Refreshes the scale timer for a player (restarts duration without re-applying the scale).
     */
    public static void refreshScaleForPlayer(Player player, World world, Store<EntityStore> store, Ref<EntityStore> entityRef) {
        PlayerRef playerRef = store.getComponent(entityRef, PlayerRef.getComponentType());
        if (playerRef == null) return;
        UUID playerId = playerRef.getUuid();
        if (!activeScaleTimers.containsKey(playerId)) return;
        
        // Cancel old timer
        ScheduledFuture<?> old = activeScaleTimers.remove(playerId);
        if (old != null) old.cancel(false);
        
        // Update stored data
        activeScaleData.put(playerId, new ScaleData(player, world, entityRef, store));
        
        // Schedule new timer with default duration
        ScheduledFuture<?> newTimer = SchedulerManager.schedule(() -> {
            try {
                if (entityRef.isValid()) {
                    world.execute(() -> {
                        try {
                            applyScale(entityRef, store, 1.0f);
                        } catch (Exception e) {
                            // Player may have disconnected
                        }
                    });
                }
            } catch (Exception e) {
                // Player disconnected
            } finally {
                activeScaleTimers.remove(playerId);
                activeScaleData.remove(playerId);
            }
        }, DEFAULT_DURATION_SECONDS, TimeUnit.SECONDS);
        activeScaleTimers.put(playerId, newTimer);
    }
    
    /**
     * Resetea el scale de un jugador inmediatamente (usado por CleanseMorph).
     */
    public static void resetScaleForPlayer(UUID playerId) {
        ScaleData data = activeScaleData.get(playerId);
        if (data != null && data.ref.isValid()) {
            try {
                applyScale(data.ref, data.store, 1.0f);
            } catch (Exception e) {
                // Error resetting scale
            }
        }
        cancelScaleForPlayer(playerId);
    }
    
    /**
     * Llamar cuando un jugador se desconecta para limpiar recursos.
     */
    public static void onPlayerDisconnect(UUID playerId) {
        cancelScaleForPlayer(playerId);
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
