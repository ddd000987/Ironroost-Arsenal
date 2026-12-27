package tw.sunlittown.ironroost.gun;

import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import tw.sunlittown.turrets.rule.RulesConfig;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** The guns players hold: taking one in hand, keeping its rounds in memory and writing them back to its item. */
public final class GunHands {

    /** Ticks a region lookup stays good for a player who stays put (a region may be edited meanwhile). */
    private static final int REGION_TICKS = 10;

    /** What the last region lookup for a player said. */
    private record RegionSeen(Set<String> regions, Location at, long until, boolean inside) {
    }

    private final GunsCore core;
    private final GunIdentities identities = new GunIdentities();
    private final Map<UUID, RegionSeen> regionSeen = new HashMap<>();

    GunHands(GunsCore core) {
        this.core = core;
    }

    /** The player left: their claims on gun ids are dropped. */
    void forget(UUID player) {
        identities.forget(player);
        regionSeen.remove(player);
    }

    /**
     * The gun in the player's main hand, as kept in memory (newer than its item between shots), or null if they hold no
     * gun of a known type. Taking a gun in hand is noticed here: the gun before is written back, a copied id is replaced
     * and the item is made to fit its type as it is now.
     */
    public GunsCore.Held inHand(Player p) {
        return inHandAt(p, core.port().slot(p, Hand.MAIN));
    }

    /** {@link #take}, then the view follows (a zoom ends with the gun leaving the hand). */
    GunsCore.Held inHandAt(Player p, int slot) {
        GunsCore.Held held = take(p, slot);
        core.scoping().sync(p, core.holder(p));
        return held;
    }

    private GunsCore.Held take(Player p, int slot) {
        GunPort port = core.port();
        Optional<GunStack> raw = port.at(p, slot);
        GunHolder h = core.holder(p);
        GunType type = raw.map(s -> core.registry().get(s.typeId())).orElse(null);
        if (raw.isEmpty() || type == null) {
            if (h.holding()) {
                core.states().clearState(p, h);
                writeBack(p);
                h.unequip();
            }
            return null;
        }
        GunStack item = raw.get();
        if (h.holding() && item.gunId().equals(h.gunId()) && h.slot() == slot) {
            GunStack now = newest(h, item);
            GunStack fitted = type.fit(now);
            if (fitted != now) {
                port.write(p, slot, fitted);
                h.remember(fitted, false);
            } else if (!now.equals(h.current())) {
                h.remember(now, !now.equals(item)); // the item changed under memory: the item (or fewer rounds) wins
            }
            return new GunsCore.Held(h, type, fitted, slot);
        }
        if (h.holding()) {
            core.states().clearState(p, h);
            writeBack(p);
            h.unequip();
            // the write-back may have written this very gun (it was in the other hand, or memory held it unwritten):
            // read it again, or the item's count from before would win over memory's lower one
            item = port.at(p, slot).orElse(item);
        }
        GunIdentities.Place here = new GunIdentities.Place(p.getUniqueId(), slot);
        UUID id = item.gunId();
        GunStack base = newest(h, item);
        boolean write = false;
        if (GunsCore.consumed(type)) {
            // a stack of grenades: every one shares the type's id and nothing is kept per item, so copies are harmless
            GunStack fitted = type.fit(base.gunId().equals(GunsCore.stackId(type)) ? base : base.withGunId(GunsCore.stackId(type)));
            if (fitted != item) {
                port.write(p, slot, fitted);
            }
            h.equip(fitted, slot, core.clock().now(), false);
            return new GunsCore.Held(h, type, fitted, slot);
        }
        if (!identities.mayKeep(id, here, place -> stillThere(place, id))) {
            base = base.withGunId(UUID.randomUUID());
            write = true;
        }
        GunStack fitted = type.fit(base);
        if (write || fitted != base) {
            port.write(p, slot, fitted);
        }
        identities.claim(fitted.gunId(), here);
        h.equip(fitted, slot, core.clock().now(), !fitted.equals(port.at(p, slot).orElse(null)));
        return new GunsCore.Held(h, type, fitted, slot);
    }

    /**
     * The gun as it is now, from its item and what memory holds for its id. Memory is newer than the item only while it
     * holds rounds not yet written back; even then it may only ever have fewer rounds and less wear than the item (shots
     * only take away, and everything that adds, like a finished reload, is written at once). Anything else means the
     * item changed somewhere memory didn't see (it was put in a chest and used by another player, an admin edited it):
     * the item wins. So taking a gun in hand can lose rounds, never gain them.
     */
    private static GunStack newest(GunHolder h, GunStack item) {
        GunStack cached = h.cached(item.gunId());
        if (cached == null || !h.unwritten(item.gunId()) || cached.equals(item)) {
            return item;
        }
        if (!cached.typeId().equals(item.typeId()) || !cached.ammoId().equals(item.ammoId())) {
            return item; // not the same loaded gun any more: memory's rounds can't be counted on it
        }
        GunStack lower = cached.withMagazine(Math.min(cached.magazine(), item.magazine()))
                .withDurability(Math.min(cached.durability(), item.durability()));
        // nor more paid-for rounds than either says: what may come back as items only ever shrinks too
        int paid = Math.min(lower.paidRounds(), Math.min(cached.paidRounds(), item.paidRounds()));
        return lower.withFreeRounds(lower.magazine() - paid);
    }

    private boolean stillThere(GunIdentities.Place place, UUID id) {
        Player q = core.platform().player(place.player());
        return q != null && core.port().at(q, place.slot()).map(s -> s.gunId().equals(id)).orElse(false);
    }

    /** The type of the gun in the main hand, or null. Cheap: doesn't take the gun in hand. */
    public GunType typeInHand(Player p) {
        return core.port().held(p, Hand.MAIN).map(s -> core.registry().get(s.typeId())).orElse(null);
    }

    /** True if {@code p} may use guns of this type (ironroost.arsenal.gun.use, and the type's own or .all, not set false). */
    public boolean mayUse(Player p, GunType type) {
        String own = type.permission();
        return p.hasPermission(GunsCore.PERM_USE) && (p.hasPermission(own) || p.hasPermission(GunsCore.PERM_TYPE_ALL))
                && !(p.isPermissionSet(own) && !p.hasPermission(own));
    }

    /**
     * Why this player can't use any gun where they stand (the message to send), or null if they can: config.yml
     * {@code guns.worlds} and {@code no-use-regions.guns}.
     */
    String placeRefusal(Player p) {
        RulesConfig rules = core.turrets().rules().config();
        Location at = p.getLocation();
        if (at.getWorld() != null && !rules.gunWorlds().allows(at.getWorld().getName())
                && !p.hasPermission(GunsCore.PERM_BYPASS_WORLD)) {
            return "gun.blocked-world";
        }
        Set<String> regions = rules.noUse().guns();
        return !regions.isEmpty() && !p.hasPermission(GunsCore.PERM_BYPASS_REGION) && inRegion(p.getUniqueId(), regions, at)
                ? "gun.blocked-region" : null;
    }

    /** A region lookup, kept while the player stays on the block: automatic fire asks many times a second. */
    private boolean inRegion(UUID player, Set<String> regions, Location at) {
        long now = core.clock().now();
        RegionSeen last = regionSeen.get(player);
        if (last == null || last.regions() != regions || now >= last.until() || !sameBlock(last.at(), at)) {
            last = new RegionSeen(regions, at, now + REGION_TICKS, core.turrets().protection().inRegion(regions, at));
            regionSeen.put(player, last);
        }
        return last.inside();
    }

    private static boolean sameBlock(Location a, Location b) {
        return a.getBlockX() == b.getBlockX() && a.getBlockY() == b.getBlockY() && a.getBlockZ() == b.getBlockZ()
                && Objects.equals(a.getWorld(), b.getWorld());
    }

    /** A gun item leaves the player (dropped, put in a chest): the newest magazine goes onto it, and memory forgets it. */
    public void released(Player p, ItemStack item, GunStack onItem) {
        GunHolder h = core.holderIfAny(p.getUniqueId());
        if (h == null) {
            return;
        }
        GunStack newest = newest(h, onItem);
        if (!newest.equals(onItem)) {
            core.port().rewrite(item, newest);
        }
        core.states().clearStateOn(item, onItem);
        if (onItem.gunId().equals(h.gunId())) {
            h.unequip();
            core.scoping().sync(p, h);
        }
        h.forget(onItem.gunId());
    }

    /** The player died: magazines are written to the items about to drop, then to the ones kept. */
    public void died(Player p, List<ItemStack> drops) {
        GunHolder h = core.holderIfAny(p.getUniqueId());
        if (h == null) {
            return;
        }
        List<UUID> dropped = new ArrayList<>();
        for (ItemStack item : drops) {
            core.port().read(item).ifPresent(r -> {
                GunStack newest = newest(h, r.stack());
                if (!newest.equals(r.stack())) {
                    core.port().rewrite(item, newest);
                }
                core.states().clearStateOn(item, r.stack());
                if (h.unwritten(newest.gunId())) {
                    h.remember(newest, true); // what the inventory's item gets below: the same as the dropped one
                }
                dropped.add(r.stack().gunId());
            });
        }
        core.states().clearStates(p); // a gun that stays (keepInventory, a grave plugin) keeps no state model either
        // the inventory too, before memory forgets the dropped guns: a grave plugin may take the items from there
        writeBack(p);
        dropped.forEach(h::forget);
        h.unequip();
        core.scoping().end(p, h);
    }

    /**
     * A creative-mode inventory action put {@code item} on the cursor or in a slot. In creative mode the middle click
     * copies an item whole, id included, so a gun coming this way gets a new id. Returns true if the item
     * was changed.
     */
    public boolean creativeItem(Player p, ItemStack item) {
        Optional<GunItemData.Read> read = core.port().read(item);
        if (read.isEmpty()) {
            return false;
        }
        GunStack s = read.get().stack();
        if (GunsCore.consumed(core.registry().get(s.typeId()))) {
            return false; // grenades share one id per type and keep nothing of their own
        }
        GunHolder h = core.holderIfAny(p.getUniqueId());
        GunStack newest = h == null ? s : newest(h, s);
        core.port().rewrite(item, newest.withGunId(UUID.randomUUID()));
        return true;
    }

    /**
     * Writes back the magazines of players who stopped firing {@code write-back-idle-ticks} ago: shots only
     * changed memory, so a gun left alone is written once. A gun that couldn't be found is tried again a write-back
     * interval later.
     */
    void writeBackIdle(long now) {
        int idle = core.settings().writeBackIdleTicks();
        for (Player p : core.platform().onlinePlayers()) {
            GunHolder h = core.holderIfAny(p.getUniqueId());
            if (h == null || !h.hasUnwritten()) {
                continue;
            }
            if (h.firing() || h.burstLeft() > 0) {
                continue;
            }
            long last = h.lastShotTick();
            long since = last == Long.MIN_VALUE ? idle : now - last;
            if (since >= idle && (since - idle) % idle == 0) {
                writeBack(p);
            }
        }
    }

    /** Writes every magazine of the player kept in memory that differs from its item back onto the item. */
    public void writeBack(Player p) {
        GunHolder h = core.holderIfAny(p.getUniqueId());
        if (h == null) {
            return;
        }
        for (GunStack s : h.takeUnwritten()) {
            if (!writeOnto(p, h, s)) {
                // not in the inventory now (on the cursor, in the crafting grid, given away): memory keeps the lower count,
                // which is used if the gun comes back into this player's hand (see newest), so its item can't gain rounds
                h.remember(s, true);
            }
        }
        h.trim();
    }

    /** Writes a gun onto its item: the slot it is held in first (a copy elsewhere with the same id must not get it). */
    private boolean writeOnto(Player p, GunHolder h, GunStack s) {
        if (s.gunId().equals(h.gunId()) && h.slot() >= 0
                && core.port().at(p, h.slot()).map(onItem -> onItem.gunId().equals(s.gunId())).orElse(false)) {
            return core.port().write(p, h.slot(), s);
        }
        return core.port().writeBack(p, s);
    }
}
