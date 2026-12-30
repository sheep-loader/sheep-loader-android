package sheep.api.ufms;

import sheep.api.game.Civilization;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Participant identity, local-player and turn/order helpers for UFMS. */
public final class UfmsIdentity {
    private final Ufms ufms;

    UfmsIdentity(Ufms ufms) {
        this.ufms = ufms;
    }

    private UfmsParticipant fallbackLocal() {
        int civId = -1;
        String name = "local";
        try {
            Civilization c = Civilization.player();
            if (c != null) {
                civId = c.id();
                String n = c.name();
                if (n != null && !n.trim().isEmpty()) name = n;
            }
        } catch (Throwable ignored) {
        }
        return new UfmsParticipant("local", name, civId, 0, true, true);
    }

    /** All session participants; falls back to a local-only single participant. */
    public List<UfmsParticipant> all() {
        UfmsProvider p = ufms.provider();
        if (p != null) {
            try {
                List<UfmsParticipant> list = p.participants();
                if (list != null) {
                    List<UfmsParticipant> out = new ArrayList<UfmsParticipant>();
                    for (UfmsParticipant participant : list) {
                        if (participant != null) out.add(participant);
                    }
                    return Collections.unmodifiableList(out);
                }
            } catch (Throwable ignored) {
            }
        }
        return Collections.singletonList(fallbackLocal());
    }

    /** Local participant, preferring the provider's local-flagged entry. */
    public UfmsParticipant local() {
        for (UfmsParticipant p : all()) {
            if (p.local()) return p;
        }
        return fallbackLocal();
    }

    public boolean isHost() {
        return local().host();
    }

    public UfmsParticipant byId(String id) {
        if (id == null) return null;
        String wanted = id.trim();
        for (UfmsParticipant p : all()) {
            if (p.id().equals(wanted)) return p;
        }
        return null;
    }

    public UfmsParticipant byCivId(int civId) {
        if (civId < 0) return null;
        for (UfmsParticipant p : all()) {
            if (p.civId() == civId) return p;
        }
        return null;
    }

    public UfmsParticipant byName(String name) {
        if (name == null) return null;
        String wanted = name.trim();
        for (UfmsParticipant p : all()) {
            if (p.name().equalsIgnoreCase(wanted)) return p;
        }
        return null;
    }

    /** Stable order index for a participant, or -1 when unknown. */
    public int orderOf(String id) {
        UfmsParticipant p = byId(id);
        return p == null ? -1 : p.order();
    }
}
