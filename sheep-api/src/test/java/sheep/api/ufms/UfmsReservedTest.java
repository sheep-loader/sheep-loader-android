package sheep.api.ufms;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class UfmsReservedTest {
    @BeforeEach
    void setUp() {
        Ufms.INSTANCE.clearProviderForTests();
    }

    @AfterEach
    void tearDown() {
        Ufms.INSTANCE.clearProviderForTests();
    }

    @Test
    void registersAliasesDispatchesAndInterceptsCommands() {
        UfmsCommands commands = Ufms.INSTANCE.commands();
        final List<String> seen = new java.util.ArrayList<String>();
        UfmsCommands.Registration reg = commands.register("sheep-test", Arrays.asList("st"),
                "test command", ctx -> {
                    seen.add(ctx.actor().id() + ":" + ctx.command() + ":" + ctx.args());
                    ctx.reply("ok " + ctx.arg(1, "none"));
                    return null;
                });
        assertTrue(commands.has("ST"));
        assertEquals("test command", commands.description("st"));
        assertTrue(commands.names().contains("sheep-test"));

        UfmsParticipant actor = new UfmsParticipant("p1", "Alice", 3, 1, false, true);
        UfmsCommands.CommandResult r = commands.dispatch(actor, "/st one two");
        assertTrue(r.handled());
        assertTrue(r.success());
        assertEquals("ok two", r.message());
        assertEquals(Collections.singletonList("p1:st:[one, two]"), seen);

        final AtomicInteger intercepted = new AtomicInteger();
        UfmsCommands.Registration blocker = commands.intercept(ctx -> {
            intercepted.incrementAndGet();
            if (ctx.command().equals("blocked")) return UfmsCommands.CommandResult.failure("denied");
            if (ctx.command().equals("boom")) throw new IllegalStateException("bad interceptor");
            return null;
        });
        UfmsCommands.Registration blockedReg = commands.register("blocked", ctx -> UfmsCommands.CommandResult.ok("never"));
        UfmsCommands.Registration boomReg = commands.register("boom", ctx -> UfmsCommands.CommandResult.ok("after-boom"));
        assertFalse(commands.dispatch("blocked").success());
        assertEquals("denied", commands.dispatch("blocked").message());
        assertTrue(commands.dispatch("boom").success(), "interceptor exception must be isolated");
        assertEquals("after-boom", commands.dispatch("boom").message());
        assertTrue(commands.dispatch("sheep-test x").success());
        assertTrue(intercepted.get() >= 2);
        blocker.close();
        blockedReg.close();
        boomReg.close();
        reg.close();
        assertFalse(commands.has("sheep-test"));
        assertFalse(commands.dispatch("sheep-test").handled());
        assertFalse(commands.dispatch("").handled());
    }

    @Test
    void tracksParticipantsIdentityAndOrder() {
        UfmsParticipant host = new UfmsParticipant("host", "Host", 1, 0, true, false);
        UfmsParticipant local = new UfmsParticipant("me", "Me", 2, 1, false, true);
        UfmsParticipant guest = new UfmsParticipant("guest", "Guest", 3, 2, false, false);
        Ufms.INSTANCE.setProvider(new UfmsProvider() {
            @Override public List<UfmsParticipant> participants() {
                return Arrays.asList(host, local, guest);
            }
        });
        assertTrue(Ufms.INSTANCE.isSessionManaged());
        assertEquals(3, Ufms.INSTANCE.identity().all().size());
        assertEquals(local, Ufms.INSTANCE.identity().local());
        assertFalse(Ufms.INSTANCE.identity().isHost());
        assertEquals("Host", Ufms.INSTANCE.identity().byCivId(1).name());
        assertEquals(guest, Ufms.INSTANCE.identity().byName("guest"));
        assertEquals(2, Ufms.INSTANCE.identity().orderOf("guest"));
        assertEquals(-1, Ufms.INSTANCE.identity().orderOf("missing"));
        assertNotNull(Ufms.INSTANCE.status());
        assertThrows(IllegalArgumentException.class,
                () -> new UfmsParticipant("", "x", 0, 0, false, true));
    }

    @Test
    void delegatesTimeAndSnapshotsToReservedProvider() {
        assertFalse(Ufms.INSTANCE.time().advanceTurns(1).ok());
        assertFalse(Ufms.INSTANCE.time().advanceDays(0).ok());
        assertFalse(Ufms.INSTANCE.snapshots().canRestore());
        Map<String, Object> meta = new LinkedHashMap<String, Object>();
        meta.put("note", "capture");
        UfmsSnapshots.Snapshot snap = Ufms.INSTANCE.snapshots().capture("before", meta);
        assertEquals("before", snap.label());
        assertEquals("capture", snap.metadata().get("note"));
        assertEquals(snap, Ufms.INSTANCE.snapshots().last());
        UfmsResult unsupported = Ufms.INSTANCE.snapshots().restore(snap);
        assertFalse(unsupported.ok());
        assertFalse(snap.toString().isEmpty());

        Ufms.INSTANCE.setProvider(new UfmsProvider() {
            @Override public UfmsResult pause() { return UfmsResult.ok("time.pause", "provider"); }
            @Override public UfmsResult advanceDays(int days) { return UfmsResult.ok("time.advanceDays", "days=" + days); }
            @Override public UfmsResult advanceTurns(int turns) { return UfmsResult.ok("time.advanceTurns", "turns=" + turns); }
            @Override public boolean supportsSnapshotRestore() { return true; }
            @Override public UfmsResult restoreSnapshot(UfmsSnapshots.Snapshot snapshot) {
                return UfmsResult.ok("snapshot.restore", snapshot.label());
            }
        });
        assertTrue(Ufms.INSTANCE.time().pause().ok());
        assertEquals("days=3", Ufms.INSTANCE.time().advanceDays(3).message());
        assertEquals("turns=2", Ufms.INSTANCE.time().advanceTurns(2).message());
        assertTrue(Ufms.INSTANCE.snapshots().canRestore());
        assertEquals("before", Ufms.INSTANCE.snapshots().restore(snap).message());
    }
}
