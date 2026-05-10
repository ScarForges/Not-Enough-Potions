package com.adri.morphing;

import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.MovementSettings;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.CommandSender;
import com.hypixel.hytale.server.core.command.system.arguments.system.RequiredArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractAsyncCommand;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.movement.MovementManager;
import com.hypixel.hytale.server.core.entity.effect.EffectControllerComponent;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.hypixel.hytale.server.core.io.PacketHandler;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.asset.type.model.config.Model;
import com.hypixel.hytale.server.core.asset.type.model.config.ModelAsset;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
import com.hypixel.hytale.server.core.modules.entity.player.PlayerSkinComponent;
import com.hypixel.hytale.server.core.cosmetics.CosmeticsModule;
import com.hypixel.hytale.protocol.PlayerSkin;
import org.checkerframework.checker.nullness.compatqual.NonNullDecl;

import java.awt.Color;
import com.adri.morphing.util.SchedulerManager;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

public class MorphCommand extends AbstractAsyncCommand {

    private static final Map<String, String> MORPHS = new HashMap<>();
    private static final Set<String> FLYING_EFFECTS = new HashSet<>();

    private static final Map<UUID, ScheduledFuture<?>> activeFlightTimers = new ConcurrentHashMap<>();

    static {
        MORPHS.put("pigeon", "Potion_Morph_Pigeon");
        MORPHS.put("trork", "Potion_Morph_Trork");
        MORPHS.put("wolf", "Potion_Morph_Wolf");
        MORPHS.put("zombie", "Potion_Morph_Zombie");
        MORPHS.put("skeleton", "Potion_Morph_Skeleton");
        MORPHS.put("goblin", "Potion_Morph_Goblin");
        MORPHS.put("bear", "Potion_Morph_Bear");
        MORPHS.put("dragon_fire", "Potion_Morph_Dragon_Fire");
        MORPHS.put("dragon_frost", "Potion_Morph_Dragon_Frost");
        MORPHS.put("dragon_void", "Potion_Morph_Dragon_Void");
        MORPHS.put("normal", "none");

        FLYING_EFFECTS.add("Potion_Morph_Pigeon");
        FLYING_EFFECTS.add("Potion_Morph_Dragon_Fire");
        FLYING_EFFECTS.add("Potion_Morph_Dragon_Frost");
        FLYING_EFFECTS.add("Potion_Morph_Dragon_Void");
    }

    private final RequiredArg<String> creature;

    public MorphCommand() {
        super("nep", "Not Enough Potions - Transform into different creatures!");
        this.setPermissionGroup(GameMode.Adventure);
        this.creature = this.withRequiredArg("creature", "Name of the creature", ArgTypes.STRING);
    }

    @NonNullDecl
    @Override
    protected CompletableFuture<Void> executeAsync(CommandContext commandContext) {
        CommandSender sender = commandContext.sender();

        if (sender instanceof Player player) {
            if (MorphConfig.REQUIRE_OP && !sender.hasPermission("morph.use")) {
                sender.sendMessage(Message.raw("You do not have permission to use this command!").color(Color.RED));
                return CompletableFuture.completedFuture(null);
            }

            Ref<EntityStore> ref = player.getReference();
            if (ref != null && ref.isValid()) {
                Store<EntityStore> store = ref.getStore();
                World world = store.getExternalData().getWorld();

                String creatureName = this.creature.get(commandContext).toLowerCase();

                return CompletableFuture.runAsync(() -> {
                    if (!MORPHS.containsKey(creatureName)) {
                        player.sendMessage(Message.raw("Creature not found! Use /morph list").color(Color.RED));
                        return;
                    }

                    String effectId = MORPHS.get(creatureName);

                    EffectControllerComponent effectController = store.getComponent(ref,
                            EffectControllerComponent.getComponentType());

                    if (effectController == null) {
                        player.sendMessage(Message.raw("Error: Could not get effect controller").color(Color.RED));
                        return;
                    }

                    if (effectId.equals("none")) {
                        effectController.clearEffects(ref, store);
                        cancelFlightTimer(ref, store);
                        disableFlight(ref, store);
                        resetToDefaultModel(ref, store);
                        player.sendMessage(Message.raw("Returning to your normal form!").color(Color.GREEN).bold(true));
                    } else {
                        EntityEffect effect = EntityEffect.getAssetMap().getAsset(effectId);

                        if (effect == null) {
                            player.sendMessage(Message.raw("Error: Effect not found: " + effectId).color(Color.RED));
                            return;
                        }

                        boolean success = effectController.addEffect(ref, effect, 60.0f, null, store);

                        if (success) {
                            if (FLYING_EFFECTS.contains(effectId)) {
                                enableFlight(ref, store);
                                scheduleFlightDisable(player, ref, store, 60);
                                player.sendMessage(Message
                                        .raw("Morphing into: " + creatureName.toUpperCase()
                                                + " (Flight enabled! Double-tap jump to fly)")
                                        .color(Color.MAGENTA).bold(true));
                            } else {
                                player.sendMessage(Message.raw("Morphing into: " + creatureName.toUpperCase())
                                        .color(Color.MAGENTA).bold(true));
                            }
                        } else {
                            player.sendMessage(Message.raw("Error applying transformation").color(Color.RED));
                        }
                    }
                }, world);
            }
        }

        return CompletableFuture.completedFuture(null);
    }

    public static Map<String, String> getMorphs() {
        return MORPHS;
    }

    public static Set<String> getFlyingEffects() {
        return FLYING_EFFECTS;
    }

    private void enableFlight(Ref<EntityStore> ref, Store<EntityStore> store) {
        MovementManager movementManager = store.getComponent(ref, MovementManager.getComponentType());
        if (movementManager != null) {
            MovementSettings settings = movementManager.getSettings();
            if (settings != null) {
                settings.canFly = true;
                settings.horizontalFlySpeed = 12.0f;
                settings.verticalFlySpeed = 8.0f;

                PlayerRef playerRef = store.getComponent(ref, PlayerRef.getComponentType());
                if (playerRef != null) {
                    PacketHandler packetHandler = playerRef.getPacketHandler();
                    if (packetHandler != null) {
                        movementManager.update(packetHandler);
                    }
                }
            }
        }
    }

    private void disableFlight(Ref<EntityStore> ref, Store<EntityStore> store) {
        MovementManager movementManager = store.getComponent(ref, MovementManager.getComponentType());
        if (movementManager != null) {
            movementManager.resetDefaultsAndUpdate(ref, store);
        }
    }

    private void scheduleFlightDisable(Player player, Ref<EntityStore> ref, Store<EntityStore> store,
            int durationSeconds) {
        PlayerRef playerRef = store.getComponent(ref, PlayerRef.getComponentType());
        if (playerRef == null) return;
        UUID playerId = playerRef.getUuid();
        cancelFlightTimer(ref, store);

        World world = store.getExternalData().getWorld();
        ScheduledFuture<?> timer = SchedulerManager.schedule(() -> {
            try {
                if (ref.isValid() && world != null) {
                    world.execute(() -> {
                        try {
                            if (ref.isValid()) {
                                disableFlight(ref, store);
                                player.sendMessage(Message.raw("Flight effect has worn off!").color(Color.YELLOW));
                            }
                        } catch (Exception e) {
                            // Player disconnected
                        }
                    });
                }
            } catch (Exception e) {
                // Player disconnected
            } finally {
                activeFlightTimers.remove(playerId);
            }
        }, durationSeconds, TimeUnit.SECONDS);

        activeFlightTimers.put(playerId, timer);
    }

    private void cancelFlightTimer(Ref<EntityStore> ref, Store<EntityStore> store) {
        PlayerRef playerRef = store.getComponent(ref, PlayerRef.getComponentType());
        if (playerRef == null) return;
        UUID playerId = playerRef.getUuid();
        ScheduledFuture<?> timer = activeFlightTimers.remove(playerId);
        if (timer != null) {
            timer.cancel(false);
        }
    }

    public static void onPlayerDisconnect(UUID playerId) {
        ScheduledFuture<?> timer = activeFlightTimers.remove(playerId);
        if (timer != null) {
            timer.cancel(false);
        }
    }

    /**
     * Resetea el modelo del jugador usando su skin real con scale 1.0
     * Usa CosmeticsModule.createModel(PlayerSkin, scale) que es el mismo
     * enfoque que usa el comando /model reset
     */
    private void resetToDefaultModel(Ref<EntityStore> ref, Store<EntityStore> store) {
        try {
            // Obtener el PlayerSkinComponent del jugador para su skin real
            PlayerSkinComponent skinComponent = store.getComponent(ref, PlayerSkinComponent.getComponentType());
            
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
                store.putComponent(ref, ModelComponent.getComponentType(), new ModelComponent(defaultModel));
                // Marcar el skin como actualizado para sincronizar con el cliente
                skinComponent.setNetworkOutdated();
            }
        } catch (Exception e) {
            // Error al resetear modelo, los efectos clearEffects ya deberían manejarlo
        }
    }
}
