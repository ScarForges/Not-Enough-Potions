package com.adri.morphing;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.logging.Level;

public class MorphConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static File CONFIG_FILE;

    public static boolean REQUIRE_OP = true;
    public static boolean DEBUG_MODE = false;  // Controla logs verbosos
    public static Map<String, Boolean> ENABLED_POTIONS = new HashMap<>();
    public static Map<String, RecipeConfig> CUSTOM_RECIPES = new HashMap<>();
    
    // Invisibility specific settings
    public static boolean INVISIBILITY_HIDE_FROM_MAP = true;
    public static boolean INVISIBILITY_HIDE_HEALTH_BAR = true;

    private static final String[] ALL_POTIONS = {
            "Potion_Speed",
            "Potion_Speed_Greater",
            "Potion_Cleanse",
            "Potion_Teleport_Home",
            "Potion_Duration_Refresh",
            "Potion_Morph_Bear",
            "Potion_Morph_Wolf",
            "Potion_Morph_Goblin",
            "Potion_Morph_Skeleton",
            "Potion_Morph_Trork",
            "Potion_Morph_Zombie",
            "Potion_Morph_Dragon_Fire",
            "Potion_Morph_Dragon_Frost",
            "Potion_Morph_Dragon_Void",
            "Potion_Scale_Grow",
            "Potion_Scale_Shrink",
            "Potion_Fall_Damage",
            "Potion_Fire_Resist",
            "Potion_Water_Breathe",
            "Potion_Water_Breathe_Greater",
            "Potion_Water_Breathe_Splash",
            "Potion_Poison_Splash",
            "Potion_Healing_Splash",
            "Potion_Chick_Splash",
            "Potion_Freeze_Splash",
            "Potion_Levitation",
            "Potion_Levitation_Splash",
            "Potion_Stamina_Plus",
            "Potion_Stamina_Plus_Greater",
            "Potion_Invisibility",
            "Potion_Invisibility_Splash",
            "Potion_Night_Vision",
            "Potion_Jump_Boost",
            "Potion_Strength",
            "Potion_Resistance",
            "Potion_Life_Steal",
            "Potion_Thorns"
    };

    public static void init(Path dataDirectory) {
        if (dataDirectory != null) {
            File dir = dataDirectory.toFile();
            if (!dir.exists()) {
                dir.mkdirs();
            }
            CONFIG_FILE = new File(dir, "config.json");
        } else {
            CONFIG_FILE = new File("notenoughpotions_config.json");
        }

        for (String potionId : ALL_POTIONS) {
            ENABLED_POTIONS.putIfAbsent(potionId, true);
        }
    }

    public static void load() {
        if (CONFIG_FILE == null) {
            return;
        }
        
        if (!CONFIG_FILE.exists()) {
            save();
            return;
        }

        try (FileReader reader = new FileReader(CONFIG_FILE)) {
            ConfigData data = GSON.fromJson(reader, ConfigData.class);
            if (data != null) {
                REQUIRE_OP = data.requireOp;
                DEBUG_MODE = data.debugMode;

                if (data.enabledPotions != null) {
                    ENABLED_POTIONS.putAll(data.enabledPotions);
                }

                if (data.customRecipes != null) {
                    CUSTOM_RECIPES.putAll(data.customRecipes);
                }
                
                // Invisibility settings
                INVISIBILITY_HIDE_FROM_MAP = data.invisibilityHideFromMap;
                INVISIBILITY_HIDE_HEALTH_BAR = data.invisibilityHideHealthBar;
            }

            // Solo log en modo debug
            if (DEBUG_MODE) {
                Main.getInstance().getLogger().at(Level.INFO)
                        .log("[Config] Loaded from " + CONFIG_FILE.getAbsolutePath());
            }

        } catch (IOException e) {
            // Mantener warning para errores críticos
            Main.getInstance().getLogger().at(Level.WARNING)
                    .log("[Config] Failed to load: " + e.getMessage());
        }
    }

    public static void save() {
        if (CONFIG_FILE == null) return;

        try (FileWriter writer = new FileWriter(CONFIG_FILE)) {
            ConfigData data = new ConfigData();
            data.requireOp = REQUIRE_OP;
            data.debugMode = DEBUG_MODE;
            data.enabledPotions = ENABLED_POTIONS;
            data.customRecipes = CUSTOM_RECIPES;
            data.invisibilityHideFromMap = INVISIBILITY_HIDE_FROM_MAP;
            data.invisibilityHideHealthBar = INVISIBILITY_HIDE_HEALTH_BAR;
            GSON.toJson(data, writer);

        } catch (IOException e) {
            Main.getInstance().getLogger().at(Level.WARNING)
                    .log("[Config] Failed to save: " + e.getMessage());
        }
    }

    public static boolean isPotionEnabled(String potionId) {
        return ENABLED_POTIONS.getOrDefault(potionId, true);
    }

    public static RecipeConfig getCustomRecipe(String potionId) {
        return CUSTOM_RECIPES.get(potionId);
    }

    public static class RecipeConfig {
        public float timeSeconds = 2.0f;
        public Map<String, Integer> ingredients = new HashMap<>();
        public String benchId = "Alchemybench";
        public int requiredMemoriesLevel = 1;
    }

    private static class ConfigData {
        boolean requireOp = true;
        boolean debugMode = false;
        Map<String, Boolean> enabledPotions = new HashMap<>();
        Map<String, RecipeConfig> customRecipes = new HashMap<>();
        boolean invisibilityHideFromMap = true;
        boolean invisibilityHideHealthBar = true;
    }
}
