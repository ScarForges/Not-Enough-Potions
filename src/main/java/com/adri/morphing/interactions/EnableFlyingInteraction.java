package com.adri.morphing.interactions;

import com.adri.morphing.util.SchedulerManager;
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

public class EnableFlyingInteraction extends SimpleInstantInteraction {
    
    private static final int FLIGHT_DURATION_SECONDS = 60;
    
    private static final Map<UUID, ScheduledFuture<?>> activeFlightTimers = new ConcurrentHashMap<>();
    private static final Map<UUID, FlightData> activeFlightData = new ConcurrentHashMap<>();
    
    private static class FlightData {
        final Player player;
        final World world;
        
        FlightData(Player player, World world) {
            this.player = player;
            this.world = world;
        }
    }
    
    public static final BuilderCodec<EnableFlyingInteraction> CODEC = BuilderCodec.builder(
            EnableFlyingInteraction.class, 
            EnableFlyingInteraction::new,
            SimpleInstantInteraction.CODEC
        ).build();
    
    public EnableFlyingInteraction() {
        super();
    }
    
    public EnableFlyingInteraction(String id) {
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
            
            CompletableFuture.runAsync(() -> {
                try {
                    MovementManager movementManager = store.getComponent(entityRef, MovementManager.getComponentType());
                    if (movementManager == null) {
                        return;
                    }
                    
                    MovementSettings settings = movementManager.getSettings();
                    if (settings == null) {
                        return;
                    }
                    
                    settings.canFly = true;
                    settings.horizontalFlySpeed = 12.0f;
                    settings.verticalFlySpeed = 8.0f;
                    
                    PacketHandler packetHandler = playerRef.getPacketHandler();
                    if (packetHandler != null) {
                        movementManager.update(packetHandler);
                        activeFlightData.put(playerId, new FlightData(player, world));
                        scheduleFlightDisable(playerId);
                    }
                } catch (Exception e) {
                    // Error in async
                }
            }, world);
            
        } catch (Exception e) {
            // Error handling
        }
    }
    
    private void scheduleFlightDisable(UUID playerId) {
        ScheduledFuture<?> existingTimer = activeFlightTimers.remove(playerId);
        if (existingTimer != null) {
            existingTimer.cancel(false);
        }
        
        ScheduledFuture<?> timer = SchedulerManager.schedule(() -> {
            try {
                FlightData flightData = activeFlightData.remove(playerId);
                if (flightData == null) {
                    return;
                }
                
                Player player = flightData.player;
                World world = flightData.world;
                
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
                        
                        PlayerRef playerRef = store.getComponent(ref, PlayerRef.getComponentType());
                        
                        MovementManager movementManager = store.getComponent(ref, MovementManager.getComponentType());
                        if (movementManager != null) {
                            movementManager.resetDefaultsAndUpdate(ref, store);
                        }
                        
                        if (playerRef != null) {
                            PacketHandler packetHandler = playerRef.getPacketHandler();
                            if (packetHandler != null) {
                                SavedMovementStates savedStates = new SavedMovementStates(false);
                                SetMovementStates packet = new SetMovementStates(savedStates);
                                packetHandler.write(packet);
                            }
                        }
                    } catch (Exception e) {
                        // Error on world thread
                    }
                });
                
            } catch (Exception e) {
                // Error disabling flight
            } finally {
                activeFlightTimers.remove(playerId);
            }
        }, FLIGHT_DURATION_SECONDS, TimeUnit.SECONDS);
        
        activeFlightTimers.put(playerId, timer);
    }
    
    public static void cancelFlightTimer(UUID playerId) {
        activeFlightData.remove(playerId);
        ScheduledFuture<?> timer = activeFlightTimers.remove(playerId);
        if (timer != null) {
            timer.cancel(false);
        }
    }
    
    public static void cancelFlightForPlayer(UUID playerId) {
        activeFlightData.remove(playerId);
        ScheduledFuture<?> timer = activeFlightTimers.remove(playerId);
        if (timer != null) {
            timer.cancel(false);
        }
    }
    
    public static boolean hasActiveFlight(UUID playerId) {
        return activeFlightData.containsKey(playerId);
    }
    
    public static void refreshFlightForPlayer(Player player, World world, Store<EntityStore> store, Ref<EntityStore> entityRef) {
        PlayerRef playerRef = store.getComponent(entityRef, PlayerRef.getComponentType());
        if (playerRef == null) return;
        UUID playerId = playerRef.getUuid();
        
        activeFlightData.put(playerId, new FlightData(player, world));
        
        ScheduledFuture<?> existingTimer = activeFlightTimers.remove(playerId);
        if (existingTimer != null) {
            existingTimer.cancel(false);
        }
        
        ScheduledFuture<?> timer = SchedulerManager.schedule(() -> {
            try {
                FlightData flightData = activeFlightData.remove(playerId);
                if (flightData == null) return;
                
                world.execute(() -> {
                    try {
                        Ref<EntityStore> ref = player.getReference();
                        if (ref == null || !ref.isValid()) return;
                        
                        Store<EntityStore> st = ref.getStore();
                        if (st == null) return;
                        
                        PlayerRef pRef = st.getComponent(ref, PlayerRef.getComponentType());
                        
                        MovementManager movementManager = st.getComponent(ref, MovementManager.getComponentType());
                        if (movementManager != null) {
                            movementManager.resetDefaultsAndUpdate(ref, st);
                        }
                        
                        if (pRef != null) {
                            PacketHandler packetHandler = pRef.getPacketHandler();
                            if (packetHandler != null) {
                                SavedMovementStates savedStates = new SavedMovementStates(false);
                                SetMovementStates packet = new SetMovementStates(savedStates);
                                packetHandler.write(packet);
                            }
                        }
                    } catch (Exception e) {
                        // Error
                    }
                });
            } catch (Exception e) {
                // Error
            } finally {
                activeFlightTimers.remove(playerId);
            }
        }, FLIGHT_DURATION_SECONDS, TimeUnit.SECONDS);
        
        activeFlightTimers.put(playerId, timer);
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
