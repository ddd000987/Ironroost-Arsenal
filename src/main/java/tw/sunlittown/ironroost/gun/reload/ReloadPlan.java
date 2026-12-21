package tw.sunlittown.ironroost.gun.reload;

import java.util.List;

/**
 * The steps of a reload, by the gun's action (WeaponMechanics' {@code ReloadHandler#startReloadWithoutTrigger} and
 * {@code FirearmType}, MIT, see NOTICE). A gun that still has rounds only loads (its action is closed on a round),
 * except a revolver, which always opens; an empty gun works its action as its type says. An action left open (a slide
 * locked back on the last shot, a reload stopped half way) isn't opened again, but is always closed at the end.
 */
public final class ReloadPlan {

    private ReloadPlan() {
    }

    /**
     * @param type   the gun's action
     * @param open   true if the action is open now
     * @param empty  true if the magazine is empty
     * @return the steps, in order; {@link ReloadPhase#LOAD} stands for all of a step-by-step gun's load steps
     */
    public static List<ReloadPhase> phases(ActionType type, boolean open, boolean empty) {
        return switch (type) {
            case NONE -> List.of(ReloadPhase.LOAD);
            case REVOLVER -> open ? List.of(ReloadPhase.LOAD, ReloadPhase.CLOSE)
                    : List.of(ReloadPhase.OPEN, ReloadPhase.LOAD, ReloadPhase.CLOSE);
            case SLIDE, LEVER -> open ? List.of(ReloadPhase.LOAD, ReloadPhase.CLOSE)
                    : empty ? List.of(ReloadPhase.OPEN, ReloadPhase.LOAD, ReloadPhase.CLOSE)
                    : List.of(ReloadPhase.LOAD);
            case PUMP -> open ? List.of(ReloadPhase.LOAD, ReloadPhase.CLOSE)
                    : empty ? List.of(ReloadPhase.LOAD, ReloadPhase.OPEN, ReloadPhase.CLOSE)
                    : List.of(ReloadPhase.LOAD);
        };
    }

    /** The steps of working the action after a shot (pump and lever): open, then close. */
    public static List<ReloadPhase> cycle() {
        return List.of(ReloadPhase.OPEN, ReloadPhase.CLOSE);
    }

    /** How long a step takes. */
    public static int ticks(ReloadPhase phase, ActionSpec action, int loadTicks) {
        return switch (phase) {
            case OPEN -> action.openTicks();
            case LOAD -> loadTicks;
            case CLOSE -> action.closeTicks();
        };
    }
}
