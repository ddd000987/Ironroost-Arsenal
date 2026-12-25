package tw.sunlittown.ironroost.gun;

import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.List;

/** What a gun in hand shows on its item: the model of what it is doing, and its rounds on the durability bar. */
public final class GunStates {

    /** The states a gun in hand can show, best first; each is the second custom model data string. */
    public static final List<String> STATES = ModelMode.STATES;
    /** Ticks after a shot before a sprinting player's gun is lowered again. */
    static final int SPRINT_POSE_AFTER_SHOT = 20;

    private final GunsCore core;

    GunStates(GunsCore core) {
        this.core = core;
    }

    /** The magazine size shown on the durability bar for {@code type} (0 = no bar). */
    int ammoBarMagazine(GunType type) {
        return core.settings().ammoBarEnabled() && AmmoBar.hasBar(type) ? type.reload().magazine() : 0;
    }

    /** Updates the held gun's durability bar live from memory (throttled by {@code guns.ammo-bar}). */
    void syncAmmoBar(Player p, GunHolder h, long now) {
        if (!h.holding()) {
            return;
        }
        GunStack s = h.current();
        if (s == null) {
            return;
        }
        int mag = ammoBarMagazine(core.registry().get(h.typeId()));
        int want = mag > 0 ? AmmoBar.damage(s.magazine(), mag) : 0;
        if (want == h.shownBarDamage()) {
            return;
        }
        int every = core.pack().usesPackSounds(p.getUniqueId()) ? core.settings().ammoBarUpdateTicks() : core.settings().ammoBarTicksWithoutPack();
        if (h.shownBarDamage() >= 0 && h.lastBarUpdateTick() != Long.MIN_VALUE && now - h.lastBarUpdateTick() < every) {
            return;
        }
        boolean sent = core.port().showAmmoBar(p, h.slot(), h.gunId(), s.magazine(), mag);
        h.shownBarDamage(want, now, sent);
    }

    /**
     * What the gun in a hand is doing, as its model shows it ({@code guns.resource-pack.state-models}): reloading or
     * working its action, else aimed (with {@code guns.aim-pose} raised, before all others), else empty, else carried sprinting (not while firing); "" for none.
     */
    String stateOf(Player p, GunHolder h, GunType type) {
        if (p.isDead()) {
            return ""; // a kept gun is taken in hand again while its owner is dead
        }
        if (h.zooming() && core.settings().aimPose()) {
            return ModelMode.RAISED; // also while the action is worked: the arms stay up, so the gun must fit them
        }
        if (h.job() != null) {
            return "reload";
        }
        if (h.zooming()) {
            return "aim";
        }
        GunStack s = h.current();
        if (s != null && s.magazine() <= 0 && !MeleeSpec.of(type).enabled()) {
            return "empty";
        }
        boolean firing = h.lastShotTick() != Long.MIN_VALUE && core.clock().now() - h.lastShotTick() < SPRINT_POSE_AFTER_SHOT;
        return p.isSprinting() && !firing ? "sprint" : "";
    }

    /** The custom model data strings of a gun item of this type showing {@code state} ("" = none), or null for no model. */
    List<String> modelStrings(GunType type, String state) {
        if (type == null || !type.item().hasModel()) {
            return null;
        }
        String cmd = ModelMode.customModelData(type.item().model());
        if (state.isEmpty()) {
            return core.settings().modelMode() == ModelMode.ITEM_MODEL ? List.of() : List.of(cmd);
        }
        return List.of(cmd, state);
    }

    /**
     * Shows the state of the gun in one hand on its item when it changed. Only the custom model data strings
     * change, never the gun's data. With the setting off nothing is touched, except the items this server marked.
     */
    void showState(Player p, GunHolder h) {
        if (!h.holding()) {
            return;
        }
        GunType type = core.registry().get(h.typeId());
        boolean usable = type != null && !GunsCore.consumed(type);
        boolean on = core.settings().stateModels() && usable && type.item().hasModel();
        boolean raised = core.settings().aimPose() && usable && type.item().hasModel() && h.zooming();
        String want = on ? stateOf(p, h, type) : raised ? ModelMode.RAISED : "";
        String shown = h.shownState();
        if (shown == null && usable && !MeleeSpec.of(type).enabled()) {
            core.port().stillArm(p, h.slot(), h.gunId()); // the left click aims or fires; it is no punch
        }
        if (shown == null && !on) {
            takeLeftoverStateOff(p, h, type); // a gun that left a hand while showing a state, before the setting went off
            shown = "";
            h.shownState(shown);
        }
        if (want.equals(shown)) {
            return;
        }
        List<String> strings = modelStrings(type, want);
        if (strings != null) {
            core.port().modelStrings(p, h.slot(), h.gunId(), strings);
        }
        h.shownState(want);
    }

    /**
     * With state models off, a gun just taken in hand may still carry one: it left a hand some way the server doesn't
     * report (moved in the player's own inventory) while the setting was on. Only such an item is touched; one without a
     * state string never is, so with the setting off from the start nothing is ever rewritten.
     */
    private void takeLeftoverStateOff(Player p, GunHolder h, GunType type) {
        List<String> now = core.port().modelStrings(p, h.slot(), h.gunId());
        if (now == null || now.size() < 2 || !STATES.contains(now.get(1))) {
            return;
        }
        List<String> plain = modelStrings(type, "");
        core.port().modelStrings(p, h.slot(), h.gunId(), plain != null ? plain : List.of(now.get(0)));
    }

    /** Takes the state models off the guns in both of a player's hands. */
    void clearStates(Player p) {
        GunHolder h = core.holderIfAny(p.getUniqueId());
        if (h != null) {
            for (GunHolder hand : h.hands()) {
                clearState(p, hand);
            }
        }
    }

    /** The gun in a hand leaves it: a state it shows is taken off its item (still in that slot). */
    void clearState(Player p, GunHolder h) {
        String shown = h.shownState();
        if (shown == null || shown.isEmpty() || !h.holding()) {
            return;
        }
        List<String> strings = modelStrings(core.registry().get(h.typeId()), "");
        if (strings != null) {
            core.port().modelStrings(p, h.slot(), h.gunId(), strings);
        }
        h.shownState("");
    }

    /** A gun item leaves the player (dropped, dying): no state model goes with it. */
    void clearStateOn(ItemStack item, GunStack onItem) {
        if (!core.settings().stateModels() && !anyStateShown()) {
            return;
        }
        List<String> strings = modelStrings(core.registry().get(onItem.typeId()), "");
        if (strings != null) {
            core.port().modelStrings(item, strings);
        }
    }

    private boolean anyStateShown() {
        for (GunHolder h : core.holders()) {
            for (GunHolder hand : h.hands()) {
                if (hand.shownState() != null && !hand.shownState().isEmpty()) {
                    return true;
                }
            }
        }
        return false;
    }
}
