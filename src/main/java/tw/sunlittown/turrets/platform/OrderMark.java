package tw.sunlittown.turrets.platform;

/** What a drone is to do with whom or where it was sent: hurt them (or just go there), heal them, or shield them; LOCK is what a gun is locked onto. */
public enum OrderMark {
    HARM, HEAL, SHIELD, LOCK;

    /** Its arrow in the resource pack; one a gun is locked onto is to be harmed. */
    String arrow() {
        return (this == LOCK ? HARM : this).name().toLowerCase(java.util.Locale.ROOT);
    }
}
