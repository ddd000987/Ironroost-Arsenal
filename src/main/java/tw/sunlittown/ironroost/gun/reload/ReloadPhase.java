package tw.sunlittown.ironroost.gun.reload;

/** One step of a reload or of working a gun's action. */
public enum ReloadPhase {
    /** The action opens (slide back, pump pulled, bolt up, cylinder out). */
    OPEN,
    /** Rounds go in: the whole magazine, or one load step of a gun that loads a few at a time. */
    LOAD,
    /** The action closes and a round is chambered. */
    CLOSE
}
