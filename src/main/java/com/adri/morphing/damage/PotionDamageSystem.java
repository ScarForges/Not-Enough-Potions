package com.adri.morphing.damage;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.server.core.entity.effect.ActiveEntityEffect;
import com.hypixel.hytale.server.core.entity.effect.EffectControllerComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageEventSystem;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageModule;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;

import javax.annotation.Nonnull;

/**
 * ECS system that intercepts damage events to apply:
 * - Strength (Potion_Strength): Multiplies all outgoing damage by 1.5x
 * - Life Steal (Potion_Life_Steal): Heals the attacker for 30% of damage dealt
 * - Thorns (Potion_Thorns): Reflects 30% of incoming damage back to the attacker
 * 
 * Runs in the "gather damage" phase (before damage reduction).
 */
public class PotionDamageSystem extends DamageEventSystem {

    private static final String STRENGTH_EFFECT = "Potion_Strength";
    private static final String LIFE_STEAL_EFFECT = "Potion_Life_Steal";
    private static final String CHICK_EFFECT = "Potion_Morph_Chick";
    private static final String THORNS_EFFECT = "Potion_Thorns";

    private static final float STRENGTH_MULTIPLIER = 1.5f;
    private static final float LIFE_STEAL_PERCENT = 0.30f;
    private static final float THORNS_REFLECT_PERCENT = 0.30f;

    @Nonnull
    private final ComponentType<EntityStore, EffectControllerComponent> effectControllerType =
            EffectControllerComponent.getComponentType();

    @Nonnull
    private final Query<EntityStore> query = this.effectControllerType;

    public PotionDamageSystem() {
        super();
    }

    @Override
    @Nonnull
    public com.hypixel.hytale.component.SystemGroup<EntityStore> getGroup() {
        return DamageModule.get().getGatherDamageGroup();
    }

    @Override
    @Nonnull
    public Query<EntityStore> getQuery() {
        return this.query;
    }

    @Override
    @SuppressWarnings("deprecation")
    public void handle(int entityIndex,
                       ArchetypeChunk<EntityStore> chunk,
                       Store<EntityStore> store,
                       CommandBuffer<EntityStore> commandBuffer,
                       Damage damage) {

        Damage.Source source = damage.getSource();
        if (source == null) return;

        if (!(source instanceof Damage.EntitySource entitySource)) return;

        Ref<EntityStore> attackerRef = entitySource.getRef();
        if (attackerRef == null || !attackerRef.isValid()) return;

        // Check if attacker is a Chick -> deal 0 damage
        if (hasEffect(attackerRef, store, CHICK_EFFECT)) {
            damage.setAmount(0f);
            return; // No further processing needed
        }

        // Check if attacker has Strength effect -> multiply damage
        if (hasEffect(attackerRef, store, STRENGTH_EFFECT)) {
            float original = damage.getAmount();
            damage.setAmount(original * STRENGTH_MULTIPLIER);
        }

        // Check if attacker has Life Steal effect -> heal by % of damage dealt
        if (hasEffect(attackerRef, store, LIFE_STEAL_EFFECT)) {
            float damageDealt = damage.getAmount();
            float healAmount = damageDealt * LIFE_STEAL_PERCENT;
            if (healAmount > 0) {
                EntityStatMap attackerStats = store.getComponent(attackerRef, EntityStatMap.getComponentType());
                if (attackerStats != null) {
                    int healthIndex = DefaultEntityStatTypes.getHealth();
                    attackerStats.addStatValue(healthIndex, healAmount);
                }
            }
        }

        // Check if TARGET has Thorns effect -> reflect damage back to attacker
        Ref<EntityStore> targetRef = chunk.getReferenceTo(entityIndex);
        if (targetRef != null && targetRef.isValid() && hasEffect(targetRef, store, THORNS_EFFECT)) {
            float reflectedDamage = damage.getAmount() * THORNS_REFLECT_PERCENT;
            if (reflectedDamage > 0) {
                EntityStatMap attackerStats = store.getComponent(attackerRef, EntityStatMap.getComponentType());
                if (attackerStats != null) {
                    int healthIndex = DefaultEntityStatTypes.getHealth();
                    // Subtract health from attacker (negative addStatValue = damage)
                    attackerStats.addStatValue(healthIndex, -reflectedDamage);
                }
            }
        }
    }

    private boolean hasEffect(Ref<EntityStore> entityRef, Store<EntityStore> store, String effectName) {
        EffectControllerComponent effectController = store.getComponent(entityRef,
                EffectControllerComponent.getComponentType());
        if (effectController == null) return false;

        ActiveEntityEffect[] activeEffects = effectController.getAllActiveEntityEffects();
        if (activeEffects == null) return false;

        for (ActiveEntityEffect active : activeEffects) {
            int effectIndex = active.getEntityEffectIndex();
            EntityEffect effect = EntityEffect.getAssetMap().getAsset(effectIndex);
            if (effect != null && effectName.equals(effect.getId())) {
                return true;
            }
        }
        return false;
    }
}
