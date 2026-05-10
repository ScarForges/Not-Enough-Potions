package com.adri.morphing.interactions;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.MovementSettings;
import com.hypixel.hytale.protocol.SavedMovementStates;
import com.hypixel.hytale.protocol.WaitForDataFrom;
import com.hypixel.hytale.protocol.packets.player.SetMovementStates;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.movement.MovementManager;
import com.hypixel.hytale.server.core.entity.effect.ActiveEntityEffect;
import com.hypixel.hytale.server.core.entity.effect.EffectControllerComponent;
import com.hypixel.hytale.server.core.io.PacketHandler;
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

import java.util.UUID;

public class CleanseMorphInteraction extends SimpleInstantInteraction {
    
    public static final BuilderCodec<CleanseMorphInteraction> CODEC = BuilderCodec.builder(
            CleanseMorphInteraction.class, 
            CleanseMorphInteraction::new,
            SimpleInstantInteraction.CODEC
        ).build();
    
    public CleanseMorphInteraction() {
        super();
    }
    
    public CleanseMorphInteraction(String id) {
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
            
            // Execute synchronously on the world thread instead of async
            EffectControllerComponent effectController = store.getComponent(entityRef, EffectControllerComponent.getComponentType());
            
            boolean hasEffects = false;
            boolean hasFlightTimer = EnableFlyingInteraction.hasActiveFlight(playerId);
            boolean hasSpeedTimer = BoostSpeedInteraction.hasActiveSpeedBoost(playerId);
            boolean hasScaleTimer = ScaleModelInteraction.hasActiveScale(playerId);
            boolean hasNameplateHidden = HideNameplateInteraction.isNameplateHidden(playerId);
            boolean hasMapHidden = HideFromMapInteraction.isHiddenFromMap(playerId);
            boolean hasHealthBarHidden = HideHealthBarInteraction.isHealthBarHidden(playerId);
            boolean hasNightVision = NightVisionInteraction.hasActiveNightVision(playerId);
            boolean hasJumpBoost = JumpBoostInteraction.hasActiveJumpBoost(playerId);
            boolean hasLevitation = LevitationInteraction.hasActiveLevitation(playerId);
            boolean hasWaterSpeed = WaterSpeedBoostInteraction.hasActiveWaterSpeedBoost(playerId);
            
            if (effectController != null) {
                ActiveEntityEffect[] activeEffects = effectController.getAllActiveEntityEffects();
                hasEffects = (activeEffects != null && activeEffects.length > 0);
            }
            
            // Don't return early - always allow the interaction chain to continue
            // Just skip cleanup if there's nothing to clean
            
            if (effectController != null && hasEffects) {
                // Must defer BOTH clearEffects and resetToDefaultModel via world.execute()
                // because modifications to entity state fail silently during interaction processing
                final var finalEffectController = effectController;
                world.execute(() -> {
                    try {
                        if (entityRef.isValid()) {
                            finalEffectController.clearEffects(entityRef, store);
                            resetToDefaultModel(entityRef, store);
                        }
                    } catch (Exception e) {
                        // Error resetting model
                    }
                });
            }
            
            if (hasFlightTimer) {
                EnableFlyingInteraction.cancelFlightForPlayer(playerId);
                disableFlight(entityRef, store);
            }
            
            if (hasSpeedTimer) {
                BoostSpeedInteraction.cancelSpeedForPlayer(playerId);
                MovementManager movementManager = store.getComponent(entityRef, MovementManager.getComponentType());
                if (movementManager != null) {
                    movementManager.resetDefaultsAndUpdate(entityRef, store);
                }
            }
            
            // Reset scale if player has active scale effect
            // Must defer via world.execute() since store.putComponent fails during interaction processing
            if (hasScaleTimer) {
                ScaleModelInteraction.cancelScaleForPlayer(playerId);
                world.execute(() -> {
                    try {
                        if (entityRef.isValid()) {
                            resetToDefaultModel(entityRef, store);
                        }
                    } catch (Exception e) {
                        // Error resetting scale
                    }
                });
            }
            
            // Restore nameplate if hidden (invisibility effect)
            if (hasNameplateHidden) {
                HideNameplateInteraction.restoreNameplateImmediately(playerId);
            }
            
            // Restore map visibility if hidden (invisibility effect)
            if (hasMapHidden) {
                HideFromMapInteraction.restoreMapVisibilityImmediately(playerId);
            }
            
            // Restore health bar visibility if hidden (invisibility effect)
            if (hasHealthBarHidden) {
                HideHealthBarInteraction.restoreHealthBarVisibilityImmediately(playerId);
            }
            
            // Cancel night vision light effect
            if (hasNightVision) {
                NightVisionInteraction.cancelNightVisionForPlayer(playerId);
            }
            
            // Cancel jump boost effect and reset movement
            if (hasJumpBoost) {
                JumpBoostInteraction.cancelJumpBoostForPlayer(playerId);
                MovementManager movementManager = store.getComponent(entityRef, MovementManager.getComponentType());
                if (movementManager != null) {
                    movementManager.resetDefaultsAndUpdate(entityRef, store);
                }
            }
            
            // Cancel levitation effect
            if (hasLevitation) {
                LevitationInteraction.cancelLevitationForPlayer(playerId);
            }
            
            // Cancel water speed boost effect and reset movement
            if (hasWaterSpeed) {
                WaterSpeedBoostInteraction.cancelWaterSpeedForPlayer(playerId);
            }
                
        } catch (Exception e) {
            // Error silenciado para producción
        }
    }
    
    private void disableFlight(Ref<EntityStore> entityRef, Store<EntityStore> store) {
        try {
            MovementManager movementManager = store.getComponent(entityRef, MovementManager.getComponentType());
            if (movementManager == null) {
                return;
            }
            
            MovementSettings settings = movementManager.getSettings();
            if (settings == null) {
                return;
            }
            
            settings.canFly = false;
            settings.horizontalFlySpeed = 5.0f;
            settings.verticalFlySpeed = 5.0f;
            
            PlayerRef playerRef = store.getComponent(entityRef, PlayerRef.getComponentType());
            if (playerRef != null) {
                PacketHandler packetHandler = playerRef.getPacketHandler();
                if (packetHandler != null) {
                    movementManager.resetDefaultsAndUpdate(entityRef, store);
                    SetMovementStates packet = new SetMovementStates(new SavedMovementStates(false));
                    packetHandler.write(packet);
                }
            }
        } catch (Exception e) {
            // Error disabling flight
        }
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

    /**
     * Resetea el modelo del jugador usando su skin real con scale 1.0
     * Usa CosmeticsModule.createModel(PlayerSkin, scale) que es el mismo
     * enfoque que usa el comando /model reset
     */
    private void resetToDefaultModel(Ref<EntityStore> entityRef, Store<EntityStore> store) {
        try {
            // Obtener el PlayerSkinComponent del jugador para su skin real
            PlayerSkinComponent skinComponent = store.getComponent(entityRef, PlayerSkinComponent.getComponentType());
            
            if (skinComponent == null) {
                return;
            }
            
            // Obtener el skin real del jugador
            PlayerSkin playerSkin = skinComponent.getPlayerSkin();
            if (playerSkin == null) {
                return;
            }
            
            // Usar CosmeticsModule para crear el modelo con el skin real y scale 1.0
            CosmeticsModule cosmeticsModule = CosmeticsModule.get();
            Model defaultModel = cosmeticsModule.createModel(playerSkin, 1.0f);
            
            if (defaultModel != null) {
                store.putComponent(entityRef, ModelComponent.getComponentType(), new ModelComponent(defaultModel));
                // Marcar el skin como actualizado para sincronizar con el cliente
                skinComponent.setNetworkOutdated();
            }
        } catch (Exception e) {
            // Error silenciado
        }
    }
}
