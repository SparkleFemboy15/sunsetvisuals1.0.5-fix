package dev.sunsetmenu;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.GameOptions;
import net.minecraft.client.option.SimpleOption;

/**
 * FPS Boost: changes real video options of the game and restores the old values when switched off.
 * It never touches game logic.
 */
public final class Boost {
    public static final String[] LEVELS = {"Balanced", "Performance", "Ultra Performance"};
    public static int fpsBefore;

    /** True when the mod's own decorative effects should be skipped. */
    public static boolean light() { return Config.get().boost && Config.get().boostLevel > 0; }

    public static void set(boolean on) {
        Config cfg = Config.get();
        MinecraftClient client = MinecraftClient.getInstance();
        if (on && !cfg.boost) {
            fpsBefore = client.getCurrentFps();
            cfg.saved = snapshot(client.options);
        }
        if (cfg.saved != null) restore(client.options, cfg.saved);
        cfg.boost = on;
        if (on) apply(client.options, cfg.boostLevel);
        else cfg.saved = null;
        client.options.write();
        Config.save();
    }

    private static void apply(GameOptions o, int level) {
        cap(o.getViewDistance(), new int[]{12, 8, 5}[level]);
        cap(o.getSimulationDistance(), new int[]{10, 6, 5}[level]);
        cap(o.getBiomeBlendRadius(), 2 - level);
        o.getEntityDistanceScaling().setValue(Math.min(o.getEntityDistanceScaling().getValue(), new double[]{1.0, 0.75, 0.5}[level]));
        o.getDistortionEffectScale().setValue(0.0);
        first(o.getChunkBuilderMode()); // fully threaded chunk building: fewer stutters
        if (level == 0) {
            step(o.getCloudRenderMode(), 1); // fast clouds
            step(o.getParticles(), 1);       // decreased particles
            return;
        }
        first(o.getCloudRenderMode()); // clouds off
        last(o.getParticles());        // minimal particles
        o.getEntityShadows().setValue(false);
        o.getEnableVsync().setValue(false);
        o.getMaxFps().setValue(260);   // unlimited
        if (level == 2) o.getAo().setValue(false);
    }

    private static double[] snapshot(GameOptions o) {
        return new double[]{o.getViewDistance().getValue(), o.getSimulationDistance().getValue(),
                o.getBiomeBlendRadius().getValue(), o.getEntityDistanceScaling().getValue(),
                o.getDistortionEffectScale().getValue(), o.getChunkBuilderMode().getValue().ordinal(),
                o.getCloudRenderMode().getValue().ordinal(), o.getParticles().getValue().ordinal(),
                o.getEntityShadows().getValue() ? 1 : 0, o.getEnableVsync().getValue() ? 1 : 0,
                o.getMaxFps().getValue(), o.getAo().getValue() ? 1 : 0};
    }

    private static void restore(GameOptions o, double[] s) {
        o.getViewDistance().setValue((int) s[0]);
        o.getSimulationDistance().setValue((int) s[1]);
        o.getBiomeBlendRadius().setValue((int) s[2]);
        o.getEntityDistanceScaling().setValue(s[3]);
        o.getDistortionEffectScale().setValue(s[4]);
        pick(o.getChunkBuilderMode(), (int) s[5]);
        pick(o.getCloudRenderMode(), (int) s[6]);
        pick(o.getParticles(), (int) s[7]);
        o.getEntityShadows().setValue(s[8] == 1);
        o.getEnableVsync().setValue(s[9] == 1);
        o.getMaxFps().setValue((int) s[10]);
        o.getAo().setValue(s[11] == 1);
    }

    private static void cap(SimpleOption<Integer> o, int max) {
        if (o.getValue() > max) o.setValue(max);
    }

    private static <T extends Enum<T>> void pick(SimpleOption<T> o, int index) {
        T[] values = o.getValue().getDeclaringClass().getEnumConstants();
        o.setValue(values[Math.max(0, Math.min(index, values.length - 1))]);
    }

    private static <T extends Enum<T>> void first(SimpleOption<T> o) { pick(o, 0); }
    private static <T extends Enum<T>> void last(SimpleOption<T> o) { pick(o, Integer.MAX_VALUE); }
    private static <T extends Enum<T>> void step(SimpleOption<T> o, int index) { pick(o, index); }

    private Boost() {}
}
