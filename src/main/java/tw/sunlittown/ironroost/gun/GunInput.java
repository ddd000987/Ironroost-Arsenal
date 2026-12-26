package tw.sunlittown.ironroost.gun;

import org.bukkit.GameMode;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** What the keys do with a gun in hand. */
public final class GunInput {

    private final GunsCore core;
    private final Map<GunAction, GunActionHandler> handlers = new EnumMap<>(GunAction.class);
    /** Work for the start of the next tick (a drop-key action, once the server has put the gun back in hand). */
    private final List<Runnable> nextTick = new ArrayList<>();

    GunInput(GunsCore core) {
        this.core = core;
    }

    /** Runs what waited for this tick. */
    void tick() {
        if (!nextTick.isEmpty()) {
            List<Runnable> now = new ArrayList<>(nextTick);
            nextTick.clear();
            now.forEach(Runnable::run);
        }
    }

    void clear() {
        nextTick.clear();
    }

    /** Sets who carries out an action. */
    public void handle(GunAction action, GunActionHandler handler) {
        handlers.put(action, java.util.Objects.requireNonNull(handler));
    }

    /**
     * A key pressed with a gun in the main hand. Returns {@link Input#HANDLED} when the gun takes the key: the
     * listener then cancels the event, so the base item does nothing and other plugins' and Ironroost-Arsenal's own handlers of
     * that event (the drone hotkey) leave it alone. A key no action of the gun uses is {@link Input#PASS}.
     */
    public GunsCore.Input input(Player p, GunTrigger.Key key) {
        if (!core.running() || !core.settings().enabled() || p.getGameMode() == GameMode.SPECTATOR || p.isDead()) {
            return GunsCore.Input.PASS;
        }
        GunsCore.Held held = core.hands().inHand(p);
        if (held == null) {
            return GunsCore.Input.PASS;
        }
        long tick = core.clock().now();
        GunHolder h = held.holder();
        Boolean earlier = h.answeredThisTick(key, tick);
        if (earlier != null) {
            return earlier ? GunsCore.Input.HANDLED : GunsCore.Input.PASS; // one press the server reported twice
        }
        GunsCore.Input answer = decide(p, key, held, tick);
        h.answered(key, tick, answer.handled());
        return answer;
    }

    /**
     * Direct action triggered by a companion client (e.g. pressing R to reload without synthesizing a drop event).
     * Respects permissions, region rules, circumstances, and dual-wield reloading.
     */
    public GunsCore.Input companionAction(Player p, GunAction action) {
        if (!core.running() || !core.settings().enabled() || p.getGameMode() == GameMode.SPECTATOR || p.isDead()) {
            return GunsCore.Input.PASS;
        }
        GunsCore.Held held = core.hands().inHand(p);
        if (held == null) {
            return GunsCore.Input.PASS;
        }
        long tick = core.clock().now();
        GunTrigger.Key key = switch (action) {
            case RELOAD -> GunTrigger.Key.DROP;
            case SWITCH_MODE, SWITCH_AMMO -> GunTrigger.Key.SWAP_HANDS;
            case SCOPE -> GunTrigger.Key.LEFT_CLICK;
            case SHOOT -> GunTrigger.Key.RIGHT_CLICK;
        };
        if (action == GunAction.RELOAD) {
            GunsCore.Held off = dualPartner(p, held);
            if (off != null && off.type().reload().magazine() > 0 && !GunsCore.consumed(off.type())) {
                use(p, off, GunAction.RELOAD, key, tick);
            }
            if (held.type().reload().magazine() <= 0 || GunsCore.consumed(held.type())) {
                return off != null ? GunsCore.Input.HANDLED : GunsCore.Input.PASS;
            }
        }
        if (action == GunAction.SWITCH_MODE && held.type().shoot().modes().size() <= 1) {
            return GunsCore.Input.PASS;
        }
        if (action == GunAction.SWITCH_AMMO && held.type().reload().ammo().size() <= 1) {
            return GunsCore.Input.PASS;
        }
        return use(p, held, action, key, tick);
    }

    /** A companion client is about to use the block it looks at: that right click doesn't shoot. */
    public void usesBlockNext(Player p) {
        core.holder(p).usesBlock(core.clock().now());
    }

    private GunsCore.Input decide(Player p, GunTrigger.Key key, GunsCore.Held held, long tick) {
        GunHolder h = held.holder();
        if (key == GunTrigger.Key.LEFT_CLICK && h.justDroppedGun(tick)) {
            return GunsCore.Input.HANDLED; // the client swings the arm after a drop; that is no left click
        }
        GunsCore.Held off = dualPartner(p, held);
        if (off != null) {
            // dual wielding: the left click fires the off hand's gun, the drop key reloads both, nothing aims
            if (key == GunTrigger.Key.LEFT_CLICK) {
                use(p, off, GunAction.SHOOT, key, tick);
                return GunsCore.Input.HANDLED;
            }
            if (key == GunTrigger.Key.DROP) {
                off.type().keys().actionFor(key, p.isSneaking()).filter(a -> a == GunAction.RELOAD)
                        .ifPresent(a -> use(p, off, a, key, tick));
            }
        }
        Optional<GunAction> action = held.type().keys().actionFor(key, p.isSneaking());
        if (action.isEmpty()) {
            return off != null && key == GunTrigger.Key.DROP ? GunsCore.Input.HANDLED : GunsCore.Input.PASS;
        }
        if (off != null && action.get() == GunAction.SCOPE) {
            return GunsCore.Input.HANDLED; // two guns can't be aimed
        }
        return use(p, held, action.get(), key, tick);
    }

    /** The off hand's gun while the player dual wields with {@code main} in the main hand, else null. */
    private GunsCore.Held dualPartner(Player p, GunsCore.Held main) {
        GunHolder off = main.holder().offHandIfAny();
        return off == null || !off.holding() ? null : core.hands().take(p, Hand.OFF, GunPort.OFF_HAND_SLOT);
    }

    /** Runs an action of the gun in one hand, if the player may use it there now. */
    private GunsCore.Input use(Player p, GunsCore.Held held, GunAction action, GunTrigger.Key key, long tick) {
        GunHolder h = held.holder();
        if (!core.hands().mayUse(p, held.type())) {
            if (h.mayTellDenied(tick)) {
                core.lang().send(p, "gun.no-permission", "gun", core.name(held.type()));
            }
            return GunsCore.Input.HANDLED;
        }
        String refused = core.hands().placeRefusal(p);
        if (refused != null) {
            core.scoping().zoomOut(p, core.holder(p)); // no aiming here: the scope key only ends a zoom brought along
            if (h.mayTellDenied(tick)) {
                core.lang().send(p, refused);
            }
            return GunsCore.Input.HANDLED;
        }
        if (circumstances(held.type(), action).blockedBy(h.situations(p, held.stack())) != null) {
            return GunsCore.Input.HANDLED;
        }
        handlers.get(action).handle(new GunUse(p, h, held.type(), held.stack(), held.slot(), action, key, tick));
        return GunsCore.Input.HANDLED;
    }

    /** The deny-when/only-when of an action ({@code shoot:} for shooting, {@code scope:} for scoping; none for the rest). */
    static Circumstances circumstances(GunType type, GunAction action) {
        return switch (action) {
            case SHOOT -> type.shoot().circumstances();
            case SCOPE -> type.scope().circumstances();
            default -> Circumstances.NONE;
        };
    }

    /**
     * The drop key was used and the server is about to drop {@code dropped}. Returns true to cancel the drop: the gun
     * stays and its drop-key action (reload) runs next tick, once the gun is back in hand. A drop from an inventory screen
     * (an inventory click came just before), a dead player's drop and a gun with nothing on the drop key really drop,
     * with the magazine kept in memory written onto the dropped item first.
     */
    public boolean dropKey(Player p, ItemStack dropped) {
        Optional<GunItemData.Read> read = core.port().read(dropped);
        if (read.isEmpty()) {
            return false;
        }
        GunStack stack = read.get().stack();
        GunHolder h = core.holder(p);
        long tick = core.clock().now();
        GunType type = core.registry().get(stack.typeId());
        boolean keyUsed = type != null && core.running() && core.settings().enabled() && p.getGameMode() != GameMode.SPECTATOR
                && !p.isDead() && !h.clickedInventoryRecently(tick) && core.hands().mayUse(p, type)
                && (type.keys().actionFor(GunTrigger.Key.DROP, p.isSneaking()).isPresent()
                        || h.current() != null && h.current().gunId().equals(stack.gunId()) && offHandUsesDropKey(p, h));
        if (!keyUsed) {
            core.hands().released(p, dropped, stack);
            return false;
        }
        h.droppedGun(tick);
        UUID kept = stack.gunId();
        nextTick.add(() -> {
            // only for the gun Q was pressed on: after a quick slot change the key must not reload the next one
            if (core.platform().player(p.getUniqueId()) != null
                    && core.port().held(p, Hand.MAIN).filter(s -> s.gunId().equals(kept)).isPresent()) {
                input(p, GunTrigger.Key.DROP);
            }
        });
        return true;
    }

    /**
     * True while the player dual wields and the off hand's gun reloads with the drop key: the drop key is then the
     * off hand's reload, so a main-hand gun with nothing on that key stays in hand instead of being thrown away. Only a
     * reload counts, the one off-hand action {@code decide} runs on Q; any other action there would keep the gun from
     * being dropped while doing nothing.
     */
    private boolean offHandUsesDropKey(Player p, GunHolder main) {
        GunHolder off = main.offHandIfAny();
        if (off == null || !off.holding() || !main.holding() || off.current() == null) {
            return false;
        }
        GunType offType = core.registry().get(off.current().typeId());
        return offType != null && core.hands().mayUse(p, offType)
                && offType.keys().actionFor(GunTrigger.Key.DROP, p.isSneaking()).filter(a -> a == GunAction.RELOAD)
                        .isPresent();
    }

    /**
     * The swap-hands key with a gun in the main hand, after the gun and the drone hotkey had their turn
     * ({@code cancel.swap-hands}): true if the gun must still not move to the off hand.
     */
    public boolean keepsGunInHand(Player p) {
        GunType type = core.hands().typeInHand(p);
        return type != null && core.settings().enabled() && type.cancel().swapHands();
    }

    /** The hands' items were swapped: both hands are looked at again next tick, once the server has moved them. */
    public void handsSwapped(Player p) {
        if (core.running()) {
            nextTick.add(() -> {
                if (core.platform().player(p.getUniqueId()) != null) {
                    core.hands().inHand(p);
                }
            });
        }
    }

    /** True if the gun in the main hand may not break blocks ({@code cancel.break-blocks}). */
    public boolean blocksBreaking(Player p) {
        GunType type = core.hands().typeInHand(p);
        return type != null && core.settings().enabled() && type.cancel().breakBlocks();
    }

    /** The player selects another hotbar slot: the gun before is written back, the new one (if any) taken in hand. */
    public void slotChanged(Player p, int newSlot) {
        if (!core.running() || p == null) {
            return;
        }
        GunHolder before = core.holderIfAny(p.getUniqueId());
        UUID previousGunId = before != null && before.holding() ? before.gunId() : null;
        int previousSlot = before != null && before.holding() ? before.slot() : -1;
        GunsCore.Held held = core.hands().inHandAt(p, newSlot);
        if (held != null && core.settings().enabled() && !p.isDead() && p.getGameMode() != GameMode.SPECTATOR
                && (previousSlot != held.slot() || !held.stack().gunId().equals(previousGunId))
                && GunSounds.isBundledFirearm(held.type())) {
            core.soundRouter().playPrivate(p, null, GunSounds.EQUIP_CUE);
        }
    }

    /**
     * An inventory click: a drop right after it comes from the inventory screen, not the drop key. The click runs before
     * anything moves, so magazines are written to the items here first: the server is never told when a player opens
     * their own inventory, and a gun moved onto the cursor or into the crafting grid could not be found later.
     */
    public void inventoryClicked(Player p) {
        core.holder(p).inventoryClicked(core.clock().now());
        core.firing().stop(p);
        core.hands().writeBack(p);
    }

    /** An inventory screen opens: magazines are written to the items, which the player may now move. */
    public void inventoryOpened(Player p) {
        core.firing().stop(p);
        core.hands().writeBack(p);
    }
}
