package tw.sunlittown.ironroost.store;

/** What a player told the server about its resource pack; kept in their profile. */
public enum PackChoice {
    /** Never asked. */
    UNASKED,
    /** Asked once, not answered yet: they aren't asked again, the settings menu has the switch. */
    ASKED,
    /** They have the pack. */
    ON,
    /** They don't have it. */
    OFF,
    /** They use a pack of their own: a server that sends its pack doesn't send it to them. */
    OWN;

    /** True once the player said whether they have the pack. */
    public boolean answered() {
        return this == ON || this == OFF || this == OWN;
    }

    /** The choice a stored name stands for; none, or one this version doesn't know, is {@link #UNASKED}. */
    static PackChoice of(String stored) {
        for (PackChoice c : values()) {
            if (c.name().equals(stored)) {
                return c;
            }
        }
        return UNASKED;
    }
}
