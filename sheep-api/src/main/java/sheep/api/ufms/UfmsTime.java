package sheep.api.ufms;

import sheep.api.SheepApi;
import sheep.api.action.ActionResult;
import sheep.api.core.GameReflect;
import sheep.api.game.Calendar;

/** Reserved UFMS time control (pause/resume, speed, day/turn advance). */
public final class UfmsTime {
    private static final String GAME = "aoc.kingdoms.lukasz.jakowski.Game";

    private final Ufms ufms;

    UfmsTime(Ufms ufms) {
        this.ufms = ufms;
    }

    private UfmsProvider provider() {
        return ufms.provider();
    }

    private static UfmsResult from(String action, ActionResult result) {
        return result != null && result.ok() ? UfmsResult.ok(action)
                : UfmsResult.failure(action, result == null ? "action returned no result" : result.reason());
    }

    public UfmsResult pause() {
        UfmsProvider p = provider();
        if (p != null) {
            try {
                UfmsResult r = p.pause();
                if (r != null) return r;
            } catch (Throwable t) {
                return UfmsResult.failure("time.pause", String.valueOf(t.getMessage()));
            }
        }
        try {
            return from("time.pause", SheepApi.actions().pauseGame());
        } catch (Throwable t) {
            return UfmsResult.failure("time.pause", String.valueOf(t.getMessage()));
        }
    }

    public UfmsResult resume() {
        UfmsProvider p = provider();
        if (p != null) {
            try {
                UfmsResult r = p.resume();
                if (r != null) return r;
            } catch (Throwable t) {
                return UfmsResult.failure("time.resume", String.valueOf(t.getMessage()));
            }
        }
        try {
            return from("time.resume", SheepApi.actions().resumeGame());
        } catch (Throwable t) {
            return UfmsResult.failure("time.resume", String.valueOf(t.getMessage()));
        }
    }

    public UfmsResult setSpeed(float speed) {
        UfmsProvider p = provider();
        if (p != null) {
            try {
                UfmsResult r = p.setSpeed(speed);
                if (r != null) return r;
            } catch (Throwable t) {
                return UfmsResult.failure("time.speed", String.valueOf(t.getMessage()));
            }
        }
        try {
            return from("time.speed", SheepApi.actions().setGameSpeed(speed));
        } catch (Throwable t) {
            return UfmsResult.failure("time.speed", String.valueOf(t.getMessage()));
        }
    }

    public UfmsResult advanceDays(int days) {
        if (days <= 0) return UfmsResult.failure("time.advanceDays", "days must be > 0");
        UfmsProvider p = provider();
        if (p != null) {
            try {
                UfmsResult r = p.advanceDays(days);
                if (r != null) return r;
            } catch (Throwable t) {
                return UfmsResult.failure("time.advanceDays", String.valueOf(t.getMessage()));
            }
        }
        try {
            return from("time.advanceDays", SheepApi.actions().advanceDays(days));
        } catch (Throwable t) {
            return UfmsResult.failure("time.advanceDays", String.valueOf(t.getMessage()));
        }
    }

    /** Reserved authoritative turn advance; requires a UFMS provider. */
    public UfmsResult advanceTurns(int turns) {
        if (turns <= 0) return UfmsResult.failure("time.advanceTurns", "turns must be > 0");
        UfmsProvider p = provider();
        if (p != null) {
            try {
                UfmsResult r = p.advanceTurns(turns);
                if (r != null) return r;
            } catch (Throwable t) {
                return UfmsResult.failure("time.advanceTurns", String.valueOf(t.getMessage()));
            }
        }
        return UfmsResult.unsupported("time.advanceTurns",
                "reserved for UFMS authoritative transport provider");
    }

    public boolean isPaused() {
        try {
            Object thread = GameReflect.staticField(GameReflect.cls(GAME), "gameThread");
            return thread != null && !GameReflect.booleanField(thread, "play", true);
        } catch (Throwable t) {
            return false;
        }
    }

    public float speed() {
        try {
            return Calendar.INSTANCE.gameSpeed();
        } catch (Throwable t) {
            return 0f;
        }
    }
}
