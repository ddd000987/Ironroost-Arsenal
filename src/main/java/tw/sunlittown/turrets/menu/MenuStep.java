package tw.sunlittown.turrets.menu;

import tw.sunlittown.turrets.model.Turret;

/**
 * A page the player came through, as it was when they left it, with the one before it. An open menu remembers the last
 * step, so its back button goes where the player really came from. Opened by a command or a block, a menu has none.
 */
public record MenuStep(String page, Turret turret, int pageIndex, String context, MenuStep before, int depth) {

    /** Steps remembered at most; a longer way starts over (going round in circles can't grow without end). */
    static final int MOST = 32;

    static MenuStep of(String page, Turret turret, int pageIndex, String context, MenuStep before) {
        MenuStep kept = before != null && before.depth() >= MOST ? null : before;
        return new MenuStep(page, turret, pageIndex, context, kept, kept == null ? 1 : kept.depth() + 1);
    }
}
