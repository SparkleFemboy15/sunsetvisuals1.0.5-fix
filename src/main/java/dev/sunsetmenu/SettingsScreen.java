package dev.sunsetmenu;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.input.KeyInput;
import net.minecraft.client.util.InputUtil;
import net.minecraft.text.Text;

/** Glass settings menu. Vanilla renderBackground provides the blur. */
public final class SettingsScreen extends Screen {
    private interface Row { String name(); }
    private record Toggle(String name, Supplier<Boolean> get, Consumer<Boolean> set) implements Row {}
    private record Slider(String name, float min, float max, Supplier<Float> get, Consumer<Float> set) implements Row {}
    private record Button(String name, Supplier<String> value, Runnable action) implements Row {}
    /** A HUD switch with a "..." that opens that HUD's own settings page. */
    private record HudToggle(Toggle toggle, int id) implements Row { public String name() { return toggle.name(); } }

    private static final String[] TABS = {"Island", "Appearance", "Notifications", "Other", "HUD", "Visuals", "Effects", "FPS Boost"};

    private final Screen parent;
    private final float[] anim = new float[12];
    private int tab, w, h, px, py, pw, ph, rowH;
    private float open, tabTime, dt;
    private long last;
    private boolean closing, capturing;
    private Slider active;
    private long boostFx;
    private int hudSub = -1;

    public SettingsScreen(Screen parent) {
        super(Text.literal("Sunset Settings"));
        this.parent = parent;
    }

    private List<Row> rows() {
        Config c = Config.get();
        List<Row> r = new ArrayList<>();
        if (!c.enabled) return r;
        if (tab == 0) {
            r.add(toggle("Dynamic Island", () -> c.island, v -> c.island = v));
            r.add(toggle("Avatar", () -> c.avatar, v -> c.avatar = v));
            r.add(toggle("FPS", () -> c.fps, v -> c.fps = v));
            r.add(toggle("Ping", () -> c.ping, v -> c.ping = v));
            r.add(toggle("Game music", () -> c.music, v -> c.music = v));
            r.add(new Slider("Size", 0.7f, 1.8f, () -> c.scale, v -> c.scale = v));
            r.add(new Slider("Position X", 0, 1, () -> c.x, v -> c.x = v));
            r.add(new Slider("Position Y", 0, 1, () -> c.y, v -> c.y = v));
        } else if (tab == 1) {
            String[] colors = {"Sunset Orange", "Amber", "Golden", "Ember"}, anims = {"Spring", "Smooth", "Off"};
            r.add(new Button("Color", () -> colors[c.color], () -> c.color = (c.color + 1) % 4));
            r.add(new Slider("Glow", 0, 1, () -> c.glow, v -> c.glow = v));
            r.add(new Slider("Background opacity", 0.2f, 1, () -> c.opacity, v -> c.opacity = v));
            r.add(new Button("Animation", () -> anims[c.animation], () -> c.animation = (c.animation + 1) % 3));
        } else if (tab == 2) {
            r.add(toggle("Notifications", () -> c.notifications, v -> c.notifications = v));
            r.add(toggle("Module status", () -> c.moduleStatus, v -> c.moduleStatus = v));
            r.add(new Slider("Duration, sec", 1, 10, () -> c.duration, v -> c.duration = v));
            r.add(new Button("Appear style", () -> c.notifyAnimation == 0 ? "Slide" : "Fade",
                    () -> c.notifyAnimation = 1 - c.notifyAnimation));
            r.add(new Button("Test", () -> "Show", () -> Island.notify("Sunset", "This is a notification")));
        } else if (tab == 4) {
            if (hudSub >= 0) {
                hudPage(r, Huds.get(hudSub));
                return r;
            }
            for (Huds.Hud hud : Huds.all())
                r.add(new HudToggle(toggle(hud.title(), () -> hud.cfg().enabled, v -> hud.cfg().enabled = v), hud.id));
            r.add(new Button("HUD Editor", () -> "Open", () -> client.setScreen(new HudEditorScreen(this))));
            r.add(toggle("Cooldowns", () -> c.cooldowns, v -> c.cooldowns = v));
            r.add(toggle("Keystrokes", () -> c.keys, v -> c.keys = v));
            r.add(toggle("Totem counter", () -> c.totems, v -> c.totems = v));
            r.add(toggle("Death point", () -> c.deathPoint, v -> c.deathPoint = v));
            r.add(toggle("Low HP / armor alerts", () -> c.warnings, v -> c.warnings = v));
        } else if (tab == 5) {
            String[] sounds = {"Off", "XP orb", "Arrow", "Amethyst"};
            r.add(toggle("Custom crosshair", () -> c.crosshair, v -> c.crosshair = v));
            r.add(toggle("Hit marker", () -> c.hitMarker, v -> c.hitMarker = v));
            r.add(toggle("Hit sparkles", () -> c.hitParticles, v -> c.hitParticles = v));
            r.add(new Button("Hit sound", () -> sounds[c.hitSound], () -> c.hitSound = (c.hitSound + 1) % 4));
            r.add(toggle("Kill sound", () -> c.deathSound, v -> c.deathSound = v));
            r.add(toggle("Damage numbers", () -> c.damageNumbers, v -> c.damageNumbers = v));
            r.add(new Slider("Field of view", 30, 110, () -> (float) client.options.getFov().getValue(),
                    v -> client.options.getFov().setValue(Math.round(v))));
            r.add(toggle("Static FOV", () -> c.fixedFov, v -> {
                c.fixedFov = v;
                client.options.getFovEffectScale().setValue(v ? 0.0 : 1.0);
            }));
        } else if (tab == 6) {
            r.add(toggle("Target HUD", () -> c.targetHud, v -> c.targetHud = v));
            r.add(toggle("Target ESP", () -> c.targetEsp, v -> c.targetEsp = v));
            r.add(toggle("Jump circle", () -> c.jumpCircle, v -> c.jumpCircle = v));
            r.add(toggle("Player trail", () -> c.trail, v -> c.trail = v));
            r.add(toggle("Petals", () -> c.ambient, v -> c.ambient = v));
            r.add(toggle("Block wave", () -> c.groundWave, v -> c.groundWave = v));
            r.add(toggle("Ground marker", () -> c.groundMarker, v -> c.groundMarker = v));
        } else if (tab == 7) {
            r.add(new Toggle("FPS Boost", () -> c.boost, v -> {
                Boost.set(v);
                if (v) boostFx = System.currentTimeMillis();
                Island.notify("FPS Boost", v ? Boost.LEVELS[c.boostLevel] : "Settings restored");
            }));
            r.add(new Button("Mode", () -> Boost.LEVELS[c.boostLevel], () -> {
                c.boostLevel = (c.boostLevel + 1) % 3;
                if (c.boost) {
                    Boost.set(true);
                    boostFx = System.currentTimeMillis();
                }
            }));
            r.add(new Button("FPS", () -> (c.boost && Boost.fpsBefore > 0 ? "before " + Boost.fpsBefore + "  →  " : "")
                    + "now " + client.getCurrentFps(), () -> {}));
        } else {
            r.add(new Button("Menu key", () -> capturing ? "Press a key…"
                    : InputUtil.Type.KEYSYM.createFromCode(c.key).getLocalizedText().getString(), () -> capturing = true));
            r.add(toggle("Background blur", () -> c.blur, v -> c.blur = v));
            r.add(new Button("Settings", () -> "Reset", () -> {
                if (c.boost) Boost.set(false);
                Config.reset();
            }));
        }
        return r;
    }

    /** Master switch. Turning the mod off also gives back the game options it changed. */
    private void setEnabled(boolean on) {
        Config c = Config.get();
        if (!on) {
            if (c.boost) Boost.set(false);
            Extras.clear();
            TargetEsp.clear();
        }
        if (c.fixedFov) client.options.getFovEffectScale().setValue(on ? 0.0 : 1.0);
        c.enabled = on;
        active = null;
        capturing = false;
        tabTime = 0;
        Config.save();
        if (on) Island.notify("Sunset Visuals", "Enabled");
    }

    /** Sidebar geometry, shared by drawing and clicks. Slot TABS.length is the master switch. */
    private int tabHeight() { return (int) (Math.min(h, w * 0.66f) * 0.056f); }

    private int tabY(int i) {
        return py + (int) (Math.min(h, w * 0.66f) * 0.12f) + i * (int) (tabHeight() * 1.14f);
    }

    private void hudPage(List<Row> r, Huds.Hud hud) {
        Config.HudCfg c = hud.cfg();
        r.add(new Button("Back", hud::title, () -> hudSub = -1));
        r.add(toggle("Enabled", () -> c.enabled, v -> c.enabled = v));
        r.add(new Slider("Scale", 0.5f, 2.5f, () -> c.scale, v -> c.scale = v));
        if (hud.id == Huds.POTIONS) {
            r.add(toggle("Title", () -> c.title, v -> c.title = v));
            r.add(toggle("Effect names", () -> c.names, v -> c.names = v));
            r.add(toggle("Time bar", () -> c.timeBar, v -> c.timeBar = v));
        } else if (hud.id == Huds.ARMOR) {
            String[] modes = {"Bar", "Percent", "Bar + %"};
            r.add(new Button("Durability", () -> modes[c.durability], () -> c.durability = (c.durability + 1) % 3));
            r.add(toggle("Vertical", () -> c.vertical, v -> c.vertical = v));
        }
        r.add(toggle("Background", () -> c.background, v -> c.background = v));
        r.add(toggle("Glass look", () -> c.glass, v -> c.glass = v));
        r.add(new Button("Position & size", () -> "Reset", () -> { hud.resetPos(); hud.resetSize(); }));
    }

    private Toggle toggle(String name, Supplier<Boolean> get, Consumer<Boolean> set) {
        return new Toggle(name, get, v -> {
            set.accept(v);
            if (Config.get().moduleStatus) Island.notify(name, v ? "Enabled" : "Disabled");
        });
    }

    private void left(DrawContext c, String s, float x, float y, float size, float a) {
        Ui.text(c, s, x + Ui.width(s, size) / 2f, y, size, a);
    }

    @Override
    public void renderBackground(DrawContext c, int mouseX, int mouseY, float delta) {
        if (Config.get().blur) super.renderBackground(c, mouseX, mouseY, delta);
        else if (client.world == null) Ui.background(c, width, height, 1);
    }

    @Override
    public void render(DrawContext c, int mouseX, int mouseY, float delta) {
        long now = System.nanoTime();
        dt = last == 0 ? 0 : Math.min((now - last) / 1e9f, 0.05f);
        last = now;
        double s = client.getWindow().getScaleFactor();
        w = client.getWindow().getFramebufferWidth();
        h = client.getWindow().getFramebufferHeight();
        int mx = (int) (mouseX * s), my = (int) (mouseY * s);
        open = Ui.approach(open, closing ? 0 : 1, closing ? 18 : 11, dt);
        tabTime += dt;
        if (closing && open < 0.03f) {
            client.setScreen(!Config.get().enabled && parent instanceof HomeScreen
                    ? new net.minecraft.client.gui.screen.TitleScreen() : parent);
            return;
        }

        c.getMatrices().pushMatrix();
        c.getMatrices().scale((float) (1 / s), (float) (1 / s));
        int accent = Island.COLORS[Config.get().color];
        float unit = Math.min(h, w * 0.66f);
        pw = (int) (unit * 1.2f);
        ph = (int) (unit * 0.74f);
        px = (w - pw) / 2;
        py = (int) ((h - ph) / 2 + (1 - open) * h * 0.04f);
        float r = unit * 0.035f, font = unit * 0.026f;

        Ui.rect(c, px - 1, py - 1, pw + 2, ph + 2, r + 1, Ui.color(0xFFFFFF, 0.2f * open));
        Ui.rect(c, px, py, pw, ph, r, Ui.color(0x1A1228, 0.62f * open));
        c.fill(px + (int) r, py + 1, px + pw - (int) r, py + 2, Ui.color(0xFFFFFF, 0.3f * open));
        left(c, "Sunset", px + unit * 0.04f, py + unit * 0.045f, unit * 0.045f, open);

        int side = (int) (pw * 0.24f), tabH = tabHeight();
        for (int i = 0; i < TABS.length; i++) {
            int ty = tabY(i);
            boolean over = mx >= px + 10 && mx < px + side && my >= ty && my < ty + tabH;
            Ui.rect(c, px + (int) (unit * 0.025f), ty, side - (int) (unit * 0.03f), tabH, r * 0.7f,
                    Ui.color(i == tab ? accent : 0xFFFFFF, (i == tab ? 0.34f : over ? 0.12f : 0.04f) * open));
            left(c, TABS[i], px + unit * 0.045f, ty + (tabH - font) / 2f, font, open * (i == tab ? 1 : 0.72f));
        }

        boolean on = Config.get().enabled;
        Ui.rect(c, px + (int) (unit * 0.025f), tabY(TABS.length), side - (int) (unit * 0.03f), tabH, r * 0.7f,
                Ui.color(on ? accent : 0xFF4A4A, 0.55f * open));
        left(c, on ? "Mod: ON" : "Mod: OFF", px + unit * 0.045f, tabY(TABS.length) + (tabH - font) / 2f, font, open);

        rowH = (int) (unit * 0.066f);
        int rx = px + side + (int) (unit * 0.02f), rw = pw - side - (int) (unit * 0.045f);
        List<Row> rows = rows();
        for (int i = 0; i < rows.size(); i++) {
            Row row = rows.get(i);
            float in = Ui.ease((tabTime - i * 0.03f) / 0.35f), a = open * in;
            int ry = rowY(i), x = rx + (int) ((1 - in) * unit * 0.03f);
            boolean over = mx >= x && mx < x + rw && my >= ry && my < ry + rowH;
            Ui.rect(c, x, ry, rw, rowH, r * 0.7f, Ui.color(0xFFFFFF, (over ? 0.13f : 0.065f) * a));
            left(c, row.name(), x + unit * 0.025f, ry + (rowH - font) / 2f, font, a);
            int end = x + rw - (int) (unit * 0.025f), mid = ry + rowH / 2;
            if (row instanceof Toggle || row instanceof HudToggle) {
                Toggle t = row instanceof HudToggle ht ? ht.toggle() : (Toggle) row;
                anim[i] = Ui.approach(anim[i], t.get().get() ? 1 : 0, 14, dt);
                int tw = (int) (unit * 0.075f), th = (int) (unit * 0.04f), knob = th - 6;
                Ui.rect(c, end - tw, mid - th / 2, tw, th, th, Ui.color(0xFFFFFF, 0.18f * a));
                Ui.rect(c, end - tw, mid - th / 2, tw, th, th, Ui.color(accent, anim[i] * a));
                Ui.rect(c, end - tw + 3 + (int) ((tw - th) * anim[i]), mid - knob / 2, knob, knob, knob, Ui.color(0xFFFFFF, a));
                if (row instanceof HudToggle) Ui.text(c, "•••", end - tw - unit * 0.08f, mid - font / 2f, font, a * 0.7f);
            } else if (row instanceof Slider sl) {
                int sw = (int) (rw * 0.38f), sx = end - sw;
                float v = Ui.clamp((sl.get().get() - sl.min()) / (sl.max() - sl.min()));
                if (active != null && active.name().equals(sl.name()))
                    sl.set().accept(sl.min() + Ui.clamp((mx - sx) / (float) sw) * (sl.max() - sl.min()));
                Ui.rect(c, sx, mid - 3, sw, 6, 3, Ui.color(0xFFFFFF, 0.2f * a));
                Ui.rect(c, sx, mid - 3, (int) (sw * v), 6, 3, Ui.color(accent, a));
                int k = (int) (unit * 0.028f);
                Ui.rect(c, sx + (int) (sw * v) - k / 2, mid - k / 2, k, k, k, Ui.color(0xFFFFFF, a));
            } else if (row instanceof Button b) {
                String value = b.value().get();
                Ui.text(c, value, end - Ui.width(value, font) / 2f, mid - font / 2f, font, a * 0.85f);
            }
        }
        Ui.text(c, on ? "Drag the island with your mouse" : "Sunset Visuals is off", w / 2f, py + ph - unit * 0.045f, font * 0.8f, open * 0.55f);
        float fx = (System.currentTimeMillis() - boostFx) / 1600f;
        if (fx < 1) {
            float a = open * Ui.clamp(fx * 6) * Ui.clamp((1 - fx) * 4);
            int bw = (int) (unit * 0.62f), bh = (int) (unit * 0.17f), bx = (w - bw) / 2;
            int by = (int) ((h - bh) / 2 + (1 - Ui.ease(fx * 3)) * unit * 0.08f);
            Ui.glow(c, bx, by, bw, bh, (int) r, (int) (unit * 0.09f * Ui.ease(fx * 2)), Ui.color(accent, 0.8f * a));
            Ui.rect(c, bx, by, bw, bh, r, Ui.color(0x0E0B16, 0.95f * a));
            Ui.text(c, "FPS BOOST ON", w / 2f, by + bh * 0.16f, unit * 0.045f, a);
            Ui.text(c, Boost.LEVELS[Config.get().boostLevel], w / 2f, by + bh * 0.52f, font, a * 0.75f);
            int line = (int) ((bw - 2 * r) * Ui.ease(fx * 1.4f));
            Ui.rect(c, bx + (int) r, by + (int) (bh * 0.8f), line, 6, 3, Ui.color(accent, a));
        }
        if (on) Island.render(c, w, h);
        c.getMatrices().popMatrix();
    }

    private int rowY(int i) {
        return py + (int) (Math.min(h, w * 0.66f) * 0.045f) + i * (int) (rowH * 1.1f);
    }

    @Override
    public boolean mouseClicked(Click click, boolean doubled) {
        if (closing) return false;
        double s = client.getWindow().getScaleFactor(), x = click.x() * s, y = click.y() * s;
        if (Island.contains(x, y)) {
            if (click.button() == 0) Island.startDrag(x, y);
            else if (click.button() == 1) switchTab(0);
            return true;
        }
        if (click.button() != 0) return false;
        int side = (int) (pw * 0.24f), tabH = tabHeight();
        if (x >= px && x < px + side && y >= tabY(TABS.length) && y < tabY(TABS.length) + tabH) {
            setEnabled(!Config.get().enabled);
            return true;
        }
        for (int i = 0; i < TABS.length; i++) {
            int ty = tabY(i);
            if (x >= px && x < px + side && y >= ty && y < ty + tabH) { switchTab(i); return true; }
        }
        List<Row> rows = rows();
        for (int i = 0; i < rows.size(); i++) {
            if (x < px + side || x >= px + pw || y < rowY(i) || y >= rowY(i) + rowH) continue;
            Row row = rows.get(i);
            if (row instanceof Toggle t) t.set().accept(!t.get().get());
            else if (row instanceof HudToggle ht) {
                float un = Math.min(h, w * 0.66f);
                int rx = px + side + (int) (un * 0.02f), rw = pw - side - (int) (un * 0.045f);
                int end = rx + rw - (int) (un * 0.025f), tw = (int) (un * 0.075f);
                if (x >= end - tw - (int) (un * 0.16f) && x < end - tw) { hudSub = ht.id(); tabTime = 0; }
                else ht.toggle().set().accept(!ht.toggle().get().get());
            }
            else if (row instanceof Slider sl) active = sl;
            else if (row instanceof Button b) b.action().run();
            Config.save();
            return true;
        }
        return false;
    }

    private void switchTab(int i) {
        if (i == tab) return;
        tab = i;
        tabTime = 0;
        capturing = false;
        hudSub = -1;
        for (int k = 0; k < anim.length; k++) anim[k] = 0;
    }

    @Override
    public boolean mouseReleased(Click click) {
        if (active != null) {
            active = null;
            Config.save();
        }
        return true;
    }

    @Override
    public boolean keyPressed(KeyInput input) {
        int key = input.key();
        if (capturing) {
            if (key != 256 && key != 340 && key > 0) { // Esc cancels, Left Shift is not allowed
                Config.get().key = key;
                Config.save();
            }
            capturing = false;
            return true;
        }
        if (key == 256 && tab == 4 && hudSub >= 0) { hudSub = -1; tabTime = 0; return true; }
        if (key == 256 || key == Config.get().key) { close(); return true; }
        return super.keyPressed(input);
    }

    @Override
    public void close() { closing = true; }

    @Override
    public void removed() {
        Config.save();
        client.options.write();
    }

    @Override
    public boolean shouldPause() { return false; }
}
