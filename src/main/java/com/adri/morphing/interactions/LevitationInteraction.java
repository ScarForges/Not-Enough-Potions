package com.adri.morphing.interactions;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.math.vector.Vector3d;
import com.hypixel.hytale.protocol.ChangeVelocityType;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.WaitForDataFrom;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import com.hypixel.hytale.server.core.modules.physics.component.Velocity;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import com.adri.morphing.util.SchedulerManager;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Efecto de Levitación estilo Shulker de Minecraft.
 * El jugador/entidad flota hacia arriba sin control durante unos segundos,
 * luego el efecto se quita y cae (potencialmente recibiendo daño de caída).
 * Funciona con jugadores Y entidades genéricas (para splash potions).
 */
public class LevitationInteraction extends SimpleInstantInteraction {
    
    // Duración del efecto de levitación en segundos
    private static final int LEVITATION_DURATION_SECONDS = 10;
    
    // Velocidad/fuerza de subida - más suave para flotar gradualmente
    private static final double LEVITATION_SPEED = 4.75;
    
    // Intervalo del tick de levitación en milisegundos (100ms = 10 ticks por segundo, más suave)
    private static final int LEVITATION_TICK_MS = 150;
    
    // Generador de IDs para entidades genéricas
    private static final AtomicLong entityIdCounter = new AtomicLong(0);
    
    // Timer principal que controla la duración total del efecto (usa String key para soportar UUID y entityId)
    private static final Map<String, ScheduledFuture<?>> activeLevitationTimers = new ConcurrentHashMap<>();
    
    // Timer de tick que aplica la fuerza hacia arriba constantemente
    private static final Map<String, ScheduledFuture<?>> activeLevitationTicks = new ConcurrentHashMap<>();
    
    // Datos de la entidad afectada
    private static final Map<String, LevitationData> activeLevitationData = new ConcurrentHashMap<>();
    
    private static class LevitationData {
        final World world;
        final Store<EntityStore> store;
        final Ref<EntityStore> entityRef;
        final Player player; // Puede ser null para entidades no-jugador
        final boolean isNpc;
        
        LevitationData(World world, Store<EntityStore> store, Ref<EntityStore> entityRef, Player player) {
            this.world = world;
            this.store = store;
            this.entityRef = entityRef;
            this.player = player;
            this.isNpc = (player == null);
        }
    }
    
    public static final BuilderCodec<LevitationInteraction> CODEC = BuilderCodec.builder(
            LevitationInteraction.class, 
            LevitationInteraction::new,
            SimpleInstantInteraction.CODEC
        ).build();
    
    public LevitationInteraction() {
        super();
    }
    
    public LevitationInteraction(String id) {
        super(id);
    }
    
    @Override
    public WaitForDataFrom getWaitForDataFrom() {
        return WaitForDataFrom.Server;
    }
    
    @Override
    @SuppressWarnings("unchecked")
    protected void firstRun(InteractionType interactionType, InteractionContext context, 
                            CooldownHandler cooldownHandler) {
        try {
            // Intentar obtener la entidad - primero el target si existe
            Ref<EntityStore> entityRef = null;
            
            // Intentar diferentes métodos para obtener la entidad target
            try {
                java.lang.reflect.Method getTargetMethod = context.getClass().getMethod("getTargetEntity");
                Object result = getTargetMethod.invoke(context);
                if (result instanceof Ref) {
                    entityRef = (Ref<EntityStore>) result;
                }
            } catch (Exception e) {
                // getTargetEntity no disponible
            }
            
            // Si no hay target, intentar getHitEntity
            if (entityRef == null || !entityRef.isValid()) {
                try {
                    java.lang.reflect.Method getHitMethod = context.getClass().getMethod("getHitEntity");
                    Object result = getHitMethod.invoke(context);
                    if (result instanceof Ref) {
                        entityRef = (Ref<EntityStore>) result;
                    }
                } catch (Exception e) {
                    // getHitEntity no disponible
                }
            }
            
            // Si aún no tenemos entity, usar el método normal
            if (entityRef == null || !entityRef.isValid()) {
                entityRef = context.getEntity();
            }
            
            if (entityRef == null || !entityRef.isValid()) {
                return;
            }
            
            Store<EntityStore> store = entityRef.getStore();
            if (store == null) {
                return;
            }
            
            // Verificar que la entidad tenga componente de velocidad (requisito para levitación)
            Velocity velocity = store.getComponent(entityRef, Velocity.getComponentType());
            if (velocity == null) {
                return;
            }
            
            World world = store.getExternalData().getWorld();
            if (world == null) {
                return;
            }
            
            // Intentar obtener Player y PlayerRef (puede ser null si no es jugador)
            Player player = store.getComponent(entityRef, Player.getComponentType());
            PlayerRef playerRef = store.getComponent(entityRef, PlayerRef.getComponentType());
            
            // Generar un ID único para esta entidad
            String entityId;
            if (playerRef != null) {
                entityId = playerRef.getUuid().toString();
            } else {
                // Usar un ID estable basado en el entityRef para que
                // múltiples splashes en el mismo NPC se cancelen correctamente
                entityId = "entity_" + System.identityHashCode(entityRef);
            }
            
            // Cancelar cualquier levitación existente antes de aplicar una nueva
            cancelLevitationForEntity(entityId);
            
            // Guardar los datos de la entidad
            activeLevitationData.put(entityId, new LevitationData(world, store, entityRef, player));
            
            // Solo para NPCs: aplicar impulso inicial fuerte para "despegar" del suelo
            // La IA/física del NPC lucha contra addForce normal y no sube sin esto
            if (player == null) {
                final Ref<EntityStore> finalRef = entityRef;
                final Store<EntityStore> finalStore = store;
                world.execute(() -> {
                    try {
                        if (finalRef.isValid()) {
                            Velocity vel = finalStore.getComponent(finalRef, Velocity.getComponentType());
                            if (vel != null) {
                                vel.setY(LEVITATION_SPEED * 1.7);
                                vel.addInstruction(new Vector3d(0, LEVITATION_SPEED * 1.7, 0), null, ChangeVelocityType.Set);
                            }
                        }
                    } catch (Exception e) {
                        // Error en impulso inicial
                    }
                });
            }
            
            // Iniciar el tick de levitación (aplica fuerza hacia arriba constantemente)
            startLevitationTick(entityId);
            
            // Programar el fin del efecto
            scheduleLevitationEnd(entityId);
            
        } catch (Exception e) {
            // Error handling silenciado
        }
    }
    
    /**
     * Inicia el tick de levitación que aplica velocidad hacia arriba constantemente.
     */
    private void startLevitationTick(String entityId) {
        ScheduledFuture<?> tickTask = SchedulerManager.scheduleAtFixedRate(() -> {
            try {
                LevitationData data = activeLevitationData.get(entityId);
                if (data == null) {
                    // Si no hay datos, cancelar el tick
                    ScheduledFuture<?> tick = activeLevitationTicks.remove(entityId);
                    if (tick != null) {
                        tick.cancel(false);
                    }
                    return;
                }
                
                // Ejecutar en el hilo del mundo
                data.world.execute(() -> {
                    try {
                        Ref<EntityStore> ref = data.entityRef;
                        if (ref == null || !ref.isValid()) {
                            cancelLevitationForEntity(entityId);
                            return;
                        }
                        
                        Store<EntityStore> store = ref.getStore();
                        if (store == null) {
                            return;
                        }
                        
                        // Aplicar velocidad vertical hacia arriba
                        // NPCs necesitan doble fuerza para contrarrestar su IA/física
                        applyLevitationForce(store, ref, data.isNpc);
                        
                    } catch (Exception e) {
                        // Error en tick
                    }
                });
                
            } catch (Exception e) {
                // Error en scheduler
            }
        }, 0, LEVITATION_TICK_MS, TimeUnit.MILLISECONDS);
        
        activeLevitationTicks.put(entityId, tickTask);
    }
    
    /**
     * Aplica la fuerza de levitación a la entidad (empuja hacia arriba).
     * @param isNpc si es true, aplica doble fuerza para contrarrestar la IA/física del NPC
     */
    private void applyLevitationForce(Store<EntityStore> store, Ref<EntityStore> entityRef, boolean isNpc) {
        try {
            // Obtener el componente de velocidad
            Velocity velocityComponent = store.getComponent(entityRef, Velocity.getComponentType());
            if (velocityComponent == null) {
                return;
            }
            
            double force = isNpc ? LEVITATION_SPEED * 1.5 : LEVITATION_SPEED;
            
            // Añadir fuerza hacia arriba constantemente (como un impulso repetido)
            // Esto hace que suba aunque la gravedad intente bajarlo
            velocityComponent.addForce(0, force, 0);
            
            // También enviamos la instrucción al cliente para sincronizar
            Vector3d upwardForce = new Vector3d(0, force, 0);
            velocityComponent.addInstruction(upwardForce, null, ChangeVelocityType.Add);
            
        } catch (Exception e) {
            // Error aplicando fuerza
        }
    }
    
    /**
     * Programa el fin del efecto de levitación.
     */
    private void scheduleLevitationEnd(String entityId) {
        ScheduledFuture<?> timer = SchedulerManager.schedule(() -> {
            try {
                // Cuando termina el efecto, simplemente detenemos todo
                // La entidad caerá por gravedad normal
                stopLevitationEffect(entityId);
                
            } catch (Exception e) {
                // Error terminando levitación
            }
        }, LEVITATION_DURATION_SECONDS, TimeUnit.SECONDS);
        
        activeLevitationTimers.put(entityId, timer);
    }
    
    /**
     * Detiene el efecto de levitación - la entidad caerá.
     */
    private static void stopLevitationEffect(String entityId) {
        // Cancelar el tick de levitación
        ScheduledFuture<?> tick = activeLevitationTicks.remove(entityId);
        if (tick != null) {
            tick.cancel(false);
        }
        
        // Remover datos
        LevitationData data = activeLevitationData.remove(entityId);
        
        // Remover timer
        activeLevitationTimers.remove(entityId);
        
        // Opcional: dar un pequeño impulso hacia abajo para iniciar la caída
        if (data != null && data.world != null) {
            data.world.execute(() -> {
                try {
                    Ref<EntityStore> ref = data.entityRef;
                    if (ref != null && ref.isValid()) {
                        Store<EntityStore> store = ref.getStore();
                        if (store != null) {
                            Velocity velocityComponent = store.getComponent(ref, Velocity.getComponentType());
                            if (velocityComponent != null) {
                                // Dar un pequeño empujón hacia abajo para iniciar la caída
                                velocityComponent.setY(-0.5);
                            }
                        }
                    }
                } catch (Exception e) {
                    // Error
                }
            });
        }
    }
    
    /**
     * Cancela la levitación de una entidad (para uso externo).
     */
    public static void cancelLevitationForEntity(String entityId) {
        // Cancelar tick
        ScheduledFuture<?> tick = activeLevitationTicks.remove(entityId);
        if (tick != null) {
            tick.cancel(false);
        }
        
        // Cancelar timer
        ScheduledFuture<?> timer = activeLevitationTimers.remove(entityId);
        if (timer != null) {
            timer.cancel(false);
        }
        
        // Remover datos
        activeLevitationData.remove(entityId);
    }
    
    /**
     * Cancela la levitación de un jugador por UUID (para compatibilidad).
     */
    public static void cancelLevitationForPlayer(UUID playerId) {
        cancelLevitationForEntity(playerId.toString());
    }
    
    /**
     * Verifica si un jugador tiene levitación activa.
     */
    public static boolean hasActiveLevitation(UUID playerId) {
        return activeLevitationData.containsKey(playerId.toString());
    }
    
    /**
     * Obtiene la cantidad de entidades con levitación activa.
     */
    public static int getActiveLevitationCount() {
        return activeLevitationData.size();
    }
    
    /**
     * Refresca la levitación para un jugador (reinicia el timer).
     */
    public static void refreshLevitationForPlayer(Player player, World world, Store<EntityStore> store, Ref<EntityStore> entityRef) {
        PlayerRef playerRef = store.getComponent(entityRef, PlayerRef.getComponentType());
        if (playerRef == null) return;
        String entityId = playerRef.getUuid().toString();
        
        // Cancelar timer existente pero mantener el tick
        ScheduledFuture<?> existingTimer = activeLevitationTimers.remove(entityId);
        if (existingTimer != null) {
            existingTimer.cancel(false);
        }
        
        // Actualizar datos
        activeLevitationData.put(entityId, new LevitationData(world, store, entityRef, player));
        
        // Reprogramar el fin
        ScheduledFuture<?> timer = SchedulerManager.schedule(() -> {
            stopLevitationEffect(entityId);
        }, LEVITATION_DURATION_SECONDS, TimeUnit.SECONDS);
        
        activeLevitationTimers.put(entityId, timer);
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
