package dev.storms.server;

import dev.storms.physics.Aerodynamics;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;

/**
 * Mass and drag area of entities. Real masses for familiar animals; anything else is estimated
 * from its hitbox. A body of roughly human density fills about 17% of its bounding box.
 */
public final class BodyProperties {
    /** kg, frontal area m². */
    private record Spec(double mass, double frontalArea) {
    }

    private static final Map<String, Spec> KNOWN = new HashMap<>();
    private static final Map<EntityType<?>, Aerodynamics.Body> CACHE = new ConcurrentHashMap<>();

    static {
        put("player", 70, 0.75);
        put("villager", 70, 0.75);
        put("wandering_trader", 70, 0.75);
        put("cow", 600, 1.8);
        put("mooshroom", 600, 1.8);
        put("horse", 500, 1.9);
        put("skeleton_horse", 200, 1.6);
        put("zombie_horse", 450, 1.8);
        put("donkey", 250, 1.3);
        put("mule", 350, 1.5);
        put("camel", 500, 2.2);
        put("llama", 140, 1.2);
        put("trader_llama", 140, 1.2);
        put("pig", 100, 0.6);
        put("sheep", 70, 0.7);
        put("goat", 60, 0.6);
        put("wolf", 40, 0.45);
        put("fox", 7, 0.18);
        put("cat", 4, 0.12);
        put("ocelot", 12, 0.18);
        put("rabbit", 2, 0.06);
        put("chicken", 2.5, 0.09);
        put("parrot", 0.4, 0.05);
        put("bat", 0.03, 0.02);
        put("bee", 0.0002, 0.0002);
        put("frog", 0.3, 0.02);
        put("axolotl", 0.2, 0.02);
        put("armadillo", 6, 0.08);
        put("turtle", 150, 0.6);
        put("polar_bear", 450, 1.5);
        put("panda", 110, 0.9);
        put("sniffer", 1200, 3.0);
        put("iron_golem", 1000, 1.6);
        put("snow_golem", 50, 0.6);
        put("spider", 30, 0.7);
        put("cave_spider", 8, 0.25);
        put("creeper", 50, 0.6);
        put("enderman", 90, 0.9);
        put("ravager", 1500, 3.0);
        put("warden", 900, 1.8);
        put("hoglin", 300, 1.4);
        put("zoglin", 300, 1.4);
        put("strider", 120, 0.8);
        put("allay", 0.5, 0.05);
        put("vex", 0.5, 0.05);
        put("phantom", 8, 0.8);
        put("slime", 30, 0.5);
        put("magma_cube", 60, 0.5);
    }

    private static void put(String id, double mass, double area) {
        KNOWN.put(id, new Spec(mass, area));
    }

    private BodyProperties() {
    }

    public static Aerodynamics.Body of(Entity entity) {
        Aerodynamics.Body body = CACHE.computeIfAbsent(entity.getType(), type -> compute(entity));
        if (entity instanceof Player player && player.isCrouching()) {
            // Crouching low halves the area you present to the wind — brace yourself!
            return body.scaledArea(0.5);
        }
        return body;
    }

    private static Aerodynamics.Body compute(Entity entity) {
        Identifier id = EntityType.getKey(entity.getType());
        Spec spec = "minecraft".equals(id.getNamespace()) ? KNOWN.get(id.getPath()) : null;
        double w = Math.max(0.1, entity.getBbWidth());
        double h = Math.max(0.1, entity.getBbHeight());
        if (spec == null) {
            double volume = w * w * h;
            double mass = Math.max(0.05, 170.0 * volume);
            double frontal = w * h * 0.75;
            if (entity instanceof net.minecraft.world.entity.item.ItemEntity) {
                mass = 0.4;
                frontal = 0.06;
            } else if (entity instanceof net.minecraft.world.entity.ExperienceOrb) {
                mass = 0.02;
                frontal = 0.01;
            } else if (entity instanceof net.minecraft.world.entity.item.PrimedTnt) {
                mass = 45.0;
                frontal = 0.8;
            } else if (entity instanceof net.minecraft.world.entity.item.FallingBlockEntity) {
                mass = 60.0;
                frontal = 0.9;
            }
            spec = new Spec(mass, frontal);
        }
        // A tumbling body presents, on average, a little less than its broadside to vertical flow.
        double plan = Math.max(spec.frontalArea() * 0.62, w * w * 0.8);
        return new Aerodynamics.Body(spec.mass(), spec.frontalArea(), plan, 1.05);
    }
}
