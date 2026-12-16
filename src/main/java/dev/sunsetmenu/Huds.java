package dev.sunsetmenu;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.effect.StatusEffect;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.util.Identifier;

/**
 * Inventory, Potions and Armor HUDs. All three share one pipeline: update state, measure,
 * place (smoothly), draw. Coordinates are physical window pixels; positions are stored as
 * fractions of the window, so they survive resolution changes and never leave the screen.
 */
public final class Huds {
    public static final int INVENTORY = 0, POTIONS = 1, ARMOR = 2;

    private static final EquipmentSlot[] SLOTS = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
    private static final Identifier[] EMPTY = {Identifier.of("minecraft", "container/slot/helmet"),
            Identifier.of("minecraft", "container/slot/chestplate"), Identifier.of("minecraft", "container/slot/leggings"),
            Identifier.of("minecraft", "container/slot/boots")};
    private static final String[] ROMAN = {"", "I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X"};
    private static final String[] NUMBERS = new String[101];
    private static final String[] PERCENT = new String[101];

    private static final Hud[] ALL = {new Hud(INVENTORY, "Inventory HUD", 0.80f, 0.52f),
            new Hud(POTIONS, "Potions HUD", 0.84f, 0.08f), new Hud(ARMOR, "Armor HUD", 0.62f, 0.90f)};
    /** Draw order, last is on top. The editor moves the grabbed HUD to the end. */
    private static final Hud[] ORDER = ALL.clone();

    // ---- state shared between frames (render thread only) ----
    private static final List<EffectView> VIEWS = new ArrayList<>(8);
    private static final List<EffectView> DEMO = new ArrayList<>(2);
    private static float effectSum;
    private static final Item[] armorItem = new Item[4];
    private static final float[] armorPop = new float[4], armorShown = new float[4];
    private static final Item[] invItem = new Item[27];
    private static final int[] invCount = new int[27];
    private static final float[] invFlash = new float[27];
    private static long lastNs;
    private static int lastW, lastH;
    private static float dt;

    static {
        DEMO.add(EffectView.demo("speed", "Speed II", "3m0s", 0x7CAFC6, 0.8f));
        DEMO.add(EffectView.demo("strength", "Strength I", "1m30s", 0x932423, 0.45f));
    }

    public static Hud[] all() { return ALL; }
    public static Hud[] order() { return ORDER; }
    public static Hud get(int id) { return ALL[id]; }

    public static void bringToFront(Hud hud) {
        int at = 0;
        while (ORDER[at] != hud) at++;
        System.arraycopy(ORDER, at + 1, ORDER, at, ORDER.length - at - 1);
        ORDER[ORDER.length - 1] = hud;
    }

    /** Forget everything tied to the old world. */
    public static void reset() {
        VIEWS.clear();
        effectSum = 0;
        for (int i = 0; i < 4; i++) { armorItem[i] = null; armorPop[i] = 0; }
        java.util.Arrays.fill(invItem, null);
        java.util.Arrays.fill(invCount, 0);
        java.util.Arrays.fill(invFlash, 0);
    }

    // =====================================================================================
    // Entry points
    // =====================================================================================

    /** Called from the in-game HUD. */
    public static void render(DrawContext c, int w, int h) {
        if (!Config.get().enabled || MinecraftClient.getInstance().player == null) return;
        begin(w, h, false);
        for (Hud hud : ORDER) hud.draw(c);
    }

    /** Updates state and layout for this frame. The editor calls it too. */
    public static void begin(int w, int h, boolean editing) {
        long now = System.nanoTime();
        dt = lastNs == 0 ? 0 : Math.min((now - lastNs) / 1e9f, 0.05f);
        lastNs = now;
        boolean resized = w != lastW || h != lastH;
        lastW = w;
        lastH = h;
        ClientPlayerEntity player = MinecraftClient.getInstance().player;
        if (player == null) return;
        updateEffects(player);
        updateArmor(player);
        updateInventory(player);
        for (Hud hud : ALL) hud.step(w, h, editing, resized);
    }

    // =====================================================================================
    // State updates
    // =====================================================================================

    private static void updateEffects(ClientPlayerEntity player) {
        for (int i = 0; i < VIEWS.size(); i++) VIEWS.get(i).present = false;
        for (StatusEffectInstance e : player.getStatusEffects()) {
            EffectView v = null;
            for (int i = 0; i < VIEWS.size() && v == null; i++)
                if (VIEWS.get(i).effect.equals(e.getEffectType())) v = VIEWS.get(i);
            if (v == null) VIEWS.add(v = new EffectView(e.getEffectType()));
            v.present = true;
            v.update(e);
        }
        float sum = 0;
        for (int i = VIEWS.size() - 1; i >= 0; i--) {
            EffectView v = VIEWS.get(i);
            v.anim = Ui.approach(v.anim, v.present ? 1 : 0, 11, dt);
            if (!v.present && v.anim < 0.01f) VIEWS.remove(i);
            else sum += v.anim;
        }
        effectSum = sum;
    }

    private static float wear(ItemStack s) {
        return !s.isDamageable() || s.getMaxDamage() <= 0 ? 1 : Math.max(0, 1 - s.getDamage() / (float) s.getMaxDamage());
    }

    private static void updateArmor(ClientPlayerEntity player) {
        for (int i = 0; i < 4; i++) {
            ItemStack s = player.getEquippedStack(SLOTS[i]);
            Item item = s.isEmpty() ? null : s.getItem();
            if (item != armorItem[i]) {
                armorItem[i] = item;
                armorPop[i] = 1;
                armorShown[i] = wear(s);
            }
            armorPop[i] = Ui.approach(armorPop[i], 0, 7, dt);
            armorShown[i] = Ui.approach(armorShown[i], wear(s), 10, dt);
        }
    }

    private static void updateInventory(ClientPlayerEntity player) {
        for (int i = 0; i < 27; i++) {
            ItemStack s = player.getInventory().getStack(9 + i);
            Item item = s.isEmpty() ? null : s.getItem();
            int count = s.isEmpty() ? 0 : s.getCount();
            if (item != invItem[i] || count != invCount[i]) {
                invItem[i] = item;
                invCount[i] = count;
                invFlash[i] = 1;
            }
            invFlash[i] = Ui.approach(invFlash[i], 0, 6, dt);
        }
    }

    // =====================================================================================
    // Drawing helpers
    // =====================================================================================

    private static int accent() { return Island.COLORS[Config.get().color]; }

    private static String number(int n) {
        if (n < 0 || n > 100) return Integer.toString(n);
        String s = NUMBERS[n];
        return s != null ? s : (NUMBERS[n] = Integer.toString(n));
    }

    private static String percent(int n) {
        n = Math.max(0, Math.min(100, n));
        String s = PERCENT[n];
        return s != null ? s : (PERCENT[n] = n + "%");
    }

    private static int mix(int a, int b, float t) {
        int r = (int) (((a >> 16) & 255) * (1 - t) + ((b >> 16) & 255) * t);
        int g = (int) (((a >> 8) & 255) * (1 - t) + ((b >> 8) & 255) * t);
        int bl = (int) ((a & 255) * (1 - t) + (b & 255) * t);
        return (r << 16) | (g << 8) | bl;
    }

    /** Wear colour: mint when new, amber when half gone, red when nearly broken. */
    private static int wearColor(float f) {
        return f > 0.5f ? mix(0xFFD84A, 0x62F0C8, (f - 0.5f) * 2) : mix(0xFF4A4A, 0xFFD84A, f * 2);
    }

    private static void panel(DrawContext c, Config.HudCfg cfg, int x, int y, int w, int h, float r, float a) {
        if (!cfg.background || a < 0.01f) return;
        if (cfg.glass) {
            Ui.rect(c, x - 1, y - 1, w + 2, h + 2, r + 1, Ui.color(0xFFFFFF, 0.22f * a));
            Ui.rect(c, x, y, w, h, r, Ui.color(0x9FB4E8, 0.24f * a));
            c.fill(x + (int) r, y + 1, x + w - (int) r, y + 2, Ui.color(0xFFFFFF, 0.38f * a));
        } else {
            Ui.rect(c, x - 1, y - 1, w + 2, h + 2, r + 1, Ui.color(0xFFFFFF, 0.10f * a));
            Ui.rect(c, x, y, w, h, r, Ui.color(0x0E0B16, 0.68f * a));
            c.fill(x + (int) r, y + 1, x + w - (int) r, y + 2, Ui.color(0xFFFFFF, 0.12f * a));
        }
    }

    /** Draws an item centred on (cx, cy). Item rendering has no alpha, so fading shrinks it instead. */
    private static void item(DrawContext c, ItemStack stack, float cx, float cy, float size, float a) {
        if (a < 0.06f) return;
        float s = size * (0.7f + 0.3f * Ui.ease(a));
        var m = c.getMatrices();
        m.pushMatrix();
        m.translate(Math.round(cx - s / 2), Math.round(cy - s / 2));
        float k = s / 16f;
        m.scale(k, k);
        c.drawItem(stack, 0, 0);
        m.popMatrix();
    }

    private static void sprite(DrawContext c, Identifier id, int x, int y, int size, int argb) {
        c.drawGuiTexture(RenderPipelines.GUI_TEXTURED, id, x, y, size, size, argb);
    }

    private static void left(DrawContext c, String s, float x, float y, float px, float a) {
        Ui.text(c, s, x + Ui.width(s, px) / 2f, y, px, a);
    }

    private static void right(DrawContext c, String s, float x, float y, float px, float a) {
        Ui.text(c, s, x - Ui.width(s, px) / 2f, y, px, a);
    }

    private static void bar(DrawContext c, int x, int y, int w, int h, float fill, int rgb, float a) {
        Ui.rect(c, x, y, w, h, h / 2f, Ui.color(0xFFFFFF, 0.16f * a));
        if (fill > 0.001f) Ui.rect(c, x, y, Math.max(h, (int) (w * Math.min(1, fill))), h, h / 2f, Ui.color(rgb, a));
    }

    // =====================================================================================
    // Potion rows
    // =====================================================================================

    private static final class EffectView {
        final RegistryEntry<StatusEffect> effect;
        Identifier icon;
        String name, time = "";
        int amp = -1, color, max, sec = -2, nameW, timeW, wPx = -1;
        float anim, progress = 1;
        boolean present;

        EffectView(RegistryEntry<StatusEffect> effect) {
            this.effect = effect;
            if (effect != null) {
                Identifier id = Registries.STATUS_EFFECT.getId(effect.value());
                icon = Identifier.of(id.getNamespace(), "mob_effect/" + id.getPath());
                color = effect.value().getColor();
            }
        }

        static EffectView demo(String id, String name, String time, int color, float progress) {
            EffectView v = new EffectView(null);
            v.icon = Identifier.of("minecraft", "mob_effect/" + id);
            v.name = name;
            v.time = time;
            v.color = color;
            v.progress = progress;
            v.anim = 1;
            return v;
        }

        void update(StatusEffectInstance e) {
            if (e.getAmplifier() != amp || name == null) {
                amp = e.getAmplifier();
                name = effect.value().getName().getString() + " " + (amp + 1 <= 10 ? ROMAN[amp + 1] : number(amp + 1));
                wPx = -1;
            }
            int d = e.getDuration();
            if (d > max) max = d;
            int s = e.isInfinite() ? -1 : (d + 19) / 20;
            if (s != sec) {
                sec = s;
                time = s < 0 ? "∞" : s >= 3600 ? s / 3600 + "h" + (s / 60) % 60 + "m"
                        : s >= 60 ? s / 60 + "m" + s % 60 + "s" : s + "s";
                wPx = -1;
            }
            progress = s < 0 || max <= 0 ? 1 : Math.min(1, d / (float) max);
        }

        void measure(int px) {
            if (wPx == px) return;
            wPx = px;
            nameW = Ui.width(name, px);
            timeW = Ui.width(time, px);
        }
    }

    // =====================================================================================
    // One HUD
    // =====================================================================================

    public static final class Hud {
        public final int id;
        private final String title;
        private final float defX, defY;
        /** Size in window pixels at the current (animated) scale. */
        public int pw, ph;
        /** Scratch space for the editor, so it never allocates per frame. */
        public final int[] ed = new int[24];
        private float shownX, shownY, shownScale = 1, alpha, potW, u;
        private boolean placed, init, editing;

        Hud(int id, String title, float defX, float defY) {
            this.id = id;
            this.title = title;
            this.defX = defX;
            this.defY = defY;
        }

        public String title() { return title; }

        public Config.HudCfg cfg() {
            Config c = Config.get();
            return id == INVENTORY ? c.inventoryHud : id == POTIONS ? c.potionsHud : c.armorHud;
        }

        public int bx() { return Math.round(shownX); }
        public int by() { return Math.round(shownY); }
        public float alpha() { return alpha; }

        public void resetPos() {
            cfg().x = defX;
            cfg().y = defY;
            Config.save();
        }

        public void resetSize() {
            cfg().scale = 1;
            Config.save();
        }

        void step(int w, int h, boolean editing, boolean snap) {
            Config.HudCfg cfg = cfg();
            this.editing = editing;
            boolean on = Config.get().enabled && cfg.enabled;
            float target = on ? 1 : editing ? 0.32f : 0;
            if (id == POTIONS && on && !editing && effectSum < 0.01f) target = 0;
            alpha = Ui.approach(alpha, target, 12, dt);
            if (!init) { shownScale = cfg.scale; init = true; }
            shownScale = Ui.approach(shownScale, cfg.scale, 14, dt);
            measure(h);
            float tx = Math.max(0, Math.min(cfg.x * w, w - pw)), ty = Math.max(0, Math.min(cfg.y * h, h - ph));
            if (!placed || snap) {
                shownX = tx;
                shownY = ty;
                placed = true;
            } else {
                shownX = Ui.approach(shownX, tx, 26, dt);
                shownY = Ui.approach(shownY, ty, 26, dt);
            }
        }

        private List<EffectView> list() { return editing && VIEWS.isEmpty() ? DEMO : VIEWS; }

        private void measure(int h) {
            Config.HudCfg cfg = cfg();
            u = h * 0.034f * shownScale;
            if (id == INVENTORY) {
                float pad = u * 0.3f, cell = u * 1.22f, gap = u * 0.1f;
                pw = Math.round(pad * 2 + cell * 9 + gap * 8);
                ph = Math.round(pad * 2 + cell * 3 + gap * 2);
            } else if (id == ARMOR) {
                float pad = u * 0.28f, cell = u * 1.3f, gap = u * 0.16f, slotH = cell + (cfg.durability != 1 ? u * 0.28f : 0);
                if (cfg.vertical) {
                    pw = Math.round(pad * 2 + cell + (cfg.durability >= 1 ? gap + u * 1.55f : 0));
                    ph = Math.round(pad * 2 + slotH * 4 + gap * 3);
                } else {
                    pw = Math.round(pad * 2 + cell * 4 + gap * 3);
                    ph = Math.round(pad * 2 + slotH + (cfg.durability >= 1 ? u * 0.52f : 0));
                }
            } else {
                List<EffectView> list = list();
                float px = u * 0.42f, pad = u * 0.3f, rows = list == VIEWS ? effectSum : list.size(), widest = 0;
                for (int i = 0; i < list.size(); i++) {
                    EffectView v = list.get(i);
                    if (v.name == null) continue;
                    v.measure(Math.round(px));
                    widest = Math.max(widest, (cfg.names ? v.nameW + u * 0.4f : 0) + v.timeW);
                }
                float want = Math.max(u * 5.2f, pad * 2 + u * 0.95f + u * 0.3f + widest + u * 0.3f);
                potW = potW == 0 ? want : Ui.approach(potW, want, 14, dt);
                pw = Math.round(potW);
                ph = Math.round(pad * 2 + (cfg.title ? u * 1.0f : 0) + rows * u * 1.1f);
            }
        }

        void draw(DrawContext c) {
            if (alpha < 0.012f || pw <= 0) return;
            if (id == INVENTORY) drawInventory(c);
            else if (id == ARMOR) drawArmor(c);
            else drawPotions(c);
        }

        private void drawInventory(DrawContext c) {
            ClientPlayerEntity player = MinecraftClient.getInstance().player;
            if (player == null) return;
            Config.HudCfg cfg = cfg();
            int x = bx(), y = by(), accent = accent();
            float a = alpha, pad = u * 0.3f, cell = u * 1.22f, gap = u * 0.1f;
            panel(c, cfg, x, y, pw, ph, u * 0.4f, a);
            for (int i = 0; i < 27; i++) {
                int sx = x + Math.round(pad + (i % 9) * (cell + gap)), sy = y + Math.round(pad + (i / 9) * (cell + gap));
                int sz = Math.round(cell);
                Ui.rect(c, sx, sy, sz, sz, u * 0.22f, Ui.color(0xFFFFFF, 0.07f * a));
                if (invFlash[i] > 0.02f) Ui.rect(c, sx, sy, sz, sz, u * 0.22f, Ui.color(accent, 0.3f * invFlash[i] * a));
                ItemStack s = player.getInventory().getStack(9 + i);
                if (s.isEmpty()) continue;
                item(c, s, sx + cell / 2, sy + cell / 2, u * (1 + 0.12f * invFlash[i]), a);
                if (a < 0.4f) continue;
                if (s.getCount() > 1) {
                    String n = number(s.getCount());
                    float px = u * 0.4f;
                    right(c, n, sx + cell - u * 0.06f, sy + cell - px - u * 0.02f, px, a);
                }
                if (s.isItemBarVisible()) {
                    int bh = Math.max(2, Math.round(u * 0.07f)), bw = Math.round(cell * 0.7f);
                    bar(c, sx + (sz - bw) / 2, sy + sz - bh - Math.round(u * 0.05f), bw, bh,
                            s.getItemBarStep() / 13f, s.getItemBarColor(), a);
                }
            }
        }

        private void drawArmor(DrawContext c) {
            ClientPlayerEntity player = MinecraftClient.getInstance().player;
            if (player == null) return;
            Config.HudCfg cfg = cfg();
            int x = bx(), y = by(), accent = accent(), mode = cfg.durability;
            float a = alpha, pad = u * 0.28f, cell = u * 1.3f, gap = u * 0.16f, slotH = cell + (mode != 1 ? u * 0.28f : 0);
            panel(c, cfg, x, y, pw, ph, u * 0.4f, a);
            int sz = Math.round(cell);
            for (int i = 0; i < 4; i++) {
                int sx = cfg.vertical ? x + Math.round(pad) : x + Math.round(pad + i * (cell + gap));
                int sy = cfg.vertical ? y + Math.round(pad + i * (slotH + gap)) : y + Math.round(pad);
                float pop = armorPop[i];
                Ui.rect(c, sx, sy, sz, sz, u * 0.26f, Ui.color(0xFFFFFF, 0.07f * a));
                if (pop > 0.02f) Ui.rect(c, sx, sy, sz, sz, u * 0.26f, Ui.color(accent, 0.34f * pop * a));
                ItemStack s = player.getEquippedStack(SLOTS[i]);
                if (s.isEmpty()) {
                    int icon = Math.round(u * 0.95f);
                    sprite(c, EMPTY[i], sx + (sz - icon) / 2, sy + (sz - icon) / 2, icon, Ui.color(0xFFFFFF, 0.28f * a));
                    continue;
                }
                item(c, s, sx + cell / 2, sy + cell / 2, u * (1 + 0.22f * pop), a);
                if (!s.isDamageable() || a < 0.4f) continue;
                float f = armorShown[i];
                int col = wearColor(f);
                if (mode != 1) {
                    int bh = Math.max(2, Math.round(u * 0.09f)), bw = Math.round(cell * 0.84f);
                    bar(c, sx + (sz - bw) / 2, sy + sz + Math.round(u * 0.08f), bw, bh, f, col, a);
                }
                if (mode >= 1) {
                    String t = percent(Math.round(f * 100));
                    float px = u * 0.36f;
                    if (cfg.vertical) left(c, t, sx + cell + gap, sy + (cell - px) / 2, px, a);
                    else Ui.text(c, t, sx + cell / 2, sy + slotH + u * 0.04f, px, a);
                }
            }
        }

        private void drawPotions(DrawContext c) {
            Config.HudCfg cfg = cfg();
            List<EffectView> list = list();
            int x = bx(), y = by();
            float a = alpha, pad = u * 0.3f, rowH = u * 1.1f, px = u * 0.42f;
            panel(c, cfg, x, y, pw, ph, u * 0.4f, a);
            float cy = y + pad;
            if (cfg.title) {
                Ui.rect(c, x + Math.round(pad), Math.round(cy + u * 0.3f), Math.round(u * 0.22f), Math.round(u * 0.22f), u * 0.11f, Ui.color(accent(), a));
                left(c, "Potions", x + pad + u * 0.45f, cy + u * 0.1f, u * 0.5f, a);
                cy += u * 1.0f;
            }
            float used = 0;
            for (int i = 0; i < list.size(); i++) {
                EffectView v = list.get(i);
                float an = list == VIEWS ? v.anim : 1;
                if (an < 0.01f || v.name == null) continue;
                float e = Ui.ease(an), ea = a * e, ry = cy + used * rowH, dx = (1 - e) * u * 0.8f;
                used += an;
                int rx = Math.round(x + pad + dx);
                Ui.rect(c, rx, Math.round(ry + u * 0.1f), Math.max(2, Math.round(u * 0.07f)), Math.round(rowH - u * 0.3f),
                        u * 0.035f, Ui.color(v.color, ea));
                int icon = Math.round(u * 0.95f);
                sprite(c, v.icon, rx + Math.round(u * 0.2f), Math.round(ry + (rowH - u * 0.2f - icon) / 2f + u * 0.05f), icon, Ui.color(0xFFFFFF, ea));
                float textX = rx + u * 0.2f + icon + u * 0.3f, ty = ry + u * 0.17f;
                if (cfg.names) left(c, v.name, textX, ty, px, ea);
                right(c, v.time, x + pw - pad + dx, ty, px, ea * 0.9f);
                if (cfg.timeBar) {
                    int bh = Math.max(2, Math.round(u * 0.07f)), bx = Math.round(textX), bw = Math.round(x + pw - pad + dx - textX);
                    bar(c, bx, Math.round(ry + rowH - u * 0.3f), Math.max(0, bw), bh, v.progress, v.color, ea);
                }
            }
        }
    }

    private Huds() {}
}
