package tw.sunlittown.ironroost.gun;

/**
 * A section of the gun files read without changing {@link GunType} or {@link GunTypeLoader}: the
 * damage, the action of the bolt or pump, explosions, the shop … Each part is added in
 * {@link GunsCore#registerParts}; every gun then carries the part's result ({@link GunType#part}).
 *
 * @param <T> what the part reads, usually a record
 */
public interface GunPart<T> {

    /** The kind of value, used to look it up on a gun. */
    Class<T> type();

    /**
     * Reads the part from one gun file (a missing section gives the part's defaults). Wrong values are warnings through
     * {@code in}; {@link GunReader#error} refuses the file. Never returns null.
     */
    T read(GunReader in);
}
