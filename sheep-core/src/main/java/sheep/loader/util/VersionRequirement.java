package sheep.loader.util;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Fabric-style semantic version requirement parser.
 *
 * <p>Supports {@code *}, exact versions, comparison operators
 * ({@code >= <= > < =}), {@code ^} and {@code ~}, wildcard versions such as
 * {@code 1.2.x}, whitespace/comma-separated AND clauses and {@code ||}
 * separated OR alternatives. Arrays in mod metadata are handled by callers as
 * OR alternatives as well.</p>
 */
public final class VersionRequirement {
    private final String raw;
    private final List<List<Clause>> alternatives;

    private VersionRequirement(String raw, List<List<Clause>> alternatives) {
        this.raw = raw;
        this.alternatives = alternatives;
    }

    public String raw() {
        return raw;
    }

    public static VersionRequirement parse(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            throw new IllegalArgumentException("empty version requirement");
        }
        String source = raw.trim();
        List<List<Clause>> alternatives = new ArrayList<List<Clause>>();
        String[] branches = source.split("\\|\\|", -1);
        for (String branch : branches) {
            String trimmed = branch.trim();
            if (trimmed.isEmpty()) {
                throw new IllegalArgumentException("invalid version requirement '" + raw + "'");
            }
            String[] tokens = trimmed.split("[,\\s]+");
            List<Clause> clauses = new ArrayList<Clause>();
            for (String token : tokens) {
                String t = token.trim();
                if (t.isEmpty()) {
                    continue;
                }
                clauses.add(parseClause(t, raw));
            }
            if (clauses.isEmpty()) {
                throw new IllegalArgumentException("invalid version requirement '" + raw + "'");
            }
            alternatives.add(Collections.unmodifiableList(clauses));
        }
        if (alternatives.isEmpty()) {
            throw new IllegalArgumentException("invalid version requirement '" + raw + "'");
        }
        return new VersionRequirement(source, Collections.unmodifiableList(alternatives));
    }

    public boolean matches(String version) {
        SemVer.Version v;
        try {
            v = SemVer.Version.parse(version);
        } catch (IllegalArgumentException e) {
            return false;
        }
        return matches(v);
    }

    public boolean matches(SemVer.Version version) {
        for (List<Clause> branch : alternatives) {
            boolean all = true;
            for (Clause clause : branch) {
                if (!clause.matches(version)) {
                    all = false;
                    break;
                }
            }
            if (all) {
                return true;
            }
        }
        return false;
    }

    /** True when any string in the list matches; an empty list means wildcard. */
    public static boolean matchesAny(String version, List<String> requirements) {
        if (requirements == null || requirements.isEmpty()) {
            return true;
        }
        for (String requirement : requirements) {
            if (parse(requirement).matches(version)) {
                return true;
            }
        }
        return false;
    }

    public static void validate(String requirement) {
        parse(requirement);
    }

    private static Clause parseClause(String token, String rawRequirement) {
        String op = null;
        String value = token;
        String[] operators = {">=", "<=", ">", "<", "=", "^", "~"};
        for (String candidate : operators) {
            if (token.startsWith(candidate)) {
                op = candidate;
                value = token.substring(candidate.length()).trim();
                break;
            }
        }
        if (value.isEmpty()) {
            throw new IllegalArgumentException("invalid version requirement '" + rawRequirement + "'");
        }
        if (isAny(value)) {
            if (op == null) {
                return new AnyClause();
            }
            throw new IllegalArgumentException("wildcard cannot be combined with '" + op + "' in '" + rawRequirement + "'");
        }
        if (op == null && hasWildcard(value)) {
            return parseWildcard(value, rawRequirement);
        }
        final SemVer.Version base;
        try {
            base = SemVer.Version.parse(value);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("invalid version requirement '" + rawRequirement + "': " + e.getMessage());
        }
        if (op == null || "=".equals(op)) {
            return new CompareClause(base, "=");
        }
        if (">=".equals(op) || "<=".equals(op) || ">".equals(op) || "<".equals(op)) {
            return new CompareClause(base, op);
        }
        if ("^".equals(op)) {
            SemVer.Version upper;
            if (base.major() > 0) {
                upper = SemVer.Version.parse((base.major() + 1) + ".0.0");
            } else if (base.minor() > 0) {
                upper = SemVer.Version.parse("0." + (base.minor() + 1) + ".0");
            } else {
                upper = SemVer.Version.parse("0.0." + (base.patch() + 1));
            }
            return new RangeClause(base, true, upper, false);
        }
        // ~1.2.3 -> >=1.2.3 <1.3.0; ~1.2 -> >=1.2.0 <1.3.0; ~1 -> >=1.0.0 <2.0.0
        int components = value.replaceFirst("^[vV]", "").split("\\.").length;
        SemVer.Version upper;
        if (components <= 1) {
            upper = SemVer.Version.parse((base.major() + 1) + ".0.0");
        } else {
            upper = SemVer.Version.parse(base.major() + "." + (base.minor() + 1) + ".0");
        }
        return new RangeClause(base, true, upper, false);
    }

    private static boolean isAny(String value) {
        return "*".equals(value) || "x".equalsIgnoreCase(value);
    }

    private static boolean hasWildcard(String value) {
        return value.indexOf('*') >= 0 || value.indexOf('x') >= 0 || value.indexOf('X') >= 0;
    }

    private static Clause parseWildcard(String value, String rawRequirement) {
        String s = value.startsWith("v") || value.startsWith("V") ? value.substring(1) : value;
        String[] parts = s.split("\\.", -1);
        int wildcardAt = -1;
        List<Integer> nums = new ArrayList<Integer>();
        for (int i = 0; i < parts.length; i++) {
            String part = parts[i];
            if (part.isEmpty()) {
                throw new IllegalArgumentException("invalid version requirement '" + rawRequirement + "'");
            }
            if ("*".equals(part) || "x".equalsIgnoreCase(part)) {
                if (wildcardAt >= 0) {
                    throw new IllegalArgumentException("invalid version requirement '" + rawRequirement + "'");
                }
                wildcardAt = i;
                continue;
            }
            if (wildcardAt >= 0) {
                throw new IllegalArgumentException("invalid version requirement '" + rawRequirement + "'");
            }
            try {
                nums.add(Integer.valueOf(Integer.parseInt(part)));
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("invalid version requirement '" + rawRequirement + "'");
            }
        }
        if (wildcardAt < 0) {
            throw new IllegalArgumentException("invalid version requirement '" + rawRequirement + "'");
        }
        if (nums.isEmpty()) {
            return new AnyClause();
        }
        int major = nums.size() > 0 ? nums.get(0) : 0;
        int minor = nums.size() > 1 ? nums.get(1) : 0;
        int patch = nums.size() > 2 ? nums.get(2) : 0;
        SemVer.Version lower = SemVer.Version.parse(major + "." + minor + "." + patch);
        SemVer.Version upper;
        if (wildcardAt == 1) {
            upper = SemVer.Version.parse((major + 1) + ".0.0");
        } else if (wildcardAt == 2) {
            upper = SemVer.Version.parse(major + "." + (minor + 1) + ".0");
        } else {
            throw new IllegalArgumentException("invalid version requirement '" + rawRequirement + "'");
        }
        return new RangeClause(lower, true, upper, false);
    }

    private interface Clause {
        boolean matches(SemVer.Version version);
    }

    private static final class AnyClause implements Clause {
        @Override
        public boolean matches(SemVer.Version version) {
            return true;
        }
    }

    private static final class CompareClause implements Clause {
        private final SemVer.Version base;
        private final String op;

        CompareClause(SemVer.Version base, String op) {
            this.base = base;
            this.op = op;
        }

        @Override
        public boolean matches(SemVer.Version version) {
            int cmp = version.compareTo(base);
            if (">=".equals(op)) return cmp >= 0;
            if ("<=".equals(op)) return cmp <= 0;
            if (">".equals(op)) return cmp > 0;
            if ("<".equals(op)) return cmp < 0;
            return cmp == 0;
        }
    }

    private static final class RangeClause implements Clause {
        private final SemVer.Version lower;
        private final boolean includeLower;
        private final SemVer.Version upper;
        private final boolean includeUpper;

        RangeClause(SemVer.Version lower, boolean includeLower, SemVer.Version upper, boolean includeUpper) {
            this.lower = lower;
            this.includeLower = includeLower;
            this.upper = upper;
            this.includeUpper = includeUpper;
        }

        @Override
        public boolean matches(SemVer.Version version) {
            int lo = version.compareTo(lower);
            if (lo < 0 || (lo == 0 && !includeLower)) {
                return false;
            }
            int hi = version.compareTo(upper);
            return hi < 0 || (hi == 0 && includeUpper);
        }
    }
}
