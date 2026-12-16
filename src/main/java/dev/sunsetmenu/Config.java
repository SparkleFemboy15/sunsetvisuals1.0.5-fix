package dev.sunsetmenu;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.client.MinecraftClient;

/** Settings, stored in config/sunsetmenu.json. */
public final class Config {
    public boolean enabled = true, targetEsp = true, island = true, avatar = true, fps = true, ping = true, music = true,
            notifications = true, moduleStatus = true, blur = true,
            cooldowns = true, keys = true, totems = true, deathPoint = true,
            warnings = true, crosshair = true, hitMarker = true, hitParticles = true, deathSound = true,
            damageNumbers = true, fixedFov = false,
            boost = false, groundWave = true, groundMarker = true,
            targetHud = true, jumpCircle = true, trail = false, ambient = false;
    public HudCfg inventoryHud = HudCfg.at(0.80f, 0.52f, true), potionsHud = HudCfg.at(0.84f, 0.08f, false),
            armorHud = HudCfg.at(0.62f, 0.90f, false);
    public int hitSound = 1, boostLevel = 1;
    public double[] saved;
    public float scale = 1, opacity = 0.82f, x = 0.40f, y = 0.02f, glow = 0.6f, duration = 3;
    public int color = 0, animation = 0, notifyAnimation = 0, key = 344; // 344 = Right Shift

    /** Settings of one movable HUD. Position is a fraction of the window, so it survives any resolution. */
    public static final class HudCfg {
        public boolean enabled = true, background = true, glass, vertical, title = true, names = true, timeBar = true;
        public int durability = 2; // 0 bar, 1 percent, 2 both
        public float x, y, scale = 1;

        public HudCfg() {} // required by Gson so that the defaults above apply to old config files

        static HudCfg at(float x, float y, boolean glass) {
            HudCfg c = new HudCfg();
            c.x = x;
            c.y = y;
            c.glass = glass;
            return c;
        }

        HudCfg fix(float defX, float defY) {
            if (Float.isNaN(x) || Float.isNaN(y)) { x = defX; y = defY; }
            x = Ui.clamp(x);
            y = Ui.clamp(y);
            scale = Float.isNaN(scale) ? 1 : Math.max(0.5f, Math.min(scale, 2.5f));
            durability = Math.floorMod(durability, 3);
            return this;
        }
    }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static Config instance;

    private static Path file() {
        return MinecraftClient.getInstance().runDirectory.toPath().resolve("config").resolve("sunsetmenu.json");
    }

    public static Config get() {
        if (instance == null) {
            try {
                instance = GSON.fromJson(Files.readString(file()), Config.class);
            } catch (Exception e) {
                instance = null; // missing or damaged file: use defaults
            }
            if (instance == null) instance = new Config();
            instance.sanitize();
        }
        return instance;
    }

    private void sanitize() {
        inventoryHud = (inventoryHud == null ? HudCfg.at(0.80f, 0.52f, true) : inventoryHud).fix(0.80f, 0.52f);
        potionsHud = (potionsHud == null ? HudCfg.at(0.84f, 0.08f, false) : potionsHud).fix(0.84f, 0.08f);
        armorHud = (armorHud == null ? HudCfg.at(0.62f, 0.90f, false) : armorHud).fix(0.62f, 0.90f);
        scale = Math.max(0.7f, Math.min(scale, 1.8f));
        opacity = Math.max(0.2f, Math.min(opacity, 1));
        x = Ui.clamp(x);
        y = Ui.clamp(y);
        glow = Ui.clamp(glow);
        duration = Math.max(1, Math.min(duration, 10));
        color = Math.floorMod(color, 4);
        boostLevel = Math.floorMod(boostLevel, 3);
        if (saved != null && saved.length != 12) saved = null;
        hitSound = Math.floorMod(hitSound, 4);
        animation = Math.floorMod(animation, 3);
        notifyAnimation = Math.floorMod(notifyAnimation, 2);
    }

    public static void save() {
        try {
            Files.createDirectories(file().getParent());
            Files.writeString(file(), GSON.toJson(get()));
        } catch (Exception e) {
            System.err.println("[sunsetmenu] could not save settings: " + e);
        }
    }

    public static void reset() {
        instance = new Config();
        save();
    }
}
