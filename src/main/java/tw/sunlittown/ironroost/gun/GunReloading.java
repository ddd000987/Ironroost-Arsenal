package tw.sunlittown.ironroost.gun;

import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import tw.sunlittown.ironroost.ammo.AmmoCatalog;
import tw.sunlittown.ironroost.ammo.AmmoItem;
import tw.sunlittown.ironroost.gun.reload.ActionSpec;
import tw.sunlittown.ironroost.gun.reload.ActionType;
import tw.sunlittown.ironroost.gun.reload.AmmoPouch;
import tw.sunlittown.ironroost.gun.reload.ReloadJob;
import tw.sunlittown.ironroost.gun.reload.ReloadPhase;
import tw.sunlittown.ironroost.gun.reload.ReloadPlan;

import java.util.ArrayList;
import java.util.List;

/**
 * Reloading, switching ammo and working the gun's action, rewritten from WeaponMechanics'
 * {@code ReloadHandler}, {@code AmmoConfig}, {@code ItemAmmo}, {@code MoneyAmmo} and {@code FirearmAction} (MIT, see
 * NOTICE) onto Ironroost-Arsenal's shared ammo kinds.
 *
 * <p>How rounds move, so that a magazine can only lose them, never gain them:
 * <ul>
 *   <li>A reload takes its items (or money) at the end of each load step, in one tick: first the items, then the gun
 *       item is written with the new count, and only then does memory count it ({@link GunHolder#remember} unchanged).
 *       If the write fails (the gun is gone) the items go back. A reload stopped before a step ends has taken nothing for
 *       that step, so there is nothing to give back.</li>
 *   <li>Switching ammo writes the emptied magazine to the item first; only then are the old rounds given back as whole
 *       items (rounded down).</li>
 *   <li>A gun's action (open or closed) lives in memory only. Losing it (a restart) only means a closed action; it
 *       never holds rounds.</li>
 * </ul>
 */
public final class GunReloading {

    /** What pressing the reload key did. */
    public enum Start { STARTED, BUSY, FULL, NO_AMMO, NO_MONEY, NO_ECONOMY, NO_ROOM, CANCELLED }

    /** Below this, two amounts of money count as the same (economies round to cents). */
    private static final double PRICE_SLACK = 1e-6;

    private final GunsCore core;
    private final AmmoPouch pouch;

    GunReloading(GunsCore core, AmmoPouch pouch) {
        this.core = core;
        this.pouch = pouch;
    }

    /** Where ammo comes from. */
    public AmmoPouch pouch() {
        return pouch;
    }

    private AmmoCatalog catalog() {
        return core.turrets().ammo().catalog();
    }

    // ------------------------------------------------------------------ the reload key

    /** The reload key with this gun in hand ({@link GunAction#RELOAD}). */
    void reload(GunUse use) {
        start(use.player(), use.holder(), use.type(), use.stack(), use.tick());
    }

    /** Starts a reload of the gun in hand, telling the player why not when it can't. */
    public Start start(Player p, GunHolder h, GunType type, GunStack stack, long now) {
        ReloadSpec r = type.reload();
        if (h.job() != null) {
            return Start.BUSY;
        }
        int room = r.magazine() - stack.magazine();
        if (room <= 0) {
            bar(p, "gun.reload.full");
            return Start.FULL;
        }
        String ammoId = "";
        if (r.needsAmmo()) {
            boolean boxed = pouch.infiniteBox(p);
            AmmoItem kind = boxed ? boxKind(r, stack) : loadable(p, r, stack);
            if (kind == null) {
                AmmoItem wanted = catalog().get(stack.ammoId());
                if (wanted == null || r.mixAmmo()) {
                    bar(p, "gun.reload.no-ammo-any");
                } else if (r.ammoPerShot() > 1 && pouch.count(p, wanted) > 0) {
                    bar(p, "gun.reload.not-enough", "amount", AmmoLot.of(r, wanted).items(), "ammo", ammoName(wanted));
                } else {
                    bar(p, "gun.reload.no-ammo", "ammo", ammoName(wanted));
                }
                return Start.NO_AMMO;
            }
            if (!boxed && AmmoLot.of(r, kind).rounds() > room) {
                bar(p, "gun.reload.no-room", "ammo", ammoName(kind));
                return Start.NO_ROOM;
            }
            ammoId = kind.id();
        } else if (r.money()) {
            if (!pouch.economy()) {
                bar(p, "gun.reload.no-economy");
                return Start.NO_ECONOMY;
            }
            if (pouch.balance(p) < pouch.price(r.moneyPerRound())) {
                bar(p, "gun.reload.no-money", "price", pouch.format(pouch.price(r.moneyPerRound())));
                return Start.NO_MONEY;
            }
        }
        if (core.platform().callEvent(new tw.sunlittown.ironroost.api.event.GunReloadEvent(p, core.view(type, stack, false),
                ammoId)).isCancelled()) {
            return Start.CANCELLED; // another plugin said no: nothing is taken or loaded
        }
        ReloadJob job = new ReloadJob(stack.gunId(), ReloadJob.Kind.RELOAD,
                ReloadPlan.phases(r.action().type(), h.actionOpen(stack.gunId()), stack.magazine() == 0), ammoId,
                r.stepwise());
        h.setJob(job);
        h.setFiring(false);
        h.setBurst(0, 0);
        core.scoping().zoomOut(p, h); // a reload ends the zoom (WeaponMechanics' ReloadHandler)
        h.setReloading(true, now, now + estimate(r, room));
        play(p, type, "reload-start", effects(type).start());
        if (stack.magazine() == 0) {
            p.sendActionBar(Component.empty()); // "it is empty" goes away; the item's bar shows the rest
        }
        begin(p, h, type, job, now);
        return Start.STARTED;
    }

    /**
     * The ammo kind a reload loads: the one in the magazine while it holds rounds (kinds can't be mixed); with an empty
     * magazine the chosen kind if the player has it, else the first other kind of the list they carry (WeaponMechanics
     * switches the same way). A gun that mixes its kinds takes any of them at any time. Null if they carry none.
     */
    private AmmoItem loadable(Player p, ReloadSpec r, GunStack stack) {
        List<String> order = new ArrayList<>();
        order.add(stack.ammoId());
        if (stack.magazine() == 0 || r.mixAmmo()) {
            for (String id : r.ammo()) {
                if (!order.contains(id)) {
                    order.add(id);
                }
            }
        }
        for (String id : order) {
            AmmoItem kind = catalog().get(id);
            if (kind != null && r.ammo().contains(id) && pouch.count(p, kind) >= AmmoLot.of(r, kind).items()) {
                return kind;
            }
        }
        return null;
    }

    /**
     * The kind a reload from an infinite ammo box loads: the one chosen or in the magazine, else (with an empty
     * magazine) the first of the gun's list ammo.yml has.
     */
    private AmmoItem boxKind(ReloadSpec r, GunStack stack) {
        AmmoItem chosen = r.ammo().contains(stack.ammoId()) ? catalog().get(stack.ammoId()) : null;
        if (chosen != null || stack.magazine() > 0 && !r.mixAmmo()) {
            return chosen;
        }
        return r.ammo().stream().map(catalog()::get).filter(java.util.Objects::nonNull).findFirst().orElse(null);
    }

    private static long estimate(ReloadSpec r, int room) {
        ActionSpec a = r.action();
        long loads = r.stepwise() ? (room + r.roundsPerLoad() - 1) / r.roundsPerLoad() : 1;
        return loads * r.durationTicks() + a.openTicks() + a.closeTicks();
    }

    // ------------------------------------------------------------------ every tick

    /** Moves every reload and action under way on by one tick; a reload of a gun no longer in hand ends. */
    void tick(Iterable<? extends Player> online, long now) {
        for (Player p : online) {
            GunHolder mainHand = core.holderIfAny(p.getUniqueId());
            if (mainHand == null) {
                continue;
            }
            for (GunHolder h : mainHand.hands()) { // each hand reloads its own gun while dual wielding
                if (h.job() == null) {
                    continue;
                }
                GunType type = h.holding() && h.job().gunId().equals(h.gunId()) ? core.registry().get(h.typeId()) : null;
                if (type == null || GunFiring.out(p)
                        || h.job().kind() == ReloadJob.Kind.RELOAD && core.hands().placeRefusal(p) != null) {
                    end(h); // walked into a place without guns: nothing more is loaded
                    continue;
                }
                advance(p, h, type, now);
            }
        }
    }

    /** Ends what is under way without finishing it (nothing is owed: only finished load steps counted). */
    void end(GunHolder h) {
        h.setJob(null);
        h.setReloading(false, 0);
    }

    private void begin(Player p, GunHolder h, GunType type, ReloadJob job, long now) {
        startPhase(p, h, type, job, job.next(now, type.reload().action(), type.reload().durationTicks()));
        advance(p, h, type, now);
    }

    private void startPhase(Player p, GunHolder h, GunType type, ReloadJob job, ReloadPhase phase) {
        if (phase == ReloadPhase.OPEN) {
            h.setActionOpen(job.gunId(), true);
            play(p, type, "action-open", effects(type).open());
        } else if (phase == ReloadPhase.CLOSE) {
            play(p, type, "action-close", effects(type).close());
        }
    }

    private void advance(Player p, GunHolder h, GunType type, long now) {
        ReloadSpec r = type.reload();
        ReloadJob job = h.job();
        while (job != null && h.job() == job && now >= job.phaseEnds()) {
            ReloadPhase done = job.current();
            if (done == ReloadPhase.CLOSE) {
                h.setActionOpen(job.gunId(), false);
            } else if (done == ReloadPhase.LOAD) {
                int added = loadStep(p, h, type, job);
                if (added < 0) {
                    end(h);
                    return;
                }
                job.addLoaded(added);
                GunStack now2 = h.current();
                boolean more = added > 0 && job.stepwise() && now2 != null && now2.magazine() < r.magazine()
                        && canLoadMore(p, r, job);
                if (more) {
                    job.loadAgain();
                } else {
                    if (job.loaded() == 0) {
                        AmmoItem kind = catalog().get(job.ammoId());
                        if (kind != null && r.mixAmmo()) {
                            bar(p, "gun.reload.no-ammo-any");
                        } else if (kind != null) {
                            bar(p, "gun.reload.no-ammo", "ammo", ammoName(kind)); // it was taken out meanwhile
                        } else if (r.money()) {
                            bar(p, "gun.reload.no-money", "price", pouch.format(pouch.price(r.moneyPerRound())));
                        }
                    }
                    job.stopLoading();
                }
            }
            ReloadPhase next = job.next(now, r.action(), r.durationTicks());
            if (next == null) {
                finish(p, h, type, job);
                return;
            }
            startPhase(p, h, type, job, next);
        }
    }

    private boolean canLoadMore(Player p, ReloadSpec r, ReloadJob job) {
        if (r.needsAmmo()) {
            return pouch.infiniteBox(p) || (r.mixAmmo() ? r.ammo() : List.of(job.ammoId())).stream().map(catalog()::get)
                    .anyMatch(kind -> kind != null && pouch.count(p, kind) >= AmmoLot.of(r, kind).items());
        }
        return !r.money() || pouch.balance(p) >= pouch.price(r.moneyPerRound());
    }

    private void finish(Player p, GunHolder h, GunType type, ReloadJob job) {
        end(h);
        if (job.kind() == ReloadJob.Kind.RELOAD) {
            GunStack s = h.current();
            if (job.loaded() > 0 && s != null) {
                play(p, type, "reload-finish", effects(type).finish());
            }
        }
    }

    /**
     * One load step: takes the ammo (or money), writes the gun item with the new count, then lets memory count it.
     * A gun that mixes its kinds goes on with the other kinds when the first runs out. Returns the rounds put in, 0 if
     * there was nothing to put in, -1 if the gun is gone (nothing more was kept).
     */
    private int loadStep(Player p, GunHolder h, GunType type, ReloadJob job) {
        ReloadSpec r = type.reload();
        int most = r.stepwise() ? r.roundsPerLoad() : r.magazine();
        int loaded = loadKind(p, h, job, job.ammoId(), most);
        if (r.mixAmmo()) {
            for (String id : r.ammo()) {
                if (loaded < 0 || loaded >= most) {
                    break;
                }
                if (!id.equals(job.ammoId())) {
                    int more = loadKind(p, h, job, id, most - loaded);
                    loaded = more < 0 ? -1 : loaded + more;
                }
            }
        }
        return loaded;
    }

    /** Loads up to {@code most} rounds of one kind (or for money); returns as {@link #loadStep}. */
    private int loadKind(Player p, GunHolder h, ReloadJob job, String ammoId, int most) {
        GunsCore.Held held = core.hands().inHandOf(p, h);
        if (held == null || !held.stack().gunId().equals(job.gunId())) {
            return -1;
        }
        GunStack s = held.stack();
        ReloadSpec r = held.type().reload();
        int room = r.magazine() - s.magazine();
        if (room <= 0) {
            return 0;
        }
        int want = Math.min(most, room);
        if (r.needsAmmo()) {
            return loadItems(p, h, held, ammoId, want);
        }
        if (r.money()) {
            return loadForMoney(p, h, held, want);
        }
        return commit(p, h, held.slot(), s.withMagazine(s.magazine() + want)) ? want : -1;
    }

    /** Loads up to {@code want} rounds of one kind from the player's items; returns as {@link #loadStep}. */
    private int loadItems(Player p, GunHolder h, GunsCore.Held held, String ammoId, int want) {
        GunStack s = held.stack();
        ReloadSpec r = held.type().reload();
        int room = r.magazine() - s.magazine();
        AmmoItem kind = catalog().get(ammoId);
        if (kind == null || !r.ammo().contains(kind.id())
                || (s.magazine() > 0 && !r.mixAmmo() && !kind.id().equals(s.ammoId()))) {
            return 0; // the magazine holds another kind now, and this gun doesn't mix them
        }
        if (pouch.infiniteBox(p)) {
            // free rounds: the switch-ammo key never turns them into items
            GunStack filled = s.withAmmo(kind.id()).withMagazine(s.magazine() + want)
                    .withFreeRounds(s.freeRounds() + want);
            return commit(p, h, held.slot(), filled) ? want : -1;
        }
        AmmoLot lot = AmmoLot.of(r, kind);
        long lots = want / lot.rounds();
        if (lot.items() > 1) {
            lots = Math.min(lots, pouch.count(p, kind) / lot.items());
        }
        if (lots <= 0) {
            return 0;
        }
        long taken = pouch.take(p, kind, lots * lot.items());
        long whole = taken / lot.items();
        if (taken > whole * lot.items()) {
            pouch.give(p, kind, taken - whole * lot.items());
        }
        if (whole <= 0) {
            return 0;
        }
        int add = (int) Math.min(room, whole * lot.rounds());
        if (!commit(p, h, held.slot(), s.withAmmo(kind.id()).withMagazine(s.magazine() + add))) {
            pouch.give(p, kind, whole * lot.items());
            return -1;
        }
        return add;
    }

    /** Loads up to {@code want} rounds paid for with money; returns as {@link #loadStep}. */
    private int loadForMoney(Player p, GunHolder h, GunsCore.Held held, int want) {
        GunStack s = held.stack();
        ReloadSpec r = held.type().reload();
        long afford = (long) Math.floor(pouch.balance(p) / r.moneyPerRound());
        int n = (int) Math.min(want, afford);
        if (n <= 0) {
            return 0;
        }
        double asked = pouch.price(n * r.moneyPerRound());
        while (asked > pouch.balance(p) && n > 1) {
            n--; // rounding up made the price more than they have: fewer rounds (whole amounts may take many off)
            asked = pouch.price(n * r.moneyPerRound());
        }
        double paid = pouch.takeMoney(p, asked);
        if (paid < 0) {
            return 0;
        }
        if (paid < asked - PRICE_SLACK) {
            // the economy took less than asked (it rounds amounts, or the balance fell meanwhile): load only the
            // rounds really paid for, and give back what is left over
            n = (int) Math.min(n, Math.floor((paid + PRICE_SLACK) / r.moneyPerRound()));
            double over = paid - pouch.price(n * r.moneyPerRound());
            if (n <= 0) {
                pouch.giveMoney(p, paid);
                return 0;
            }
            if (over > PRICE_SLACK) {
                pouch.giveMoney(p, over);
                paid -= over;
            }
        }
        if (!commit(p, h, held.slot(), s.withMagazine(s.magazine() + n))) {
            pouch.giveMoney(p, paid);
            return -1;
        }
        pouch.collected(paid); // into money.income-account, like the shops' money
        return n;
    }

    /** Writes a gun that gained rounds or changed ammo to its item first, then to memory. */
    private boolean commit(Player p, GunHolder h, int slot, GunStack next) {
        boolean written;
        try {
            written = core.port().write(p, slot, next);
        } catch (RuntimeException e) {
            written = false;
        }
        if (!written) {
            return false;
        }
        h.remember(next, false);
        return true;
    }

    // ------------------------------------------------------------------ shooting and the action

    /**
     * Asked before a shot: true if the gun can't fire now. A reload of a gun that loads a few rounds a step is stopped
     * instead (WeaponMechanics: shotguns can fire between shells); the shot then waits only for the action to close.
     * An action left open on a loaded gun is closed first.
     */
    boolean holdsFire(Player p, GunHolder h, GunType type, GunStack stack, long now) {
        ReloadJob job = h.job();
        if (job != null) {
            if (job.kind() == ReloadJob.Kind.RELOAD && job.stepwise() && stack.magazine() > 0) {
                job.stopLoading();
                if (job.current() == ReloadPhase.LOAD) {
                    ReloadPhase next = job.next(now, type.reload().action(), type.reload().durationTicks());
                    if (next == null) {
                        finish(p, h, type, job);
                        return false;
                    }
                    startPhase(p, h, type, job, next);
                    advance(p, h, type, now);
                }
                return h.job() != null;
            }
            return true;
        }
        if (h.reloading()) {
            return true;
        }
        if (h.actionOpen(stack.gunId()) && stack.magazine() > 0 && type.reload().action().type() != ActionType.NONE) {
            work(p, h, type, stack, List.of(ReloadPhase.CLOSE), now);
            return h.job() != null;
        }
        return false;
    }

    /**
     * After a shot (the round already taken): a slide or bolt locks open on the last round; a pump or lever is worked
     * every {@code action.frequency} shots while rounds are left (WeaponMechanics' shoot firearm actions).
     */
    void afterShot(Player p, GunHolder h, GunType type, long now) {
        GunStack s = h.current();
        ActionSpec a = type.reload().action();
        if (s == null || a.type() == ActionType.NONE || a.type() == ActionType.REVOLVER) {
            return;
        }
        if (s.magazine() == 0) {
            if (a.type() == ActionType.SLIDE || a.type() == ActionType.LEVER) {
                h.setActionOpen(s.gunId(), true);
            }
            return;
        }
        if (a.type().cyclesAfterShot() && h.countActionShot() % a.frequency() == 0) {
            h.resetActionShots();
            work(p, h, type, s, ReloadPlan.cycle(), now);
        }
    }

    private void work(Player p, GunHolder h, GunType type, GunStack s, List<ReloadPhase> phases, long now) {
        ReloadJob job = new ReloadJob(s.gunId(), ReloadJob.Kind.CYCLE, phases, s.ammoId(), false);
        h.setJob(job);
        ActionSpec a = type.reload().action();
        h.setReloading(true, now, now + a.openTicks() + a.closeTicks());
        begin(p, h, type, job, now);
    }

    // ------------------------------------------------------------------ the switch-ammo key

    /**
     * The switch-ammo key ({@link GunAction#SWITCH_AMMO}): the next kind of the gun's list. The magazine is emptied and
     * written to the item first; only then are its paid-for rounds given back as whole items of their kind (rounded
     * down). Free rounds ({@link GunStack#freeRounds()}) are lost.
     */
    void switchAmmo(GunUse use) {
        Player p = use.player();
        GunHolder h = use.holder();
        GunType type = use.type();
        ReloadSpec r = type.reload();
        if (h.job() != null) {
            return;
        }
        if (!r.needsAmmo() || r.ammo().size() < 2 || r.mixAmmo()) {
            return; // rounds of mixed kinds can't be told apart, so none could be given back as the item it was
        }
        GunStack s = use.stack();
        String next = nextKnownKind(r.ammo(), s.ammoId());
        if (next == null) {
            return; // the other kinds of the list aren't in ammo.yml (the owner removed them): nothing to switch to
        }
        AmmoItem old = catalog().get(s.ammoId());
        // only rounds paid for as items come back: the magazine a new gun came with is fired, not cashed out
        AmmoLot lot = old == null ? null : AmmoLot.of(r, old);
        long back = lot == null ? 0 : s.paidRounds() / lot.rounds() * lot.items();
        if (!commit(p, h, use.slot(), s.withAmmo(next).withMagazine(0))) {
            return;
        }
        if (back > 0) {
            pouch.give(p, old, back);
        }
        play(p, type, "ammo-switch", effects(type).ammoSwitch());
        AmmoItem kind = catalog().get(next);
        Component name = kind == null ? Component.text(next) : ammoName(kind);
        if (back > 0) {
            bar(p, "gun.reload.switched-back", "ammo", name, "amount", back, "old", ammoName(old));
        } else {
            bar(p, "gun.reload.switched", "ammo", name);
        }
    }

    /** The kind after {@code current} in the gun's list that ammo.yml has, or null if no other kind is there. */
    private String nextKnownKind(List<String> kinds, String current) {
        int at = kinds.indexOf(current);
        for (int i = 1; i <= kinds.size(); i++) {
            String id = kinds.get(Math.floorMod(at + i, kinds.size()));
            if (!id.equals(current) && catalog().get(id) != null) {
                return id;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ small things

    private ReloadEffects effects(GunType type) {
        ReloadEffects e = type.part(ReloadEffects.class);
        return e == null ? ReloadEffects.NONE : e;
    }

    private void play(Player p, GunType type, String effect, List<ShotEffects.Sound> sounds) {
        Location at = p.getLocation();
        if (at == null) {
            return;
        }
        core.sounds().sound(type, effect, at, sounds);
    }

    private void bar(Player p, String key, Object... placeholders) {
        p.sendActionBar(core.lang().message(key, placeholders));
    }

    private Component ammoName(AmmoItem kind) {
        return core.turrets().ammo().name(kind, core.lang());
    }

    /** The gun types loaded with money, while the server has no economy plugin to pay with (for /ars status). */
    public List<String> moneyGunsWithoutEconomy() {
        List<String> out = new ArrayList<>();
        if (!pouch.economy()) {
            for (GunType t : core.registry().types()) {
                if (t.reload().money()) {
                    out.add(t.id());
                }
            }
        }
        return out;
    }

    /** The name of the ammo kind this gun is set to, or empty for a gun that takes no ammo items. */
    public Component ammoInUse(GunType type, GunStack stack) {
        ReloadSpec r = type.reload();
        if (r.magazine() <= 0 || !r.needsAmmo() || r.ammo().isEmpty()) {
            return Component.empty();
        }
        AmmoItem kind = catalog().get(r.ammo().contains(stack.ammoId()) ? stack.ammoId() : r.ammo().getFirst());
        return kind == null ? Component.empty() : ammoName(kind);
    }

    /**
     * Reserve rounds the player carries for {@code type}/{@code stack} (loose items plus ammo bags).
     * Returns {@code -1} when reloads are free, paid with money, or backed by infinite ammo / infinite ammo box.
     */
    public int reserveRounds(Player p, GunType type, GunStack stack) {
        if (p == null || type == null || stack == null) {
            return 0;
        }
        ReloadSpec r = type.reload();
        if (r.magazine() <= 0 || !r.needsAmmo() || p.hasPermission(GunsCore.PERM_INFINITE) || pouch.infiniteBox(p)) {
            return -1;
        }
        long total = 0;
        if (r.mixAmmo()) {
            for (String id : r.ammo()) {
                AmmoItem kind = catalog().get(id);
                if (kind != null) {
                    AmmoLot lot = AmmoLot.of(r, kind);
                    total += (pouch.count(p, kind) / lot.items()) * lot.rounds();
                }
            }
        } else {
            String chosen = r.ammo().contains(stack.ammoId()) ? stack.ammoId() : (r.ammo().isEmpty() ? "" : r.ammo().getFirst());
            AmmoItem kind = catalog().get(chosen);
            if (kind != null) {
                AmmoLot lot = AmmoLot.of(r, kind);
                total = (pouch.count(p, kind) / lot.items()) * lot.rounds();
            }
        }
        return (int) Math.min(Integer.MAX_VALUE, Math.max(0, total));
    }
}
