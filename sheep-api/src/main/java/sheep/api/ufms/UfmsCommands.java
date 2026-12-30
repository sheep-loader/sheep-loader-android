package sheep.api.ufms;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Reserved UFMS player-command registry, interceptor chain and dispatcher.
 * A future transport adapter can feed raw player commands into
 * {@link #dispatch(UfmsParticipant, String)}; local tooling and tests can call
 * it directly today.
 */
public final class UfmsCommands {
    @FunctionalInterface
    public interface CommandHandler {
        CommandResult handle(CommandContext context);
    }

    /**
     * Interceptor invoked before the registered handler. Return a non-null
     * result to consume/cancel the command; return null to continue.
     */
    @FunctionalInterface
    public interface Interceptor {
        CommandResult intercept(CommandContext context);
    }

    public interface Registration extends AutoCloseable {
        String name();

        @Override
        void close();
    }

    public static final class CommandContext {
        private final UfmsParticipant actor;
        private final String command;
        private final List<String> args;
        private final String rawLine;
        private String reply = "";

        CommandContext(UfmsParticipant actor, String command, List<String> args, String rawLine) {
            this.actor = actor;
            this.command = command;
            this.args = Collections.unmodifiableList(new ArrayList<String>(args));
            this.rawLine = rawLine == null ? "" : rawLine;
        }

        public UfmsParticipant actor() { return actor; }

        public String command() { return command; }

        public List<String> args() { return args; }

        public int argCount() { return args.size(); }

        public String arg(int index) {
            return index >= 0 && index < args.size() ? args.get(index) : null;
        }

        public String arg(int index, String fallback) {
            String v = arg(index);
            return v == null ? fallback : v;
        }

        public String rawLine() { return rawLine; }

        /** Sets a reply message included in the command result. */
        public CommandContext reply(String message) {
            this.reply = message == null ? "" : message;
            return this;
        }

        public String reply() { return reply; }
    }

    public static final class CommandResult {
        private final boolean handled;
        private final boolean success;
        private final String message;

        private CommandResult(boolean handled, boolean success, String message) {
            this.handled = handled;
            this.success = success;
            this.message = message == null ? "" : message;
        }

        public static CommandResult ok() {
            return new CommandResult(true, true, "");
        }

        public static CommandResult ok(String message) {
            return new CommandResult(true, true, message);
        }

        public static CommandResult failure(String message) {
            return new CommandResult(true, false, message);
        }

        public static CommandResult unhandled(String message) {
            return new CommandResult(false, false, message);
        }

        public boolean handled() { return handled; }

        public boolean success() { return success; }

        public String message() { return message; }

        @Override
        public String toString() {
            return handled ? (success ? "handled: ok" : "handled: failed") + (message.isEmpty() ? "" : " (" + message + ")")
                    : "unhandled" + (message.isEmpty() ? "" : " (" + message + ")");
        }
    }

    private static final class Entry {
        final String primary;
        final String description;
        final CommandHandler handler;
        final List<String> aliases;

        Entry(String primary, List<String> aliases, String description, CommandHandler handler) {
            this.primary = primary;
            this.aliases = aliases;
            this.description = description == null ? "" : description;
            this.handler = handler;
        }
    }

    private final Object lock = new Object();
    private final Map<String, Entry> byName = new LinkedHashMap<String, Entry>();
    private final Map<String, String> aliasToPrimary = new LinkedHashMap<String, String>();
    private final CopyOnWriteArrayList<Interceptor> interceptors = new CopyOnWriteArrayList<Interceptor>();
    private final AtomicLong sequence = new AtomicLong();

    UfmsCommands() {
    }

    private static String normalize(String name) {
        if (name == null) return "";
        String s = name.trim();
        while (s.startsWith("/")) s = s.substring(1).trim();
        return s.toLowerCase(Locale.ROOT);
    }

    public Registration register(String name, CommandHandler handler) {
        return register(name, null, "", handler);
    }

    public Registration register(String name, String description, CommandHandler handler) {
        return register(name, null, description, handler);
    }

    public Registration register(final String name, List<String> aliases, String description,
                                 CommandHandler handler) {
        if (handler == null) throw new IllegalArgumentException("command handler is required");
        final String primary = normalize(name);
        if (primary.isEmpty() || primary.indexOf(' ') >= 0) {
            throw new IllegalArgumentException("invalid command name: " + name);
        }
        List<String> normAliases = new ArrayList<String>();
        if (aliases != null) {
            for (String a : aliases) {
                String na = normalize(a);
                if (na.isEmpty() || na.equals(primary) || na.indexOf(' ') >= 0) continue;
                if (!normAliases.contains(na)) normAliases.add(na);
            }
        }
        final Entry entry = new Entry(primary, normAliases, description, handler);
        synchronized (lock) {
            removeInternal(primary);
            byName.put(primary, entry);
            for (String a : normAliases) aliasToPrimary.put(a, primary);
        }
        return new Registration() {
            @Override public String name() { return primary; }
            @Override public void close() {
                synchronized (lock) {
                    if (byName.get(primary) == entry) removeInternal(primary);
                }
            }
        };
    }

    private void removeInternal(String primary) {
        Entry old = byName.remove(primary);
        if (old == null) return;
        for (String a : old.aliases) {
            if (primary.equals(aliasToPrimary.get(a))) aliasToPrimary.remove(a);
        }
    }

    public boolean unregister(String name) {
        String norm = normalize(name);
        synchronized (lock) {
            Entry e = resolveLocked(norm);
            if (e == null) return false;
            removeInternal(e.primary);
            return true;
        }
    }

    public boolean has(String name) {
        synchronized (lock) {
            return resolveLocked(normalize(name)) != null;
        }
    }

    public List<String> names() {
        synchronized (lock) {
            return Collections.unmodifiableList(new ArrayList<String>(byName.keySet()));
        }
    }

    public String description(String name) {
        synchronized (lock) {
            Entry e = resolveLocked(normalize(name));
            return e == null ? "" : e.description;
        }
    }

    public Registration intercept(final Interceptor interceptor) {
        if (interceptor == null) throw new IllegalArgumentException("interceptor is required");
        interceptors.add(interceptor);
        return new Registration() {
            @Override public String name() { return "interceptor." + sequence.incrementAndGet(); }
            @Override public void close() { interceptors.remove(interceptor); }
        };
    }

    private Entry resolveLocked(String name) {
        Entry e = byName.get(name);
        if (e != null) return e;
        String primary = aliasToPrimary.get(name);
        return primary == null ? null : byName.get(primary);
    }

    public CommandResult dispatch(String line) {
        return dispatch(ufmsLocalActor(), line);
    }

    private UfmsParticipant ufmsLocalActor() {
        return Ufms.INSTANCE.identity().local();
    }

    public CommandResult dispatch(UfmsParticipant actor, String line) {
        String raw = line == null ? "" : line.trim();
        if (raw.isEmpty()) return CommandResult.unhandled("empty command");
        String[] tokens = raw.split("\\s+");
        String cmd = normalize(tokens[0]);
        if (cmd.isEmpty()) return CommandResult.unhandled("empty command");
        List<String> args = new ArrayList<String>();
        for (int i = 1; i < tokens.length; i++) {
            if (!tokens[i].isEmpty()) args.add(tokens[i]);
        }
        UfmsParticipant effectiveActor = actor == null ? ufmsLocalActor() : actor;
        CommandContext ctx = new CommandContext(effectiveActor, cmd, args, raw);
        for (Interceptor interceptor : interceptors) {
            try {
                CommandResult res = interceptor.intercept(ctx);
                if (res != null) return res;
            } catch (Throwable t) {
                // Interceptor failures are isolated; the next interceptor/handler still runs.
            }
        }
        final Entry entry;
        synchronized (lock) {
            entry = resolveLocked(cmd);
        }
        if (entry == null) return CommandResult.unhandled("unknown command: " + cmd);
        try {
            CommandResult result = entry.handler.handle(ctx);
            if (result == null) {
                return CommandResult.ok(ctx.reply());
            }
            if (result.handled() && result.message().isEmpty() && !ctx.reply().isEmpty()) {
                return result.success() ? CommandResult.ok(ctx.reply()) : CommandResult.failure(ctx.reply());
            }
            return result;
        } catch (Throwable t) {
            return CommandResult.failure("command failed: "
                    + (t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage()));
        }
    }
}
