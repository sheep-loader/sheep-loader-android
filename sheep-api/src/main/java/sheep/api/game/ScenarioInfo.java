package sheep.api.game;

/** Typed view of one scenario entry (tag + MapScenarios.Details). */
public final class ScenarioInfo extends ContentObject {
    private final String tag;

    ScenarioInfo(String tag, Object raw) {
        super(raw);
        this.tag = tag == null ? "" : tag;
    }

    /** Wraps an existing scenario Details object (e.g. the scenario editor's active details). */
    public static ScenarioInfo of(String tag, Object raw) {
        return new ScenarioInfo(tag, raw);
    }

    public String tag() { return tag; }

    public String name() { return stringField("Name", ""); }

    public String author() { return stringField("Author", ""); }

    public int civs() { return intField("Civs", 0); }

    public int age() { return intField("Age", 0); }

    public int year() { return intField("Year", 0); }

    public int month() { return intField("Month", 0); }

    public int day() { return intField("Day", 0); }

    public boolean campaign() { return booleanField("Campaign", false); }
}
