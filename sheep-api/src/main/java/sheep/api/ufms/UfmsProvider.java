package sheep.api.ufms;

import java.util.List;

/**
 * Reserved extension point for the future UFMS transport/session layer.
 *
 * <p>Every method has a default that returns {@code null} (fall back to local
 * single-player behavior) or reports unsupported. A real UFMS implementation
 * plugs in via {@link Ufms#setProvider(UfmsProvider)} without changing mods.</p>
 */
public interface UfmsProvider {
    /** Session participants in stable order, or null to use the local-only fallback. */
    default List<UfmsParticipant> participants() { return null; }

    /** Optional transport-level pause override; null falls back to local Actions. */
    default UfmsResult pause() { return null; }

    /** Optional transport-level resume override; null falls back to local Actions. */
    default UfmsResult resume() { return null; }

    /** Optional transport-level speed override; null falls back to local Actions. */
    default UfmsResult setSpeed(float speed) { return null; }

    /** Optional transport-level day advance override; null falls back to local calendar. */
    default UfmsResult advanceDays(int days) { return null; }

    /** Reserved authoritative turn advance; null means unsupported. */
    default UfmsResult advanceTurns(int turns) { return null; }

    /** True when this provider can restore captured world snapshots. */
    default boolean supportsSnapshotRestore() { return false; }

    /** Restores a previously captured snapshot; only called when supported. */
    default UfmsResult restoreSnapshot(UfmsSnapshots.Snapshot snapshot) {
        return UfmsResult.unsupported("snapshot.restore", "UFMS snapshot restore provider is not installed");
    }
}
