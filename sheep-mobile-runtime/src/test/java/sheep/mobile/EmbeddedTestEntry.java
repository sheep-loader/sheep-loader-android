package sheep.mobile;

/** Stand-in for a class inside an embedded DEX payload used by host unit tests. */
public final class EmbeddedTestEntry {
    private EmbeddedTestEntry() {
    }

    public static String main(String[] args) {
        return "embedded:" + (args.length == 0 ? "" : args[0]);
    }
}
