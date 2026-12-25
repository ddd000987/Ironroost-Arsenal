package tw.sunlittown.turrets;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tw.sunlittown.ironroost.store.ProfileRecord;
import tw.sunlittown.turrets.rule.TrustBook;
import tw.sunlittown.turrets.testkit.Mocks;
import tw.sunlittown.turrets.testkit.TestCore;

import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** The trusted lists of turret owners who are away, when they change them on another server. */
class TrustRefreshTest {

    @TempDir
    Path dir;

    @Test
    void aListChangedOnAnotherServerIsReadUnlessTheOwnerIsHere() throws Exception {
        TestCore t = new TestCore(dir);
        Mocks.TestPlayer owner = Mocks.player(t.platform, "Owner");
        t.place(owner, TestCore.pos(1, 64, 1));
        t.core.requestSave();
        UUID friend = UUID.randomUUID();
        t.core.storage().units().saveProfile(new ProfileRecord(owner.id, "default", null, false,
                List.of(new ProfileRecord.TrustEntry(friend, "Friend", "")), 1), 0);
        Set<UUID> here = new HashSet<>(Set.of(owner.id));
        t.core.trust().keeper(new TrustBook.Keeper() {
            public boolean ready(UUID player) { return true; }
            public boolean holds(UUID player) { return here.contains(player); }
            public void changed(UUID player) { }
        });
        t.core.refreshTrust();
        assertFalse(t.core.trust().trusts(owner.id, friend), "this server's own copy is newer");
        here.clear();
        t.core.refreshTrust();
        assertTrue(t.core.trust().trusts(owner.id, friend));
        t.core.storage().units().saveProfile(new ProfileRecord(owner.id, "default", null, false, List.of(), 2), 1);
        t.core.refreshTrust();
        assertFalse(t.core.trust().trusts(owner.id, friend), "an emptied list too");
        t.core.stop();
    }
}
