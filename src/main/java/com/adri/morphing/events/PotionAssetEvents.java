package com.adri.morphing.events;

import com.hypixel.hytale.assetstore.event.LoadedAssetsEvent;
import com.hypixel.hytale.assetstore.map.DefaultAssetMap;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.MaterialQuantity;
import com.adri.morphing.Main;
import com.adri.morphing.MorphConfig;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.logging.Level;

public class PotionAssetEvents {

    private static final List<String> pendingRemovals = new ArrayList<>();

    public static void onItemAssetLoad(LoadedAssetsEvent<String, Item, DefaultAssetMap<String, Item>> event) {
        Map<String, Item> items = event.getAssetMap().getAssetMap();

        int potionCount = 0;
        for (String itemId : items.keySet()) {
            if (isOurPotion(itemId)) {
                potionCount++;
            }
        }

        // Solo log si hay pociones o en modo debug
        if (MorphConfig.DEBUG_MODE && potionCount > 0) {
            Main.getInstance().getLogger().at(Level.INFO)
                    .log("[PotionAssetEvents] Found " + potionCount + " potions");
        }
    }

    public static void onRecipeAssetLoad(LoadedAssetsEvent<String, CraftingRecipe, DefaultAssetMap<String, CraftingRecipe>> event) {
        DefaultAssetMap<String, CraftingRecipe> assetMap = event.getAssetMap();
        Map<String, CraftingRecipe> loadedRecipes = event.getLoadedAssets();

        List<String> recipesToRemove = new ArrayList<>();
        int modifiedCount = 0;

        for (Map.Entry<String, CraftingRecipe> entry : loadedRecipes.entrySet()) {
            String recipeId = entry.getKey();
            CraftingRecipe recipe = entry.getValue();

            String potionId = getOutputPotionId(recipe);
            if (potionId == null) {
                continue;
            }

            if (!MorphConfig.isPotionEnabled(potionId)) {
                recipesToRemove.add(recipeId);
                continue;
            }

            MorphConfig.RecipeConfig customRecipe = MorphConfig.getCustomRecipe(potionId);
            if (customRecipe != null && !customRecipe.ingredients.isEmpty()) {
                if (applyCustomRecipe(recipe, customRecipe)) {
                    modifiedCount++;
                }
            }
        }

        int removedCount = 0;
        for (String recipeId : recipesToRemove) {
            if (removeFromAssetMap(assetMap, recipeId)) {
                removedCount++;
                synchronized (pendingRemovals) {
                    if (!pendingRemovals.contains(recipeId)) {
                        pendingRemovals.add(recipeId);
                    }
                }
            }
        }

        // Solo log si hubo cambios reales
        if (MorphConfig.DEBUG_MODE && (removedCount > 0 || modifiedCount > 0)) {
            Main.getInstance().getLogger().at(Level.INFO)
                    .log("[PotionAssetEvents] Recipes - Removed: " + removedCount + ", Modified: " + modifiedCount);
        }
    }

    @SuppressWarnings("unchecked")
    private static boolean removeFromAssetMap(DefaultAssetMap<String, CraftingRecipe> assetMap, String recipeId) {
        try {
            Field assetsField = null;
            for (Field field : assetMap.getClass().getDeclaredFields()) {
                if (Map.class.isAssignableFrom(field.getType())) {
                    assetsField = field;
                    break;
                }
            }
            
            if (assetsField == null) {
                for (Field field : assetMap.getClass().getSuperclass().getDeclaredFields()) {
                    if (Map.class.isAssignableFrom(field.getType())) {
                        assetsField = field;
                        break;
                    }
                }
            }

            if (assetsField != null) {
                assetsField.setAccessible(true);
                Map<String, CraftingRecipe> internalMap = (Map<String, CraftingRecipe>) assetsField.get(assetMap);
                if (internalMap != null && internalMap.containsKey(recipeId)) {
                    internalMap.remove(recipeId);
                    return true;
                }
            }

            String[] possibleNames = {"assets", "map", "assetMap", "recipes", "entries"};
            for (String name : possibleNames) {
                try {
                    Field field = assetMap.getClass().getDeclaredField(name);
                    field.setAccessible(true);
                    Object value = field.get(assetMap);
                    if (value instanceof Map) {
                        Map<String, CraftingRecipe> map = (Map<String, CraftingRecipe>) value;
                        if (map.containsKey(recipeId)) {
                            map.remove(recipeId);
                            return true;
                        }
                    }
                } catch (NoSuchFieldException ignored) {
                }
            }

            return false;

        } catch (Exception e) {
            return false;
        }
    }

    private static String getOutputPotionId(CraftingRecipe recipe) {
        try {
            MaterialQuantity[] outputs = recipe.getOutputs();
            if (outputs == null || outputs.length == 0) {
                return null;
            }

            for (MaterialQuantity output : outputs) {
                String itemId = output.getItemId();
                if (itemId != null && isOurPotion(itemId)) {
                    return extractSimplePotionId(itemId);
                }
            }
        } catch (Exception e) {
            // Ignore errors
        }
        return null;
    }

    private static String extractSimplePotionId(String fullItemId) {
        if (fullItemId == null) return null;

        int colonIndex = fullItemId.lastIndexOf(':');
        if (colonIndex >= 0 && colonIndex < fullItemId.length() - 1) {
            return fullItemId.substring(colonIndex + 1);
        }

        return fullItemId;
    }

    private static boolean applyCustomRecipe(CraftingRecipe recipe, MorphConfig.RecipeConfig config) {
        try {
            boolean modified = false;

            if (config.timeSeconds > 0) {
                setField(recipe, "TimeSeconds", config.timeSeconds);
                modified = true;
            }

            if (config.requiredMemoriesLevel > 0) {
                setField(recipe, "RequiredMemoriesLevel", config.requiredMemoriesLevel);
                modified = true;
            }

            if (!config.ingredients.isEmpty()) {
                MaterialQuantity[] newInputs = createMaterialQuantityArray(config.ingredients);
                if (newInputs != null && newInputs.length > 0) {
                    Field inputField = findField(recipe.getClass(), "Input");
                    if (inputField != null) {
                        inputField.setAccessible(true);
                        inputField.set(recipe, newInputs);
                        modified = true;
                    }
                }
            }

            return modified;
        } catch (Exception e) {
            return false;
        }
    }

    private static MaterialQuantity[] createMaterialQuantityArray(Map<String, Integer> ingredients) {
        try {
            List<MaterialQuantity> list = new ArrayList<>();

            for (Map.Entry<String, Integer> entry : ingredients.entrySet()) {
                String itemId = entry.getKey();
                int quantity = entry.getValue();

                MaterialQuantity mq = createMaterialQuantity(itemId, quantity);
                if (mq != null) {
                    list.add(mq);
                }
            }

            return list.toArray(new MaterialQuantity[0]);
        } catch (Exception e) {
            return null;
        }
    }

    private static MaterialQuantity createMaterialQuantity(String itemId, int quantity) {
        try {
            Class<MaterialQuantity> clazz = MaterialQuantity.class;

            try {
                Constructor<MaterialQuantity> ctor = clazz.getConstructor(String.class, int.class);
                return ctor.newInstance(itemId, quantity);
            } catch (NoSuchMethodException ignored) {}

            try {
                Constructor<MaterialQuantity> ctor = clazz.getConstructor(String.class, Integer.class);
                return ctor.newInstance(itemId, Integer.valueOf(quantity));
            } catch (NoSuchMethodException ignored) {}

            try {
                Constructor<MaterialQuantity> ctor = clazz.getDeclaredConstructor();
                ctor.setAccessible(true);
                MaterialQuantity mq = ctor.newInstance();
                setField(mq, "ItemId", itemId);
                setField(mq, "Quantity", quantity);
                return mq;
            } catch (NoSuchMethodException ignored) {}

            for (Constructor<?> ctor : clazz.getDeclaredConstructors()) {
                ctor.setAccessible(true);
                Class<?>[] paramTypes = ctor.getParameterTypes();
                
                if (paramTypes.length == 2) {
                    try {
                        Object[] args = new Object[2];
                        for (int i = 0; i < paramTypes.length; i++) {
                            if (paramTypes[i] == String.class) {
                                args[i] = itemId;
                            } else if (paramTypes[i] == int.class || paramTypes[i] == Integer.class) {
                                args[i] = quantity;
                            }
                        }
                        return (MaterialQuantity) ctor.newInstance(args);
                    } catch (Exception ignored) {}
                }
            }

            return null;

        } catch (Exception e) {
            return null;
        }
    }

    private static Field findField(Class<?> clazz, String partOfName) {
        Class<?> current = clazz;
        while (current != null) {
            for (Field f : current.getDeclaredFields()) {
                if (f.getName().equalsIgnoreCase(partOfName) || 
                    f.getName().toLowerCase().contains(partOfName.toLowerCase())) {
                    return f;
                }
            }
            current = current.getSuperclass();
        }
        return null;
    }

    private static void setField(Object obj, String fieldName, Object value) {
        try {
            Field f = findField(obj.getClass(), fieldName);
            if (f != null) {
                f.setAccessible(true);
                if (f.getType() == float.class && value instanceof Double) {
                    f.setFloat(obj, ((Double) value).floatValue());
                } else if (f.getType() == float.class && value instanceof Float) {
                    f.setFloat(obj, (Float) value);
                } else if (f.getType() == int.class && value instanceof Double) {
                    f.setInt(obj, ((Double) value).intValue());
                } else {
                    f.set(obj, value);
                }
            }
        } catch (Exception e) {
            // Ignore field errors
        }
    }

    /**
     * Post-load cleanup: removes disabled potion recipes from BenchRecipeRegistry.
     * Same approach as ScarVoicePhones - ensures recipes are fully purged.
     */
    @SuppressWarnings("unchecked")
    public static void removeRecipesPostLoad() {
        List<String> ids;
        synchronized (pendingRemovals) {
            ids = new ArrayList<>(pendingRemovals);
        }

        if (ids.isEmpty()) {
            // Try scanning BenchRecipeRegistry directly
            ids = scanBenchRegistriesForPotions();
        }

        if (ids.isEmpty()) {
            return;
        }

        int removed = 0;
        try {
            Class<?> cpClass = Class.forName("com.hypixel.hytale.builtin.crafting.CraftingPlugin");

            Field regField = findAnyField(cpClass, "registries");
            if (regField == null) {
                return;
            }
            regField.setAccessible(true);
            Map<String, Object> registries = (Map<String, Object>) regField.get(null);

            if (registries == null || registries.isEmpty()) {
                return;
            }

            for (Object registry : registries.values()) {
                Method removeMethod = null;
                for (Method m : registry.getClass().getDeclaredMethods()) {
                    if (m.getName().contains("remove") || m.getName().contains("Remove")) {
                        Class<?>[] params = m.getParameterTypes();
                        if (params.length == 1 && params[0] == String.class) {
                            removeMethod = m;
                            break;
                        }
                    }
                }
                if (removeMethod == null) {
                    for (Method m : registry.getClass().getMethods()) {
                        Class<?>[] params = m.getParameterTypes();
                        if (params.length == 1 && params[0] == String.class &&
                            (m.getName().contains("remove") || m.getName().contains("Remove"))) {
                            removeMethod = m;
                            break;
                        }
                    }
                }
                if (removeMethod != null) {
                    removeMethod.setAccessible(true);
                    for (String recipeId : ids) {
                        try {
                            removeMethod.invoke(registry, recipeId);
                            removed++;
                        } catch (Exception e) {
                            // Ignore individual removal errors
                        }
                    }
                }
            }

            // Try to recompute/rebuild the registry
            Method recompute = null;
            for (Method m : cpClass.getDeclaredMethods()) {
                if (m.getName().contains("compute") || m.getName().contains("Compute") ||
                    m.getName().contains("recompute") || m.getName().contains("rebuild")) {
                    if (m.getParameterCount() == 0) {
                        recompute = m;
                        break;
                    }
                }
            }
            if (recompute != null) {
                recompute.setAccessible(true);
                recompute.invoke(null);
            }

        } catch (Exception e) {
            if (MorphConfig.DEBUG_MODE) {
                Main.getInstance().getLogger().at(Level.WARNING)
                        .log("[NEP] Error removing recipes from BenchRecipeRegistry: " + e.getMessage());
            }
        }

        if (removed > 0 && MorphConfig.DEBUG_MODE) {
            Main.getInstance().getLogger().at(Level.INFO)
                    .log("[NEP] Removed " + removed + " recipe entries from BenchRecipeRegistry");
        }
    }

    @SuppressWarnings("unchecked")
    private static List<String> scanBenchRegistriesForPotions() {
        List<String> found = new ArrayList<>();
        try {
            Class<?> cpClass = Class.forName("com.hypixel.hytale.builtin.crafting.CraftingPlugin");
            Field regField = findAnyField(cpClass, "registries");
            if (regField == null) return found;
            regField.setAccessible(true);
            Map<String, Object> registries = (Map<String, Object>) regField.get(null);
            if (registries == null) return found;

            for (Object registry : registries.values()) {
                for (Field f : registry.getClass().getDeclaredFields()) {
                    f.setAccessible(true);
                    Object value = f.get(registry);
                    if (value instanceof Set) {
                        for (Object item : (Set<?>) value) {
                            if (item instanceof String s && isOurPotion(s) && !MorphConfig.isPotionEnabled(extractSimplePotionId(s))) {
                                if (!found.contains(s)) found.add(s);
                            }
                        }
                    } else if (value instanceof Map) {
                        Map<?, ?> map = (Map<?, ?>) value;
                        for (Object mapValue : map.values()) {
                            if (mapValue instanceof Set) {
                                for (Object item : (Set<?>) mapValue) {
                                    if (item instanceof String s && isOurPotion(s) && !MorphConfig.isPotionEnabled(extractSimplePotionId(s))) {
                                        if (!found.contains(s)) found.add(s);
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } catch (Exception e) {
            if (MorphConfig.DEBUG_MODE) {
                Main.getInstance().getLogger().at(Level.WARNING)
                        .log("[NEP] Error scanning BenchRecipeRegistry: " + e.getMessage());
            }
        }
        return found;
    }

    private static Field findAnyField(Class<?> clazz, String name) {
        Class<?> current = clazz;
        while (current != null) {
            for (Field f : current.getDeclaredFields()) {
                if (f.getName().equalsIgnoreCase(name) ||
                    f.getName().toLowerCase().contains(name.toLowerCase())) {
                    return f;
                }
            }
            current = current.getSuperclass();
        }
        return null;
    }

    private static boolean isOurPotion(String itemId) {
        if (itemId == null) return false;

        return itemId.contains("Potion_Speed") ||
                itemId.contains("Potion_Cleanse") ||
                itemId.contains("Potion_Teleport_Home") ||
                itemId.contains("Potion_Duration_Refresh") ||
                itemId.contains("Potion_Morph_") ||
                itemId.contains("Potion_Scale_Grow") ||
                itemId.contains("Potion_Scale_Shrink") ||
                itemId.contains("Potion_Fall_Damage") ||
                itemId.contains("Potion_Fire_Resist") ||
                itemId.contains("Potion_Water_Breathe") ||
                itemId.contains("Potion_Poison_Splash") ||
                itemId.contains("Potion_Healing_Splash") ||
                itemId.contains("Potion_Chick_Splash") ||
                itemId.contains("Potion_Freeze_Splash") ||
                itemId.contains("Potion_Levitation") ||
                itemId.contains("Potion_Stamina_Plus") ||
                itemId.contains("Potion_Invisibility") ||
                itemId.contains("Potion_Night_Vision") ||
                itemId.contains("Potion_Jump_Boost") ||
                itemId.contains("Potion_Strength") ||
                itemId.contains("Potion_Resistance") ||
                itemId.contains("Potion_Life_Steal") ||
                itemId.contains("Potion_Thorns");
    }
}
