package tw.sunlittown.ironroost.drone;

import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.nio.file.Path;
import java.util.stream.LongStream;

/** Random clicks, drags and shift-clicks on the ammo bays: no round is made or lost (see {@link AmmoConservationSequenceTest}). */
class AmmoBayConservationTest {

    @TempDir
    Path dir;

    static LongStream seeds() {
        return AmmoConservationSequenceTest.seeds();
    }

    @ParameterizedTest
    @MethodSource("seeds")
    void theAmmoBaysNeverCreateOrLoseAmmo(long seed) {
        new AmmoConservationSequenceTest.Run(dir.resolve("bay" + seed), seed).bays(150);
    }
}
