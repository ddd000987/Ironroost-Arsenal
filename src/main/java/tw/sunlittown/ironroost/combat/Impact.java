package tw.sunlittown.ironroost.combat;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * One shot's impact (plan section 5.3): each victim is hurt at most once by the same projectile, and the projectile
 * lands at most once, however often the server or an effect calls back. Main thread only.
 */
public final class Impact {

    private final long projectileId;
    private final Set<UUID> hurt = new HashSet<>();
    private boolean landed;

    public Impact(long projectileId) {
        this.projectileId = projectileId;
    }

    public long projectileId() {
        return projectileId;
    }

    /** True the first time it is called; the projectile lands only then. */
    public boolean land() {
        if (landed) {
            return false;
        }
        landed = true;
        return true;
    }

    /** True the first time this victim is offered for this projectile. */
    public boolean first(UUID victim) {
        return victim == null || hurt.add(victim);
    }
}
