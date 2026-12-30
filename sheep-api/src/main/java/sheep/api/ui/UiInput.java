package sheep.api.ui;

import com.badlogic.gdx.Gdx;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Priority-ordered raw input interceptors. Interceptors run before the custom
 * UI stage and game input; returning true consumes the event and stops further
 * propagation. Higher priority values run first; equal priorities keep
 * registration order.
 */
public final class UiInput {
    public static final UiInput INSTANCE = new UiInput();

    public interface InputInterceptor {
        default boolean keyDown(int keycode) { return false; }
        default boolean keyUp(int keycode) { return false; }
        default boolean keyTyped(char character) { return false; }
        default boolean touchDown(float screenX, float screenY, int pointer, int button) { return false; }
        default boolean touchUp(float screenX, float screenY, int pointer, int button) { return false; }
        default boolean touchDragged(float screenX, float screenY, int pointer) { return false; }
        default boolean touchCancelled(float screenX, float screenY, int pointer, int button) { return false; }
        default boolean mouseMoved(float screenX, float screenY) { return false; }
        default boolean scrolled(float amountX, float amountY) { return false; }
    }

    public interface Registration extends AutoCloseable {
        @Override
        void close();
    }

    private static final class Entry {
        final InputInterceptor interceptor;
        final int priority;
        final long sequence;
        volatile boolean active = true;

        Entry(InputInterceptor interceptor, int priority, long sequence) {
            this.interceptor = interceptor;
            this.priority = priority;
            this.sequence = sequence;
        }
    }

    private static final AtomicLong SEQUENCE = new AtomicLong();
    private static final List<Entry> ENTRIES = new ArrayList<Entry>();

    private UiInput() {
    }

    public Registration register(InputInterceptor interceptor) {
        return register(0, interceptor);
    }

    public Registration register(int priority, InputInterceptor interceptor) {
        if (interceptor == null) throw new IllegalArgumentException("interceptor is required");
        final Entry entry = new Entry(interceptor, priority, SEQUENCE.incrementAndGet());
        synchronized (ENTRIES) {
            int pos = 0;
            while (pos < ENTRIES.size()) {
                Entry cur = ENTRIES.get(pos);
                if (cur.priority > priority || (cur.priority == priority && cur.sequence < entry.sequence)) {
                    pos++;
                } else {
                    break;
                }
            }
            ENTRIES.add(pos, entry);
        }
        return new Registration() {
            @Override public void close() {
                entry.active = false;
                synchronized (ENTRIES) { ENTRIES.remove(entry); }
            }
        };
    }

    public void clear() {
        synchronized (ENTRIES) {
            for (Entry e : ENTRIES) e.active = false;
            ENTRIES.clear();
        }
    }

    private static List<Entry> snapshot() {
        synchronized (ENTRIES) {
            if (ENTRIES.isEmpty()) return Collections.emptyList();
            return new ArrayList<Entry>(ENTRIES);
        }
    }

    private static void logFailure(String event, Throwable t) {
        try {
            if (Gdx.app != null) Gdx.app.error("[sheep-ui]", "Input interceptor failed (" + event + ")", t);
        } catch (Throwable ignored) {
        }
    }

    public boolean dispatchKeyDown(int keycode) {
        for (Entry e : snapshot()) {
            if (!e.active) continue;
            try { if (e.interceptor.keyDown(keycode)) return true; } catch (Throwable t) { logFailure("keyDown", t); }
        }
        return false;
    }

    public boolean dispatchKeyUp(int keycode) {
        for (Entry e : snapshot()) {
            if (!e.active) continue;
            try { if (e.interceptor.keyUp(keycode)) return true; } catch (Throwable t) { logFailure("keyUp", t); }
        }
        return false;
    }

    public boolean dispatchKeyTyped(char character) {
        for (Entry e : snapshot()) {
            if (!e.active) continue;
            try { if (e.interceptor.keyTyped(character)) return true; } catch (Throwable t) { logFailure("keyTyped", t); }
        }
        return false;
    }

    public boolean dispatchTouchDown(float x, float y, int pointer, int button) {
        for (Entry e : snapshot()) {
            if (!e.active) continue;
            try { if (e.interceptor.touchDown(x, y, pointer, button)) return true; } catch (Throwable t) { logFailure("touchDown", t); }
        }
        return false;
    }

    public boolean dispatchTouchUp(float x, float y, int pointer, int button) {
        for (Entry e : snapshot()) {
            if (!e.active) continue;
            try { if (e.interceptor.touchUp(x, y, pointer, button)) return true; } catch (Throwable t) { logFailure("touchUp", t); }
        }
        return false;
    }

    public boolean dispatchTouchDragged(float x, float y, int pointer) {
        for (Entry e : snapshot()) {
            if (!e.active) continue;
            try { if (e.interceptor.touchDragged(x, y, pointer)) return true; } catch (Throwable t) { logFailure("touchDragged", t); }
        }
        return false;
    }

    public boolean dispatchTouchCancelled(float x, float y, int pointer, int button) {
        for (Entry e : snapshot()) {
            if (!e.active) continue;
            try { if (e.interceptor.touchCancelled(x, y, pointer, button)) return true; } catch (Throwable t) { logFailure("touchCancelled", t); }
        }
        return false;
    }

    public boolean dispatchMouseMoved(float x, float y) {
        for (Entry e : snapshot()) {
            if (!e.active) continue;
            try { if (e.interceptor.mouseMoved(x, y)) return true; } catch (Throwable t) { logFailure("mouseMoved", t); }
        }
        return false;
    }

    public boolean dispatchScrolled(float amountX, float amountY) {
        for (Entry e : snapshot()) {
            if (!e.active) continue;
            try { if (e.interceptor.scrolled(amountX, amountY)) return true; } catch (Throwable t) { logFailure("scrolled", t); }
        }
        return false;
    }
}
