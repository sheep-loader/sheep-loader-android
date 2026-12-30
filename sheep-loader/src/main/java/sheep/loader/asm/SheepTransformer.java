package sheep.loader.asm;

import sheep.loader.SheepRuntime;
import sheep.loader.mixin.MixinManager;

import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.IllegalClassFormatException;
import java.security.ProtectionDomain;

/**
 * Composite transformer. Loader core hooks run first (file overlay, game
 * lifecycle, Steam compatibility), then registered generic method hooks, then
 * mod Mixin configs are applied to the resulting bytes.
 */
public final class SheepTransformer implements ClassFileTransformer {
    private final HookTransformer core;
    private final GenericMethodHookTransformer generic = new GenericMethodHookTransformer();
    private final SheepRuntime runtime;

    public SheepTransformer(SheepRuntime runtime) {
        this.runtime = runtime;
        this.core = new HookTransformer(runtime);
    }

    @Override
    public byte[] transform(ClassLoader loader, String className, Class<?> classBeingRedefined,
                            ProtectionDomain protectionDomain, byte[] classfileBuffer) throws IllegalClassFormatException {
        if (className == null) {
            return null;
        }
        byte[] stage = classfileBuffer;
        byte[] coreBytes = null;
        try {
            coreBytes = core.transform(loader, className, classBeingRedefined, protectionDomain, classfileBuffer);
            if (coreBytes != null) {
                stage = coreBytes;
            }
        } catch (Throwable t) {
            runtime.hookFailed(className, "*", "*", "core-transform", t);
        }

        try {
            byte[] genericBytes = generic.transform(className, stage);
            if (genericBytes != null) {
                stage = genericBytes;
            }
        } catch (Throwable t) {
            runtime.hookFailed(className, "*", "*", "generic-method-hook", t);
        }

        byte[] mixed = stage;
        if (MixinManager.isReady() && MixinManager.hasConfigs()) {
            try {
                mixed = MixinManager.applyMixin(className, stage);
            } catch (Throwable t) {
                runtime.recordMixinError(className, t);
            }
        }
        return mixed != classfileBuffer ? mixed : null;
    }
}
