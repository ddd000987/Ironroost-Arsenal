package tw.sunlittown.ironroost.gun;

/**
 * What a gun's keys do (plan 6.3). Each is bound to at most one {@link GunTrigger} per gun ({@link GunKeys}), and each
 * is carried out by one {@link GunActionHandler} in {@link GunsCore}: {@link #SWITCH_MODE} since G01, {@link #SHOOT} from
 * G02, {@link #RELOAD} and {@link #SWITCH_AMMO} from G03, {@link #SCOPE} from G04.
 */
public enum GunAction {
    SHOOT("shoot"),
    SCOPE("scope"),
    RELOAD("reload"),
    SWITCH_MODE("switch-mode"),
    SWITCH_AMMO("switch-ammo");

    private final String key;

    GunAction(String key) {
        this.key = key;
    }

    public String key() {
        return key;
    }
}
