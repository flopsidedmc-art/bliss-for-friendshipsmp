package dev.soulbound;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Blur clones as Citizens NPCs (abilities.blur.clone-type: citizens): a real player model that every client version
 * and ViaVersion know, wearing your own skin (taken from your profile, so nothing is looked up online). Citizens is
 * optional and not compiled against: everything is reached by reflection, in an in-memory NPC registry (nothing saved
 * to Citizens' files). Any failure returns null, and BlurClones uses the armour stand instead.
 */
final class CitizensClone {
    private CitizensClone() {}

    private static Object registry;
    private static final Map<UUID, Object> npcs = new HashMap<>(); // clone entity -> its NPC

    static boolean available() {
        Plugin c = Bukkit.getPluginManager().getPlugin("Citizens");
        return c != null && c.isEnabled();
    }

    private static Class<?> cls(String name) throws ClassNotFoundException {
        Plugin c = Bukkit.getPluginManager().getPlugin("Citizens");
        return Class.forName(name, true, c.getClass().getClassLoader());
    }

    private static Object registry() throws Exception {
        if (registry != null) return registry;
        Class<?> api = cls("net.citizensnpcs.api.CitizensAPI");
        registry = api.getMethod("createInMemoryNPCRegistry", String.class).invoke(null, "soulbound-blur");
        return registry;
    }

    /** A player NPC of {@code owner} at {@code at}, or null. Throws nothing: the caller logs a null. */
    static LivingEntity spawn(Player owner, Location at) throws Exception {
        if (!available()) return null;
        Object reg = registry();
        Object npc = cls("net.citizensnpcs.api.npc.NPCRegistry").getMethod("createNPC", EntityType.class, String.class).invoke(reg, EntityType.PLAYER, owner.getName());
        Class<?> npcClass = cls("net.citizensnpcs.api.npc.NPC");
        try { // your own skin, from your profile: no lookup, so it shows on a clone that lives 8 ticks
            for (var prop : owner.getPlayerProfile().getProperties()) {
                if (!"textures".equals(prop.getName())) continue;
                Class<?> skin = cls("net.citizensnpcs.trait.SkinTrait");
                Object trait = npcClass.getMethod("getOrAddTrait", Class.class).invoke(npc, skin);
                skin.getMethod("setSkinPersistent", String.class, String.class, String.class).invoke(trait, owner.getName(), prop.getSignature(), prop.getValue());
            }
        } catch (ReflectiveOperationException ignored) { } // an older Citizens without SkinTrait: its own skin lookup
        try { // the diamond sword through Citizens' own equipment, so it isn't reset
            Class<?> eqTrait = cls("net.citizensnpcs.api.trait.trait.Equipment");
            Object eq = npcClass.getMethod("getOrAddTrait", Class.class).invoke(npc, eqTrait);
            Class<?> slot = cls("net.citizensnpcs.api.trait.trait.Equipment$EquipmentSlot");
            @SuppressWarnings({"unchecked", "rawtypes"}) Object hand = Enum.valueOf((Class) slot, "HAND");
            eqTrait.getMethod("set", slot, org.bukkit.inventory.ItemStack.class).invoke(eq, hand, new org.bukkit.inventory.ItemStack(org.bukkit.Material.DIAMOND_SWORD));
        } catch (ReflectiveOperationException | RuntimeException ignored) { } // BlurClones.dress sets it on the entity too
        Object data = npcClass.getMethod("data").invoke(npc);
        Method set = cls("net.citizensnpcs.api.npc.MetadataStore").getMethod("set", String.class, Object.class);
        set.invoke(data, "nameplate-visible", false);
        set.invoke(data, "should-save", false);
        boolean ok = (boolean) npcClass.getMethod("spawn", Location.class).invoke(npc, at);
        Entity e = (Entity) npcClass.getMethod("getEntity").invoke(npc);
        if (!ok || !(e instanceof LivingEntity le)) { destroy(npc); return null; }
        npcs.put(le.getUniqueId(), npc);
        return le;
    }

    /** Gone: the NPC is destroyed (its entity with it). True if it was a Citizens clone. */
    static boolean remove(Entity e) {
        Object npc = npcs.remove(e.getUniqueId());
        if (npc == null) return false;
        destroy(npc);
        return true;
    }

    private static void destroy(Object npc) {
        try { cls("net.citizensnpcs.api.npc.NPC").getMethod("destroy").invoke(npc); } catch (ReflectiveOperationException | RuntimeException ignored) { }
    }
}
