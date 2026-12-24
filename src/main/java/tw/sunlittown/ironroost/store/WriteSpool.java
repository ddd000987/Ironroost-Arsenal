package tw.sunlittown.ironroost.store;

import tw.sunlittown.ironroost.core.UnitKind;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.logging.Logger;
import java.util.zip.CRC32;

/**
 * Keeps writes that couldn't reach the database at shutdown in a file ({@code data/pending-writes.dat}), and writes
 * them at the next start before anything is loaded. From M05 on, turrets hold items players really put in; without
 * this, a database that is down while the server stops would lose those changes.
 *
 * <p>Writing them again is safe to repeat: every write still carries the revision the database had when it was made.
 * A write the database already has (it got through, but the answer was lost) is recognised and skipped; a write that
 * something newer has overtaken (another server, an admin) is dropped and logged, never forced over it.
 */
public final class WriteSpool {

    public static final String FILE = "pending-writes.dat";
    private static final String MAGIC = "IRONROOST-SPOOL";
    private static final int VERSION = 1;

    /** What the file holds. */
    public record Contents(String serverId, String storage, long writtenAt, List<PendingWrite> writes) {
    }

    /** How replaying went. */
    public record Replayed(int applied, int alreadyThere, int dropped) {
        public static final Replayed NONE = new Replayed(0, 0, 0);
    }

    private WriteSpool() {
    }

    public static Path file(Path dataFolder) {
        return dataFolder.resolve("data").resolve(FILE);
    }

    /** Writes the file (replacing it in one step). Adds to what an earlier, not yet replayed file held. */
    public static void write(Path dataFolder, String serverId, String storage, long now, List<PendingWrite> writes) throws IOException {
        Path f = file(dataFolder);
        List<PendingWrite> all = new ArrayList<>();
        if (Files.exists(f)) {
            try {
                Contents before = read(f);
                if (before.serverId().equals(serverId) && before.storage().equals(storage)) {
                    all.addAll(before.writes());
                } else if (before.serverId().equals(serverId)) {
                    // kept for another database: set aside, not mixed with these
                    Files.move(f, f.resolveSibling(FILE + ".other-storage-" + now));
                } else {
                    // kept by another server-id: set aside, not overwritten
                    Files.move(f, f.resolveSibling(FILE + ".server-" + before.serverId().replaceAll("[^A-Za-z0-9_-]", "_") + "-" + now));
                }
            } catch (IOException e) {
                // a broken earlier file is set aside (the next start says so), never a reason to lose these writes
                Files.move(f, f.resolveSibling(FILE + ".broken-" + now));
            }
        }
        all.addAll(writes);
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(body)) {
            out.writeUTF(serverId);
            out.writeUTF(storage);
            out.writeLong(now);
            out.writeInt(all.size());
            for (PendingWrite w : all) {
                writeOne(out, w);
            }
        }
        byte[] bytes = body.toByteArray();
        CRC32 crc = new CRC32();
        crc.update(bytes);
        ByteArrayOutputStream file = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(file)) {
            out.writeUTF(MAGIC);
            out.writeInt(VERSION);
            out.writeInt(bytes.length);
            out.write(bytes);
            out.writeLong(crc.getValue());
        }
        Files.createDirectories(f.getParent());
        Path tmp = f.resolveSibling(FILE + ".tmp");
        Files.write(tmp, file.toByteArray());
        try {
            Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /** Reads the file. Fails (rather than returning less) when it is broken. */
    public static Contents read(Path f) throws IOException {
        byte[] all = Files.readAllBytes(f);
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(all))) {
            if (!MAGIC.equals(in.readUTF())) {
                throw new IOException("not a pending-writes file");
            }
            int version = in.readInt();
            if (version != VERSION) {
                throw new IOException("written by another version of the plugin (format " + version + ")");
            }
            int length = in.readInt();
            if (length < 0 || length > all.length) {
                throw new IOException("broken (bad length)");
            }
            byte[] bytes = in.readNBytes(length);
            long expected = in.readLong();
            CRC32 crc = new CRC32();
            crc.update(bytes);
            if (bytes.length != length || crc.getValue() != expected) {
                throw new IOException("broken (checksum doesn't match)");
            }
            try (DataInputStream b = new DataInputStream(new ByteArrayInputStream(bytes))) {
                String serverId = b.readUTF();
                String storage = b.readUTF();
                long writtenAt = b.readLong();
                int n = b.readInt();
                List<PendingWrite> writes = new ArrayList<>();
                for (int i = 0; i < n; i++) {
                    writes.add(readOne(b));
                }
                return new Contents(serverId, storage, writtenAt, writes);
            }
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new IOException("broken (" + e.getMessage() + ")", e);
        }
    }

    /**
     * Writes what the file holds to the database, in order, then deletes the file. Leaves the file (and throws) when
     * the database can't be reached or the file can't be read, so nothing is lost or silently undone; the next start
     * tries again. A file kept for another
     * server-id is left alone (with a warning).
     */
    public static Replayed replay(Path dataFolder, String serverId, UnitRepository units, Logger logger) throws StorageException {
        return replay(dataFolder, serverId, null, java.util.Set.of(), units, logger);
    }

    /**
     * Like {@link #replay(Path, String, UnitRepository, Logger)}, and also checks that the file was kept for this
     * database ({@code storage}, or one of {@code alsoThisStorage}, older names of the same one). A file kept for
     * another database (the storage settings or the table prefix changed since that stop) is set aside as
     * {@code pending-writes.dat.other-storage-<time>} and not written: writing it here could put turrets kept for
     * the other database into this one. {@code storage} null skips the check.
     */
    public static Replayed replay(Path dataFolder, String serverId, String storage, java.util.Set<String> alsoThisStorage,
                                  UnitRepository units, Logger logger) throws StorageException {
        Path f = file(dataFolder);
        if (!Files.exists(f)) {
            return Replayed.NONE;
        }
        Contents c;
        try {
            c = read(f);
        } catch (IOException e) {
            // Starting without these changes would bring back rounds already handed out as items (or lose items put
            // in), so the server owner decides: the file stays where it is and nothing starts until it is moved away.
            throw new StorageException("data/" + FILE + " (changes kept when the database couldn't be reached at the last"
                    + " stop) can't be read: " + e.getMessage() + ". Ironroost-Arsenal did not start, so the turrets aren't loaded"
                    + " without those changes (ammo taken out or put in just before that stop would be undone). To start"
                    + " without them, move the file out of the data folder (keep it for a later look) and start again.", e);
        }
        if (!c.serverId().equals(serverId)) {
            logger.warning("data/" + FILE + " holds " + c.writes().size() + " change(s) kept by server-id '" + c.serverId()
                    + "', but this server is now '" + serverId + "'. They are not written; set storage.server-id back to"
                    + " write them, or delete the file to drop them.");
            return Replayed.NONE;
        }
        if (storage != null && !c.storage().equals(storage) && !alsoThisStorage.contains(c.storage())) {
            Path aside = f.resolveSibling(FILE + ".other-storage-" + System.currentTimeMillis());
            try {
                Files.move(f, aside);
            } catch (IOException e) {
                throw new StorageException("data/" + FILE + " was kept for another database (" + c.storage() + ") and can't be"
                        + " set aside (" + e.getMessage() + "); move it out of the data folder by hand before starting again.", e);
            }
            logger.warning("data/" + FILE + " holds " + c.writes().size() + " change(s) kept for " + c.storage() + " at the last"
                    + " stop, but the storage is now " + storage + ". They are not written here; the file is kept as data/"
                    + aside.getFileName() + ". To write them, set the storage back to what it was, rename the file to " + FILE
                    + " and start again.");
            return Replayed.NONE;
        }
        int applied = 0;
        int there = 0;
        int dropped = 0;
        for (PendingWrite w : c.writes()) {
            try {
                switch (outcome(w, units, serverId)) {
                    case APPLIED -> applied++;
                    case ALREADY_THERE -> there++;
                    case OVERTAKEN -> {
                        dropped++;
                        logger.warning("A change kept at the last stop (" + w.describe() + ") was not written: the database"
                                + " already has a newer version of it (changed by another server or an admin meanwhile).");
                    }
                }
            } catch (SQLException | RuntimeException e) {
                if (!WriteQueue.rejectedForContent(e)) {
                    throw new StorageException("Writing the changes kept at the last stop (data/" + FILE + ") failed: "
                            + e.getMessage() + ". The file is kept and tried again at the next start.", e);
                }
                dropped++;
                logger.severe("A change kept at the last stop (" + w.describe() + ") was refused by the database: "
                        + e.getMessage() + ". It is dropped.");
            }
        }
        try {
            Files.delete(f);
        } catch (IOException e) {
            throw new StorageException("data/" + FILE + " was written to the database but can't be deleted (" + e.getMessage()
                    + "); delete it by hand before starting again.", e);
        }
        logger.info("Wrote " + applied + " change(s) kept when the database couldn't be reached at the last stop"
                + (there > 0 ? " (" + there + " were already in the database)" : "")
                + (dropped > 0 ? "; " + dropped + " were dropped, see above" : "") + ".");
        return new Replayed(applied, there, dropped);
    }

    private enum Outcome { APPLIED, ALREADY_THERE, OVERTAKEN }

    private static Outcome outcome(PendingWrite w, UnitRepository units, String serverId) throws SQLException {
        if (w instanceof PendingWrite.SaveProfile p) {
            WriteResult r = units.saveProfile(p.profile(), p.expected());
            if (r == WriteResult.DONE) {
                return Outcome.APPLIED;
            }
            Optional<ProfileRecord> now = units.loadProfile(p.profile().owner());
            if (now.isPresent() && now.get().revision() == p.profile().revision() && now.get().sameContent(p.profile())) {
                return Outcome.ALREADY_THERE;
            }
            return Outcome.OVERTAKEN;
        }
        if (w instanceof PendingWrite.SaveUnit s) {
            WriteResult r = units.save(s.record(), s.expected(), serverId);
            if (r == WriteResult.DONE) {
                return Outcome.APPLIED;
            }
            Optional<UnitRecord> now = units.load(s.record().unitId());
            if (now.isPresent() && now.get().revision() == s.record().revision() && now.get().sameContent(s.record())) {
                return Outcome.ALREADY_THERE;
            }
            return Outcome.OVERTAKEN;
        }
        PendingWrite.DeleteUnit d = (PendingWrite.DeleteUnit) w;
        if (d.expected() == 0) {
            return Outcome.ALREADY_THERE;
        }
        WriteResult r = units.delete(d.id(), d.expected(), d.newRevision(), serverId);
        if (r == WriteResult.DONE) {
            return Outcome.APPLIED;
        }
        UnitRepository.State st = units.state(d.id());
        if (!st.exists() || st.deleted()) {
            return Outcome.ALREADY_THERE;
        }
        return Outcome.OVERTAKEN;
    }

    // ------------------------------------------------------------------ the format

    private static void writeOne(DataOutputStream out, PendingWrite w) throws IOException {
        if (w instanceof PendingWrite.SaveUnit s) {
            out.writeByte(1);
            out.writeLong(s.expected());
            UnitRecord r = s.record();
            uuid(out, r.unitId());
            out.writeUTF(r.kind().name());
            out.writeUTF(r.typeId());
            uuid(out, r.owner());
            out.writeUTF(r.ownerName());
            out.writeInt(r.level());
            out.writeBoolean(r.enabled());
            out.writeDouble(r.damageTaken());
            out.writeLong(r.wear());
            map(out, r.targetSettings());
            out.writeInt(r.trust().size());
            for (UnitRecord.TrustEntry t : r.trust()) {
                uuid(out, t.member());
                out.writeUTF(t.name());
                out.writeUTF(t.permissions());
            }
            out.writeInt(r.ammo().size());
            for (UnitRecord.AmmoBalance a : r.ammo()) {
                out.writeUTF(a.sourceId());
                out.writeLong(a.rounds());
                out.writeBoolean(a.withdrawable());
            }
            map(out, r.extras());
            out.writeBoolean(r.location() != null);
            if (r.location() != null) {
                UnitRecord.TurretLocation l = r.location();
                out.writeUTF(l.serverId());
                out.writeUTF(l.world());
                out.writeInt(l.x());
                out.writeInt(l.y());
                out.writeInt(l.z());
                out.writeLong(l.placedAt());
            }
            out.writeLong(r.revision());
        } else if (w instanceof PendingWrite.SaveProfile p) {
            out.writeByte(4);
            out.writeLong(p.expected());
            ProfileRecord r = p.profile();
            uuid(out, r.owner());
            nullable(out, r.groupId());
            nullable(out, r.lastDroneType());
            out.writeBoolean(r.resumeRequested());
            out.writeInt(r.friends().size());
            for (UnitRecord.TrustEntry t : r.friends()) {
                uuid(out, t.member());
                out.writeUTF(t.name());
                out.writeUTF(t.permissions());
            }
            out.writeUTF(r.packChoice().name());
            out.writeLong(r.revision());
        } else {
            PendingWrite.DeleteUnit d = (PendingWrite.DeleteUnit) w;
            out.writeByte(2);
            uuid(out, d.id());
            out.writeLong(d.expected());
            out.writeLong(d.newRevision());
        }
    }

    private static PendingWrite readOne(DataInputStream in) throws IOException {
        int kind = in.readByte();
        if (kind == 1) {
            long expected = in.readLong();
            UUID id = uuid(in);
            UnitKind k = UnitKind.valueOf(in.readUTF());
            String type = in.readUTF();
            UUID owner = uuid(in);
            String ownerName = in.readUTF();
            int level = in.readInt();
            boolean enabled = in.readBoolean();
            double damage = in.readDouble();
            long wear = in.readLong();
            Map<String, String> settings = map(in);
            int nt = count(in);
            List<UnitRecord.TrustEntry> trust = new ArrayList<>();
            for (int i = 0; i < nt; i++) {
                trust.add(new UnitRecord.TrustEntry(uuid(in), in.readUTF(), in.readUTF()));
            }
            int na = count(in);
            List<UnitRecord.AmmoBalance> ammo = new ArrayList<>();
            for (int i = 0; i < na; i++) {
                ammo.add(new UnitRecord.AmmoBalance(in.readUTF(), in.readLong(), in.readBoolean()));
            }
            Map<String, String> extras = map(in);
            UnitRecord.TurretLocation loc = null;
            if (in.readBoolean()) {
                loc = new UnitRecord.TurretLocation(in.readUTF(), in.readUTF(), in.readInt(), in.readInt(), in.readInt(), in.readLong());
            }
            long revision = in.readLong();
            return new PendingWrite.SaveUnit(new UnitRecord(id, k, type, owner, ownerName, level, enabled, damage, wear, settings,
                    trust, ammo, extras, loc, revision), expected);
        }
        if (kind == 2) {
            return new PendingWrite.DeleteUnit(uuid(in), in.readLong(), in.readLong());
        }
        if (kind == 3 || kind == 4) { // 3: written before profiles had a pack choice
            long expected = in.readLong();
            UUID owner = uuid(in);
            String group = nullable(in);
            String last = nullable(in);
            boolean resume = in.readBoolean();
            int nf = count(in);
            List<UnitRecord.TrustEntry> friends = new ArrayList<>();
            for (int i = 0; i < nf; i++) {
                friends.add(new UnitRecord.TrustEntry(uuid(in), in.readUTF(), in.readUTF()));
            }
            PackChoice pack = kind == 4 ? PackChoice.of(in.readUTF()) : PackChoice.UNASKED;
            long revision = in.readLong();
            return new PendingWrite.SaveProfile(new ProfileRecord(owner, group, last, resume, friends, pack, revision), expected);
        }
        throw new IOException("unknown entry " + kind);
    }

    private static void nullable(DataOutputStream out, String s) throws IOException {
        out.writeBoolean(s != null);
        if (s != null) {
            out.writeUTF(s);
        }
    }

    private static String nullable(DataInputStream in) throws IOException {
        return in.readBoolean() ? in.readUTF() : null;
    }

    private static int count(DataInputStream in) throws IOException {
        int n = in.readInt();
        if (n < 0 || n > 1_000_000) {
            throw new IOException("broken (bad count " + n + ")");
        }
        return n;
    }

    private static void uuid(DataOutputStream out, UUID id) throws IOException {
        out.writeLong(id.getMostSignificantBits());
        out.writeLong(id.getLeastSignificantBits());
    }

    private static UUID uuid(DataInputStream in) throws IOException {
        return new UUID(in.readLong(), in.readLong());
    }

    private static void map(DataOutputStream out, Map<String, String> m) throws IOException {
        out.writeInt(m.size());
        for (Map.Entry<String, String> e : m.entrySet()) {
            out.writeUTF(e.getKey());
            long len = e.getValue().length();
            if (len > 20_000) {
                // writeUTF can't take more than 65535 bytes; long values go in pieces
                out.writeBoolean(true);
                byte[] b = e.getValue().getBytes(java.nio.charset.StandardCharsets.UTF_8);
                out.writeInt(b.length);
                out.write(b);
            } else {
                out.writeBoolean(false);
                out.writeUTF(e.getValue());
            }
        }
    }

    private static Map<String, String> map(DataInputStream in) throws IOException {
        int n = count(in);
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 0; i < n; i++) {
            String k = in.readUTF();
            if (in.readBoolean()) {
                int len = count(in);
                m.put(k, new String(in.readNBytes(len), java.nio.charset.StandardCharsets.UTF_8));
            } else {
                m.put(k, in.readUTF());
            }
        }
        return m;
    }
}
