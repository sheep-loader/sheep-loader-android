package sheep.api.game;

import com.badlogic.gdx.Gdx;
import sheep.api.core.GameReflect;
import sheep.api.hook.HookRegistration;
import sheep.api.hook.MethodHook;
import sheep.api.hook.MethodHookContext;
import sheep.api.hook.MethodHooks;
import sheep.api.raw.Raw;

/** Map coordinates, camera, zoom and map-draw hooks backed by the game's MapCamera/MapCoords/MapScale. */
public final class MapView {
    public static final MapView INSTANCE = new MapView();
    public static final String GAME = "aoc.kingdoms.lukasz.jakowski.Game";
    public static final String CAMERA = "aoc.kingdoms.lukasz.map.map.MapCamera";
    public static final String MAP = "aoc.kingdoms.lukasz.map.map.Map";
    public static final String MAP_DRAW_KEY = MAP + "#drawMap(Lcom/badlogic/gdx/graphics/g2d/SpriteBatch;)V";
    public static final String MAP_DRAW_BORDER_KEY = MAP + "#drawMapBorder(Lcom/badlogic/gdx/graphics/g2d/SpriteBatch;)V";

    private MapView() {
    }

    private static Object callCamera(String method, Object... args) {
        try {
            return Raw.callStatic(CAMERA, method, args);
        } catch (Throwable t) {
            return null;
        }
    }

    private static float number(Object value, float fallback) {
        return value instanceof Number ? ((Number) value).floatValue() : fallback;
    }

    private static Object mapCoords() {
        try {
            return Raw.getStatic(GAME, "mapCoords");
        } catch (Throwable t) {
            return null;
        }
    }

    private static Object mapScale() {
        try {
            return Raw.getStatic(GAME, "mapScale");
        } catch (Throwable t) {
            return null;
        }
    }

    public static float screenToViewX(float screenX, float screenY) {
        return number(callCamera("screenToViewX", Float.valueOf(screenX), Float.valueOf(screenY)), Float.NaN);
    }

    public static float screenToViewY(float screenX, float screenY) {
        return number(callCamera("screenToViewY", Float.valueOf(screenX), Float.valueOf(screenY)), Float.NaN);
    }

    public static float screenToViewX(float screenX, float screenY, float height) {
        return number(callCamera("screenToViewX", Float.valueOf(screenX), Float.valueOf(screenY), Float.valueOf(height)), Float.NaN);
    }

    public static float screenToViewY(float screenX, float screenY, float height) {
        return number(callCamera("screenToViewY", Float.valueOf(screenX), Float.valueOf(screenY), Float.valueOf(height)), Float.NaN);
    }

    public static float mapToScreenX(float mapX, float mapY) {
        return number(callCamera("mapToScreenX", Float.valueOf(mapX), Float.valueOf(mapY)), Float.NaN);
    }

    public static float mapToScreenY(float mapX, float mapY) {
        return number(callCamera("mapToScreenY", Float.valueOf(mapX), Float.valueOf(mapY)), Float.NaN);
    }

    public static float viewToScreenX(float viewX, float viewY) {
        return number(callCamera("viewToScreenX", Float.valueOf(viewX), Float.valueOf(viewY)), Float.NaN);
    }

    public static float viewToScreenY(float viewX, float viewY) {
        return number(callCamera("viewToScreenY", Float.valueOf(viewX), Float.valueOf(viewY)), Float.NaN);
    }

    public static float provinceCenterToScreenX(int provinceId, float height) {
        return number(callCamera("provinceCenterToScreenX", Integer.valueOf(provinceId), Float.valueOf(height)), Float.NaN);
    }

    public static float provinceCenterToScreenY(int provinceId, float height) {
        return number(callCamera("provinceCenterToScreenY", Integer.valueOf(provinceId), Float.valueOf(height)), Float.NaN);
    }

    public static float cameraAngle() {
        return number(callCamera("getAngleNow"), 0f);
    }

    public static float cameraHeight() {
        return number(callCamera("getCameraHeight"), 0f);
    }

    public static float cameraNearMagnification() {
        return number(callCamera("getNearMagnification"), 1f);
    }

    public static boolean cameraTilted() {
        Object v = callCamera("isTilted");
        return v instanceof Boolean && (Boolean) v;
    }

    /** Combined camera projection*view matrix values, or null when unavailable. */
    public static float[] cameraMatrix() {
        Object matrix = callCamera("getCombined");
        if (matrix == null) return null;
        Object val = GameReflect.instanceField(matrix, "val");
        if (val instanceof float[]) return ((float[]) val).clone();
        return null;
    }

    public static int mapX() {
        Object coords = mapCoords();
        return coords == null ? 0 : GameReflect.intField(coords, "iPosX", 0);
    }

    public static int mapY() {
        Object coords = mapCoords();
        return coords == null ? 0 : GameReflect.intField(coords, "iPosY", 0);
    }

    public static void setMapPosition(int x, int y) {
        Object coords = mapCoords();
        if (coords == null) return;
        Raw.call(coords, "setPosX", Integer.valueOf(x));
        Raw.call(coords, "setPosY", Integer.valueOf(y));
    }

    public static void centerOnProvince(int provinceId) {
        Object coords = mapCoords();
        if (coords != null) Raw.call(coords, "centerToProvinceID", Integer.valueOf(provinceId));
    }

    public static void setMapMovementDisabled(boolean disabled) {
        Object coords = mapCoords();
        if (coords != null) Raw.call(coords, "setDisableMovingMap", Boolean.valueOf(disabled));
    }

    public static boolean isMapMovementDisabled() {
        Object coords = mapCoords();
        if (coords == null) return false;
        Object v = GameReflect.call(coords, "getDisableMovingMap", new Class<?>[0]);
        return v instanceof Boolean && (Boolean) v;
    }

    public static float zoom() {
        Object scale = mapScale();
        if (scale == null) return 0f;
        Object v = GameReflect.call(scale, "getCurrentScale", new Class<?>[0]);
        return number(v, 0f);
    }

    public static void setZoom(float scale) {
        Object ms = mapScale();
        if (ms != null) Raw.call(ms, "setCurrentScale", Float.valueOf(scale));
    }

    public static void scrollZoom(int steps) {
        Object ms = mapScale();
        if (ms != null) Raw.call(ms, "scrollScale", Integer.valueOf(steps));
    }

    public static boolean isZoomEnabled() {
        Object ms = mapScale();
        if (ms == null) return false;
        Object v = GameReflect.call(ms, "getEnableScaling", new Class<?>[0]);
        return v instanceof Boolean && (Boolean) v;
    }

    public static void setZoomEnabled(boolean enabled) {
        Object ms = mapScale();
        if (ms != null) Raw.call(ms, "setEnableScaling", Boolean.valueOf(enabled));
    }

    public static float minZoom() {
        Object v = GameReflect.staticField(GameReflect.cls("aoc.kingdoms.lukasz.map.map.MapScale"), "MINSCALE");
        return number(v, 0f);
    }

    public static float maxZoom() {
        Object v = GameReflect.staticField(GameReflect.cls("aoc.kingdoms.lukasz.map.map.MapScale"), "MAXSCALE");
        return number(v, 0f);
    }

    /**
     * Approximate visible view-space bounds [minX, minY, maxX, maxY] derived from
     * screen corners via MapCamera; returns null if the camera or graphics size
     * is unavailable.
     */
    public static float[] visibleViewBounds() {
        try {
            if (Gdx.graphics == null) return null;
            int w = Gdx.graphics.getWidth();
            int h = Gdx.graphics.getHeight();
            float[][] corners = {
                    {screenToViewX(0, 0), screenToViewY(0, 0)},
                    {screenToViewX(w, 0), screenToViewY(w, 0)},
                    {screenToViewX(0, h), screenToViewY(0, h)},
                    {screenToViewX(w, h), screenToViewY(w, h)}
            };
            float minX = Float.POSITIVE_INFINITY, minY = Float.POSITIVE_INFINITY;
            float maxX = Float.NEGATIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY;
            for (float[] c : corners) {
                if (Float.isNaN(c[0]) || Float.isNaN(c[1])) return null;
                minX = Math.min(minX, c[0]);
                maxX = Math.max(maxX, c[0]);
                minY = Math.min(minY, c[1]);
                maxY = Math.max(maxY, c[1]);
            }
            return new float[]{minX, minY, maxX, maxY};
        } catch (Throwable t) {
            return null;
        }
    }

    /** Registers a BEFORE hook on Map.drawMap(SpriteBatch); null if method metadata is unavailable. */
    public static HookRegistration onDrawBefore(Runnable action) {
        if (action == null) throw new IllegalArgumentException("action is required");
        return MethodHooks.INSTANCE.onIfAvailable(MAP_DRAW_KEY, new MethodHook() {
            @Override public void before(MethodHookContext context) { action.run(); }
        });
    }

    public static HookRegistration onDrawAfter(Runnable action) {
        if (action == null) throw new IllegalArgumentException("action is required");
        return MethodHooks.INSTANCE.onIfAvailable(MAP_DRAW_KEY, new MethodHook() {
            @Override public void after(MethodHookContext context) { action.run(); }
        });
    }

    public static HookRegistration onDrawBorderBefore(Runnable action) {
        if (action == null) throw new IllegalArgumentException("action is required");
        return MethodHooks.INSTANCE.onIfAvailable(MAP_DRAW_BORDER_KEY, new MethodHook() {
            @Override public void before(MethodHookContext context) { action.run(); }
        });
    }
}
