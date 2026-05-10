package com.adri.morphing;

import com.adri.morphing.damage.PotionDamageSystem;
import com.adri.morphing.events.PotionAssetEvents;
import com.adri.morphing.events.RegisterPotionEvents;
import com.adri.morphing.interactions.BoostSpeedInteraction;
import com.adri.morphing.interactions.CleanseMorphInteraction;
import com.adri.morphing.interactions.EnableFlyingInteraction;
import com.adri.morphing.interactions.HideFromMapInteraction;
import com.adri.morphing.interactions.HideHealthBarInteraction;
import com.adri.morphing.interactions.HideNameplateInteraction;
import com.adri.morphing.interactions.JumpBoostInteraction;
import com.adri.morphing.interactions.LevitationInteraction;
import com.adri.morphing.interactions.NightVisionInteraction;
import com.adri.morphing.interactions.RefreshDurationInteraction;
import com.adri.morphing.interactions.ScaleGrowInteraction;
import com.adri.morphing.interactions.ScaleShrinkInteraction;
import com.adri.morphing.interactions.TeleportHomeInteraction;
import com.adri.morphing.interactions.WaterSpeedBoostInteraction;
import com.adri.morphing.util.SchedulerManager;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.plugin.JavaPluginInit;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import org.checkerframework.checker.nullness.compatqual.NonNullDecl;

import java.util.logging.Level;

public class Main extends JavaPlugin {

    private static Main instance;
    private PotionDamageSystem potionDamageSystem;

    public Main(@NonNullDecl JavaPluginInit init) {
        super(init);
        instance = this;
    }

    @Override
    protected void setup() {
        super.setup();

        MorphConfig.init(this.getDataDirectory());
        MorphConfig.load();

        RegisterPotionEvents.init(this.getEventRegistry());
        registerCustomInteractions();
        registerDamageSystem();

        this.getCommandRegistry().registerCommand(new MorphCommand());

        this.getLogger().at(Level.INFO).log("=== Not Enough Potions v2.0 loaded! ===");
    }

    private void registerCustomInteractions() {
        try {
            this.getCodecRegistry(Interaction.CODEC)
                    .register("TeleportHome", TeleportHomeInteraction.class, TeleportHomeInteraction.CODEC);

            this.getCodecRegistry(Interaction.CODEC)
                    .register("EnableFlying", EnableFlyingInteraction.class, EnableFlyingInteraction.CODEC);

            this.getCodecRegistry(Interaction.CODEC)
                    .register("BoostSpeed", BoostSpeedInteraction.class, BoostSpeedInteraction.CODEC);

            this.getCodecRegistry(Interaction.CODEC)
                    .register("CleanseMorph", CleanseMorphInteraction.class, CleanseMorphInteraction.CODEC);

            this.getCodecRegistry(Interaction.CODEC)
                    .register("RefreshDuration", RefreshDurationInteraction.class, RefreshDurationInteraction.CODEC);

            this.getCodecRegistry(Interaction.CODEC)
                    .register("ScaleGrow", ScaleGrowInteraction.class, ScaleGrowInteraction.CODEC);

            this.getCodecRegistry(Interaction.CODEC)
                    .register("ScaleShrink", ScaleShrinkInteraction.class, ScaleShrinkInteraction.CODEC);

            this.getCodecRegistry(Interaction.CODEC)
                    .register("HideNameplate", HideNameplateInteraction.class, HideNameplateInteraction.CODEC);

            this.getCodecRegistry(Interaction.CODEC)
                    .register("HideFromMap", HideFromMapInteraction.class, HideFromMapInteraction.CODEC);

            this.getCodecRegistry(Interaction.CODEC)
                    .register("HideHealthBar", HideHealthBarInteraction.class, HideHealthBarInteraction.CODEC);

            this.getCodecRegistry(Interaction.CODEC)
                    .register("Levitation", LevitationInteraction.class, LevitationInteraction.CODEC);

            this.getCodecRegistry(Interaction.CODEC)
                    .register("WaterSpeedBoost", WaterSpeedBoostInteraction.class, WaterSpeedBoostInteraction.CODEC);

            this.getCodecRegistry(Interaction.CODEC)
                    .register("NightVision", NightVisionInteraction.class, NightVisionInteraction.CODEC);

            this.getCodecRegistry(Interaction.CODEC)
                    .register("JumpBoost", JumpBoostInteraction.class, JumpBoostInteraction.CODEC);

        } catch (Exception e) {
            getLogger().at(Level.SEVERE).log("[Interactions] Failed to register: " + e.getMessage());
        }
    }

    @Override
    protected void start() {
        // Post-load: remove disabled potion recipes from BenchRecipeRegistry
        PotionAssetEvents.removeRecipesPostLoad();
    }

    private void registerDamageSystem() {
        try {
            potionDamageSystem = new PotionDamageSystem();
            EntityStore.REGISTRY.registerSystem(potionDamageSystem);
            this.getLogger().at(Level.INFO).log("[NEP] Damage system registered (Strength + Life Steal)");
        } catch (Exception e) {
            this.getLogger().at(Level.WARNING).log("[NEP] Failed to register damage system: " + e.getMessage());
        }
    }

    @Override
    protected void shutdown() {
        // Shutdown centralized scheduler to release threads
        SchedulerManager.shutdown();

        // Unregister damage system
        if (potionDamageSystem != null) {
            try {
                EntityStore.REGISTRY.unregisterSystem(PotionDamageSystem.class);
            } catch (Exception e) {
                // Ignore
            }
        }
        
        super.shutdown();
        getLogger().at(Level.INFO).log("=== Not Enough Potions unloaded! ===");
    }

    public static Main getInstance() {
        return instance;
    }
}
