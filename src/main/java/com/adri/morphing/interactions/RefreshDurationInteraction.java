package com.adri.morphing.interactions;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.WaitForDataFrom;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.effect.ActiveEntityEffect;
import com.hypixel.hytale.server.core.entity.effect.EffectControllerComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

public class RefreshDurationInteraction extends SimpleInstantInteraction {
    
    private static final float REFRESH_DURATION = 60.0f;
    
    public static final BuilderCodec<RefreshDurationInteraction> CODEC = BuilderCodec.builder(
            RefreshDurationInteraction.class, 
            RefreshDurationInteraction::new,
            SimpleInstantInteraction.CODEC
        ).build();
    
    public RefreshDurationInteraction() {
        super();
    }
    
    public RefreshDurationInteraction(String id) {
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
            
            CompletableFuture.runAsync(() -> {
                try {
                    EffectControllerComponent effectController = store.getComponent(entityRef, EffectControllerComponent.getComponentType());
                    if (effectController == null) {
                        return;
                    }
                    
                    ActiveEntityEffect[] activeEffects = effectController.getAllActiveEntityEffects();
                    
                    if (activeEffects == null || activeEffects.length == 0) {
                        return;
                    }
                    
                    List<EntityEffect> effectsToReapply = new ArrayList<>();
                    List<Boolean> wasFlying = new ArrayList<>();
                    List<Boolean> wasSpeed = new ArrayList<>();
                    
                    for (ActiveEntityEffect active : activeEffects) {
                        int effectIndex = active.getEntityEffectIndex();
                        EntityEffect effect = EntityEffect.getAssetMap().getAsset(effectIndex);
                        
                        if (effect != null) {
                            effectsToReapply.add(effect);
                            String effectId = effect.getId();
                            boolean isFlying = effectId.contains("Dragon");
                            boolean isSpeed = effectId.contains("Wolf") || effectId.contains("Trork") || effectId.contains("Speed");
                            wasFlying.add(isFlying);
                            wasSpeed.add(isSpeed);
                        }
                    }
                    
                    boolean hasSpeedTimer = BoostSpeedInteraction.hasActiveSpeedBoost(playerRef.getUuid());
                    boolean hasFlightTimer = EnableFlyingInteraction.hasActiveFlight(playerRef.getUuid());
                    boolean hasJumpBoostTimer = JumpBoostInteraction.hasActiveJumpBoost(playerRef.getUuid());
                    boolean hasNightVisionTimer = NightVisionInteraction.hasActiveNightVision(playerRef.getUuid());
                    boolean hasLevitationTimer = LevitationInteraction.hasActiveLevitation(playerRef.getUuid());
                    boolean hasScaleTimer = ScaleModelInteraction.hasActiveScale(playerRef.getUuid());
                    boolean hasWaterSpeedTimer = WaterSpeedBoostInteraction.hasActiveWaterSpeedBoost(playerRef.getUuid());
                    
                    if (effectsToReapply.isEmpty()) {
                        return;
                    }
                    
                    effectController.clearEffects(entityRef, store);
                    
                    boolean anyFlying = false;
                    boolean anySpeed = false;
                    for (int i = 0; i < effectsToReapply.size(); i++) {
                        EntityEffect effect = effectsToReapply.get(i);
                        boolean success = effectController.addEffect(entityRef, effect, REFRESH_DURATION, null, store);
                        
                        if (success) {
                            if (wasFlying.get(i)) {
                                anyFlying = true;
                            }
                            if (wasSpeed.get(i)) {
                                anySpeed = true;
                            }
                        }
                    }
                    
                    if (anySpeed || hasSpeedTimer) {
                        BoostSpeedInteraction.refreshSpeedForPlayer(player, world, store, entityRef);
                    }
                    
                    if (anyFlying || hasFlightTimer) {
                        EnableFlyingInteraction.refreshFlightForPlayer(player, world, store, entityRef);
                    }
                    
                    // Refresh jump boost timer
                    if (hasJumpBoostTimer) {
                        JumpBoostInteraction.refreshJumpBoostForPlayer(player, world, store, entityRef);
                    }
                    
                    // Refresh night vision timer
                    if (hasNightVisionTimer) {
                        NightVisionInteraction.refreshNightVisionForPlayer(player, world, store, entityRef);
                    }
                    
                    // Refresh levitation timer
                    if (hasLevitationTimer) {
                        LevitationInteraction.refreshLevitationForPlayer(player, world, store, entityRef);
                    }
                    
                    // Refresh scale timer
                    if (hasScaleTimer) {
                        ScaleModelInteraction.refreshScaleForPlayer(player, world, store, entityRef);
                    }
                    
                    // Refresh water speed boost timer
                    if (hasWaterSpeedTimer) {
                        WaterSpeedBoostInteraction.refreshWaterSpeedForPlayer(player, world, store, entityRef);
                    }
                    
                } catch (Exception e) {
                    // Error
                }
            }, world);
            
        } catch (Exception e) {
            // Error handling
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
}
