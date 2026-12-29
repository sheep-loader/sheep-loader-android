package sheep.mobile;

import sheep.api.SheepApi;
import sheep.api.event.TurnStartEvent;
import sheep.loader.api.LoaderContext;
import sheep.loader.api.ModInitializer;

import java.util.ArrayList;
import java.util.List;

/** JVM stand-in for a DEX mod entrypoint; loaded by the fake platform class loader. */
public final class TestCodeMod implements ModInitializer {
    static final List<String> EVENTS = new ArrayList<String>();
    static volatile String loaderVersion;
    static volatile String modId;
    static volatile int modCount;
    static volatile boolean apiPresent;
    static volatile boolean resourceRead;
    static volatile boolean mainThread;
    static volatile boolean embeddedDeclared;
    static volatile boolean embeddedRan;
    static volatile Object embeddedResult;
    static volatile Throwable embeddedError;
    static volatile String extraResource;

    static void resetEmbedded() {
        embeddedDeclared = false;
        embeddedRan = false;
        embeddedResult = null;
        embeddedError = null;
        extraResource = null;
    }

    @Override
    public void onLoad(LoaderContext context) {
        modId = context.mod().id();
        loaderVersion = context.loader().loaderVersion();
        modCount = context.loadedMods().size();
        apiPresent = context.isModLoaded("sheep.api");
        mainThread = context.isMainThread();
        try {
            byte[] bytes = context.readResource("mod.json");
            resourceRead = bytes != null && new String(bytes, java.nio.charset.StandardCharsets.UTF_8).contains("demo.code");
        } catch (Exception e) {
            resourceRead = false;
        }
        try {
            byte[] extra = context.readResource("sheep-info.txt");
            extraResource = extra == null ? null : new String(extra, java.nio.charset.StandardCharsets.UTF_8);
        } catch (Exception e) {
            extraResource = null;
        }
        if (context.hasEmbeddedCode()) {
            embeddedDeclared = true;
            try {
                embeddedResult = context.runEmbeddedCode("from-mod");
                embeddedRan = true;
            } catch (Throwable t) {
                embeddedError = t;
            }
        }
        context.logger().info("test code mod loaded");
        SheepApi.events().on(TurnStartEvent.class, new java.util.function.Consumer<TurnStartEvent>() {
            @Override public void accept(TurnStartEvent e) {
                EVENTS.add("turn:" + e.days());
            }
        });
    }
}
