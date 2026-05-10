package com.adri.morphing.interactions;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;

/**
 * Interacción que hace al jugador GIGANTE (scale 2.5x).
 * El modelo del jugador se mantiene igual, solo cambia el tamaño.
 * 
 * Uso en JSON:
 * { "Type": "ScaleGrow" }
 */
public class ScaleGrowInteraction extends ScaleModelInteraction {
    
    public static final BuilderCodec<ScaleGrowInteraction> CODEC = BuilderCodec.builder(
            ScaleGrowInteraction.class, 
            ScaleGrowInteraction::new,
            SimpleInstantInteraction.CODEC
        ).build();
    
    public ScaleGrowInteraction() {
        super();
    }
    
    public ScaleGrowInteraction(String id) {
        super(id);
    }
    
    @Override
    protected float getScale() {
        return 2.5f;  // 2.5x tamaño
    }
    
    @Override
    protected int getDuration() {
        return 60;  // 60 segundos
    }
}
