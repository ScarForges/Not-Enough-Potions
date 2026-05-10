package com.adri.morphing.events;

import com.hypixel.hytale.assetstore.event.LoadedAssetsEvent;
import com.hypixel.hytale.event.EventRegistry;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;

public class RegisterPotionEvents {

    public static void init(EventRegistry eventRegistry) {
        eventRegistry.register(LoadedAssetsEvent.class, Item.class, PotionAssetEvents::onItemAssetLoad);
        eventRegistry.register(LoadedAssetsEvent.class, CraftingRecipe.class, PotionAssetEvents::onRecipeAssetLoad);
    }
}
