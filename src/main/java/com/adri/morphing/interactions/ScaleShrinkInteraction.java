package com.adri.morphing.interactions;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;

/**
 * Interacción que hace al jugador PEQUEÑO (scale 0.3x).
 * El modelo del jugador se mantiene igual, solo cambia el tamaño.
 * 
 * Uso en JSON:
 * { "Type": "ScaleShrink" }
 */
public class ScaleShrinkInteraction extends ScaleModelInteraction {
    
    public static final BuilderCodec<ScaleShrinkInteraction> CODEC = BuilderCodec.builder(
            ScaleShrinkInteraction.class, 
            ScaleShrinkInteraction::new,
            SimpleInstantInteraction.CODEC
        ).build();
    
    public ScaleShrinkInteraction() {
        super();
    }
    
    public ScaleShrinkInteraction(String id) {
        super(id);
    }
    
    @Override
    protected float getScale() {
        return 0.3f;  // 0.3x tamaño
    }
    
    @Override
    protected int getDuration() {
        return 60;  // 60 segundos
    }
}
