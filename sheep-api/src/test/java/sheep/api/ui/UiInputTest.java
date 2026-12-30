package sheep.api.ui;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class UiInputTest {
    @BeforeEach
    void setUp() {
        UiInput.INSTANCE.clear();
    }

    @AfterEach
    void tearDown() {
        UiInput.INSTANCE.clear();
    }

    @Test
    void dispatchesInPriorityOrderAndStopsWhenConsumed() {
        List<String> calls = new ArrayList<String>();
        UiInput.Registration low = UiInput.INSTANCE.register(1, new UiInput.InputInterceptor() {
            @Override public boolean keyDown(int keycode) {
                calls.add("low:" + keycode);
                return false;
            }
        });
        UiInput.Registration high = UiInput.INSTANCE.register(10, new UiInput.InputInterceptor() {
            @Override public boolean keyDown(int keycode) {
                calls.add("high:" + keycode);
                return true;
            }
        });
        UiInput.INSTANCE.register(5, new UiInput.InputInterceptor() {
            @Override public boolean keyDown(int keycode) {
                calls.add("mid:" + keycode);
                return false;
            }
        });

        assertTrue(UiInput.INSTANCE.dispatchKeyDown(42));
        assertEquals(Arrays.asList("high:42"), calls);

        high.close();
        calls.clear();
        assertFalse(UiInput.INSTANCE.dispatchKeyDown(42));
        assertEquals(Arrays.asList("mid:42", "low:42"), calls);
        low.close();
    }

    @Test
    void equalPriorityKeepsRegistrationOrderAndExceptionsAreIsolated() {
        List<String> calls = new ArrayList<String>();
        UiInput.INSTANCE.register(0, new UiInput.InputInterceptor() {
            @Override public boolean touchDown(float x, float y, int pointer, int button) {
                calls.add("first");
                throw new IllegalStateException("boom");
            }
        });
        UiInput.INSTANCE.register(0, new UiInput.InputInterceptor() {
            @Override public boolean touchDown(float x, float y, int pointer, int button) {
                calls.add("second");
                return true;
            }
        });
        assertTrue(UiInput.INSTANCE.dispatchTouchDown(10f, 20f, 0, 0));
        assertEquals(Arrays.asList("first", "second"), calls);
    }

    @Test
    void coversAllInputKindsAndCloseIsIdempotent() {
        List<String> calls = new ArrayList<String>();
        UiInput.Registration reg = UiInput.INSTANCE.register(new UiInput.InputInterceptor() {
            @Override public boolean keyUp(int keycode) { calls.add("ku"); return true; }
            @Override public boolean keyTyped(char character) { calls.add("kt"); return true; }
            @Override public boolean touchUp(float x, float y, int pointer, int button) { calls.add("tu"); return true; }
            @Override public boolean touchDragged(float x, float y, int pointer) { calls.add("td"); return true; }
            @Override public boolean touchCancelled(float x, float y, int pointer, int button) { calls.add("tc"); return true; }
            @Override public boolean mouseMoved(float x, float y) { calls.add("mm"); return true; }
            @Override public boolean scrolled(float amountX, float amountY) { calls.add("sc"); return true; }
        });
        assertTrue(UiInput.INSTANCE.dispatchKeyUp(1));
        assertTrue(UiInput.INSTANCE.dispatchKeyTyped('a'));
        assertTrue(UiInput.INSTANCE.dispatchTouchUp(1f, 2f, 0, 0));
        assertTrue(UiInput.INSTANCE.dispatchTouchDragged(1f, 2f, 0));
        assertTrue(UiInput.INSTANCE.dispatchTouchCancelled(1f, 2f, 0, 0));
        assertTrue(UiInput.INSTANCE.dispatchMouseMoved(1f, 2f));
        assertTrue(UiInput.INSTANCE.dispatchScrolled(0f, 1f));
        assertEquals(Arrays.asList("ku", "kt", "tu", "td", "tc", "mm", "sc"), calls);
        reg.close();
        reg.close();
        assertFalse(UiInput.INSTANCE.dispatchKeyUp(1));
    }
}
