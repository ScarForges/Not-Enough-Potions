package com.adri.morphing.interactions;

import com.adri.morphing.MorphConfig;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.math.vector.Vector3d;
import com.hypixel.hytale.math.vector.Vector3f;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.WaitForDataFrom;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.effect.EffectControllerComponent;
import com.hypixel.hytale.server.core.modules.entity.teleport.Teleport;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.math.vector.Transform;

import com.adri.morphing.util.SchedulerManager;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

public class TeleportHomeInteraction extends SimpleInstantInteraction {
    
    public static final BuilderCodec<TeleportHomeInteraction> CODEC = BuilderCodec.builder(
            TeleportHomeInteraction.class, 
            TeleportHomeInteraction::new,
            SimpleInstantInteraction.CODEC
        ).build();
    
    public TeleportHomeInteraction() {
        super();
    }
    
    public TeleportHomeInteraction(String id) {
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
            
            EntityStore entityStore = store.getExternalData();
            World world = entityStore.getWorld();
            
            if (world == null) {
                return;
            }
            
            applyDepartureEffect(entityRef, store, world);
            
            final Ref<EntityStore> finalEntityRef = entityRef;
            final Store<EntityStore> finalStore = store;
            final World finalWorld = world;
            
            // Get respawn position asynchronously to avoid blocking
            CompletableFuture<Transform> transformFuture = Player.getRespawnPosition(entityRef, world.getName(), store);
            
            if (transformFuture != null) {
                transformFuture.thenAcceptAsync(transform -> {
                    Vector3d spawnPos;
                    if (transform != null && transform.getPosition() != null) {
                        spawnPos = transform.getPosition();
                        // Debug logging removido - usar MorphConfig.DEBUG_MODE si necesitas debug
                    } else {
                        // Fallback: use world spawn position
                        spawnPos = new Vector3d(0, 100, 0);
                        // Debug logging removido
                    }
                    
                    final Vector3d finalSpawnPos = spawnPos;
                    
                    SchedulerManager.schedule(() -> {
                        try {
                            finalWorld.execute(() -> {
                                try {
                                    Teleport teleport = new Teleport(finalWorld, finalSpawnPos, new Vector3f(0, 0, 0));
                                    finalStore.addComponent(finalEntityRef, Teleport.getComponentType(), teleport);
                                } catch (Exception e) {
                                    // Error silenciado - el jugador pudo haberse desconectado
                                }
                            });
                            
                            SchedulerManager.schedule(() -> {
                                try {
                                    applyArrivalEffect(finalEntityRef, finalStore, finalWorld);
                                } catch (Exception e) {
                                    // Error applying arrival effect
                                }
                            }, 500, TimeUnit.MILLISECONDS);
                            
                        } catch (Exception e) {
                            // Error silenciado - el jugador pudo haberse desconectado
                        }
                    }, 500, TimeUnit.MILLISECONDS);
                }).exceptionally(ex -> {
                    // Teleport to default on error
                    Vector3d defaultSpawn = new Vector3d(0, 100, 0);
                    SchedulerManager.schedule(() -> {
                        finalWorld.execute(() -> {
                            Teleport teleport = new Teleport(finalWorld, defaultSpawn, new Vector3f(0, 0, 0));
                            finalStore.addComponent(finalEntityRef, Teleport.getComponentType(), teleport);
                        });
                    }, 500, TimeUnit.MILLISECONDS);
                    return null;
                });
            } else {
                // transformFuture null - usar spawn por defecto
                Vector3d defaultSpawn = new Vector3d(0, 100, 0);
                SchedulerManager.schedule(() -> {
                    finalWorld.execute(() -> {
                        Teleport teleport = new Teleport(finalWorld, defaultSpawn, new Vector3f(0, 0, 0));
                        finalStore.addComponent(finalEntityRef, Teleport.getComponentType(), teleport);
                    });
                }, 700, TimeUnit.MILLISECONDS);
            }
            
        } catch (Exception e) {
            // Error general silenciado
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
    
    private void applyDepartureEffect(Ref<EntityStore> entityRef, Store<EntityStore> store, World world) {
        try {
            world.execute(() -> {
                try {
                    EffectControllerComponent effectController = store.getComponent(entityRef, EffectControllerComponent.getComponentType());
                    if (effectController == null) {
                        return;
                    }
                    
                    EntityEffect departureEffect = EntityEffect.getAssetMap().getAsset("Teleport_Departure");
                    if (departureEffect != null) {
                        effectController.addEffect(entityRef, departureEffect, 1.0f, null, store);
                    }
                } catch (Exception e) {
                    // Error applying departure effect
                }
            });
        } catch (Exception e) {
            // Error scheduling departure effect
        }
    }
    
    private void applyArrivalEffect(Ref<EntityStore> entityRef, Store<EntityStore> store, World world) {
        if (entityRef == null || !entityRef.isValid()) {
            return;
        }
        
        try {
            world.execute(() -> {
                try {
                    EffectControllerComponent effectController = store.getComponent(entityRef, EffectControllerComponent.getComponentType());
                    if (effectController == null) {
                        return;
                    }
                    
                    EntityEffect arrivalEffect = EntityEffect.getAssetMap().getAsset("Teleport_Arrival");
                    if (arrivalEffect != null) {
                        effectController.addEffect(entityRef, arrivalEffect, 1.0f, null, store);
                    }
                } catch (Exception e) {
                    // Error in world.execute
                }
            });
        } catch (Exception e) {
            // Error scheduling arrival effect
        }
    }
}
