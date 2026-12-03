package dev.soulbound;

import net.citizensnpcs.api.CitizensAPI;
import net.citizensnpcs.api.npc.NPC;
import net.citizensnpcs.api.npc.NPCRegistry;
import net.citizensnpcs.api.trait.trait.Equipment;
import net.citizensnpcs.trait.SkinTrait;
import net.citizensnpcs.util.PlayerAnimation;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Blur clones as Citizens player NPCs (abilities.blur.clone-type: citizens), compiled against Citizens 2.0.44 (build
 * 4278). A real player model every client version and ViaVersion know, with the caster's own skin (from their profile,
 * no web lookup), the diamond sword through the Equipment trait, no nameplate, no collisions, no pathing, protected.
 * NPCs live in an in-memory registry, so nothing is written to Citizens' saves.yml; each is destroyed and deregistered
 * when its clone goes (BlurClones' clone-ticks), on plugin disable and on any failure.
 * This is the only class that touches Citizens: BlurClones only calls it while the Citizens plugin is enabled, so the
 * plugin starts without Citizens with no NoClassDefFoundError.
 */
final class CitizensClone {
    private CitizensClone() {}

    private static NPCRegistry registry;
    private static final Map<UUID, NPC> npcs = new HashMap<>(); // clone entity -> its NPC

    private static NPCRegistry registry() {
        if (registry == null) registry = CitizensAPI.createInMemoryNPCRegistry("soulbound-blur");
        return registry;
    }

    /** A player NPC of {@code owner} at {@code at}, or null; any failure destroys what was made and is thrown for BlurClones to log. */
    static LivingEntity spawn(Player owner, Location at) {
        NPC npc = registry().createNPC(EntityType.PLAYER, owner.getName());
        try {
            for (var prop : owner.getPlayerProfile().getProperties()) { // your own skin, no lookup: it shows on a clone that lives 8 ticks
                if ("textures".equals(prop.getName()) && prop.getSignature() != null)
                    npc.getOrAddTrait(SkinTrait.class).setSkinPersistent(owner.getName(), prop.getSignature(), prop.getValue());
            }
            npc.getOrAddTrait(Equipment.class).set(Equipment.EquipmentSlot.HAND, new ItemStack(Material.DIAMOND_SWORD));
            npc.data().set(NPC.Metadata.NAMEPLATE_VISIBLE, false);
            npc.data().set(NPC.Metadata.COLLIDABLE, false);
            npc.data().set(NPC.Metadata.SHOULD_SAVE, false);
            npc.data().set(NPC.Metadata.SILENT, true);
            npc.setUseMinecraftAI(false);
            npc.setProtected(true);
            if (!npc.spawn(at) || !(npc.getEntity() instanceof LivingEntity le)) { destroy(npc); return null; }
            npc.getNavigator().cancelNavigation();
            npcs.put(le.getUniqueId(), npc);
            return le;
        } catch (RuntimeException ex) {
            destroy(npc);
            throw ex;
        }
    }

    /** The swing (a real arm swing seen by everyone nearby). */
    static void swing(LivingEntity clone) {
        if (clone instanceof Player p) PlayerAnimation.ARM_SWING.play(p);
        else clone.swingMainHand();
    }

    /** Gone: destroyed and deregistered. True if it was a Citizens clone. */
    static boolean remove(Entity e) {
        NPC npc = npcs.remove(e.getUniqueId());
        if (npc == null) return false;
        destroy(npc);
        return true;
    }

    private static void destroy(NPC npc) {
        try {
            npc.destroy();
            if (registry != null) registry.deregister(npc);
        } catch (RuntimeException ignored) { } // already gone
    }

    /** Plugin disable: every clone NPC destroyed, the registry emptied. */
    static void shutdown() {
        for (NPC npc : npcs.values()) destroy(npc);
        npcs.clear();
        if (registry != null) {
            try { registry.deregisterAll(); } catch (RuntimeException ignored) { }
        }
    }
}
