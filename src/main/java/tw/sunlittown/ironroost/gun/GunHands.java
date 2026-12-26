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

    /**
     * {@link #take}, then the off hand ({@link #syncOffHand}), then the view follows (a zoom ends with the gun leaving the
     * hand, and when the player starts dual wielding).
     */
    GunsCore.Held inHandAt(Player p, int slot) {
        GunsCore.Held held = take(p, Hand.MAIN, slot);
        GunHolder h = core.holder(p);
        if (syncOffHand(p, held) != null && h.zooming()) {
            core.scoping().zoomOut(p, h); // two guns can't be aimed
        }
        core.scoping().sync(p, h);
        return held;
    }

    /**
     * The gun in the off hand while the player dual wields, taken in hand like the main hand's: both hands hold
     * guns whose files allow it ({@code dual-wield: true}) and {@code guns.dual-wield.enabled} is on. Otherwise the off
     * hand's gun is let go (written back) and null is returned: a gun alone in the off hand does nothing.
     */
    private GunsCore.Held syncOffHand(Player p, GunsCore.Held main) {
        GunHolder mainHand = core.holder(p);
        GunType offType = core.port().held(p, Hand.OFF).map(s -> core.registry().get(s.typeId())).orElse(null);
        // both guns must allow it and the player may use both (design note): otherwise the main hand's gun keeps all
        // its keys, its scope included, instead of losing the left click to a gun that can't fire
        boolean dual = main != null && core.settings().dualWield() && DualWieldSpec.allows(main.type())
                && DualWieldSpec.allows(offType) && mayUse(p, main.type()) && mayUse(p, offType);
        if (!dual) {
            GunHolder off = mainHand.offHandIfAny();
            if (off != null && off.holding()) {
                core.states().clearState(p, off);
                writeBack(p);
                off.unequip();
            }
            return null;
        }
        boolean was = mainHand.offHandIfAny() != null && mainHand.offHandIfAny().holding();
        GunsCore.Held off = take(p, Hand.OFF, GunPort.OFF_HAND_SLOT);
        if (off != null && !was) {
            p.sendActionBar(core.lang().message("gun.dual.started", "main", core.name(main.type()), "off", core.name(off.type())));
        }
        return off;
    }

    /** True if the player holds a gun in each hand and both count, as last looked at. */
    public boolean dualWielding(Player p) {
        GunHolder h = core.holderIfAny(p.getUniqueId());
        GunHolder off = h == null ? null : h.offHandIfAny();
        return off != null && off.holding() && h.holding();
    }

    /** The gun in the hand {@code h} is for, as {@link #inHand} finds it (the off hand's only while dual wielding). */
    public GunsCore.Held inHandOf(Player p, GunHolder h) {
        GunsCore.Held main = inHand(p);
        if (h.hand() == Hand.MAIN) {
            return main;
        }
        GunHolder off = core.holder(p).offHandIfAny();
        return main != null && off != null && off.holding() ? take(p, Hand.OFF, GunPort.OFF_HAND_SLOT) : null;
    }

    GunsCore.Held take(Player p, Hand hand, int slot) {
        GunPort port = core.port();
        Optional<GunStack> raw = port.at(p, slot);
        GunHolder h = hand == Hand.MAIN ? core.holder(p) : core.holder(p).offHand();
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
        GunHolder off = h.offHandIfAny();
        if (off != null && onItem.gunId().equals(off.gunId())) {
            off.unequip();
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
        if (h.offHandIfAny() != null) {
            h.offHandIfAny().unequip();
        }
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
            long last = Long.MIN_VALUE;
            boolean busy = false;
            for (GunHolder hand : h.hands()) { // both hands while dual wielding
                busy |= hand.firing() || hand.burstLeft() > 0;
                last = Math.max(last, hand.lastShotTick());
            }
            if (busy) {
                continue;
            }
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
        for (GunHolder hand : h.hands()) { // the hand holding it first, the off hand's too
            if (s.gunId().equals(hand.gunId()) && hand.slot() >= 0
                    && core.port().at(p, hand.slot()).map(onItem -> onItem.gunId().equals(s.gunId())).orElse(false)) {
                return core.port().write(p, hand.slot(), s);
            }
        }
        return core.port().writeBack(p, s);
    }
}
