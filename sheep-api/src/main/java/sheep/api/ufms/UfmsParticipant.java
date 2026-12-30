package sheep.api.ufms;

/** Identity/order descriptor for one local or remote UFMS participant. */
public final class UfmsParticipant {
    private final String id;
    private final String name;
    private final int civId;
    private final int order;
    private final boolean host;
    private final boolean local;

    public UfmsParticipant(String id, String name, int civId, int order, boolean host, boolean local) {
        if (id == null || id.trim().isEmpty()) {
            throw new IllegalArgumentException("participant id is required");
        }
        this.id = id.trim();
        this.name = name == null ? "" : name;
        this.civId = civId;
        this.order = order;
        this.host = host;
        this.local = local;
    }

    public String id() { return id; }

    public String name() { return name; }

    public int civId() { return civId; }

    public int order() { return order; }

    public boolean host() { return host; }

    public boolean local() { return local; }

    @Override
    public boolean equals(Object other) {
        return other instanceof UfmsParticipant && id.equals(((UfmsParticipant) other).id);
    }

    @Override
    public int hashCode() {
        return id.hashCode();
    }

    @Override
    public String toString() {
        return "UfmsParticipant{id=" + id + ", name=" + name + ", civId=" + civId
                + ", order=" + order + ", host=" + host + ", local=" + local + "}";
    }
}
