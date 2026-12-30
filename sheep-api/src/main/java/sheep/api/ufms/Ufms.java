package sheep.api.ufms;

/**
 * Reserved Unified Fabric Multiplayer Session (UFMS) facade.
 *
 * <p>This version exposes the stable mod-facing surface only: command
 * registration/interception/dispatch, participant identity/order, time
 * pause/resume/advance and snapshot capture/restore placeholders. Installing a
 * {@link UfmsProvider} lets a future transport layer take over the same API
 * without changing mods.</p>
 */
public final class Ufms {
    public static final Ufms INSTANCE = new Ufms();

    private final UfmsIdentity identity = new UfmsIdentity(this);
    private final UfmsCommands commands = new UfmsCommands();
    private final UfmsTime time = new UfmsTime(this);
    private final UfmsSnapshots snapshots = new UfmsSnapshots(this);
    private volatile UfmsProvider provider;

    private Ufms() {
    }

    public UfmsIdentity identity() {
        return identity;
    }

    public UfmsCommands commands() {
        return commands;
    }

    public UfmsTime time() {
        return time;
    }

    public UfmsSnapshots snapshots() {
        return snapshots;
    }

    /** Installs the reserved UFMS transport provider; pass null to return to local fallback. */
    public void setProvider(UfmsProvider provider) {
        this.provider = provider;
    }

    public UfmsProvider provider() {
        return provider;
    }

    public void clearProviderForTests() {
        this.provider = null;
    }

    public boolean isSessionManaged() {
        return provider != null;
    }

    public String status() {
        return "ufms: provider=" + (provider == null ? "local" : provider.getClass().getName())
                + ", participants=" + identity.all().size()
                + ", commands=" + commands.names().size()
                + ", snapshotRestore=" + snapshots.canRestore();
    }
}
