package dev.sunsetmenu;

import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.input.KeyInput;
import net.minecraft.client.util.InputUtil;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

/**
 * HUD Editor: the world stays visible, every HUD can be grabbed with the mouse.
 * Drag to move, scroll (or the - / + buttons) to resize, hold ALT to move without snapping.
 */
public final class HudEditorScreen extends Screen {
    private final Screen parent;
    private Huds.Hud drag, hover;
    private float open, dt, grabX, grabY, ef;
    private long last;
    private boolean closing, snap = true, guideV, guideH, free;
    private int w, h, mx, my, pctValue = -1;
    private String pctText = "100%";
    private final int[] top = new int[8]; // snap chip, done chip

    public HudEditorScreen(Screen parent) {
        super(Text.literal("HUD Editor"));
        this.parent = parent;
    }

    private static boolean in(int[] r, int o, int x, int y) {
        return x >= r[o] && x < r[o] + r[o + 2] && y >= r[o + 1] && y < r[o + 1] + r[o + 3];
    }

    /** Fills hud.ed with the label chip, its close button and the toolbar. */
    private void chips(Huds.Hud hud) {
        int[] e = hud.ed;
        int ch = (int) (ef * 1.9f), gap = (int) (ef * 0.35f), hx = hud.bx(), hy = hud.by();
        int close = (int) (ch * 0.62f);
        int cw = Ui.width(hud.title(), ef) + (int) (ef * 1.1f) + close + (int) (ef * 0.6f);
        int cy = hy - ch - gap;
        if (cy < 2) cy = hy + hud.ph + gap;
        e[0] = hx; e[1] = cy; e[2] = cw; e[3] = ch;
        e[4] = hx + cw - close - (int) (ef * 0.45f); e[5] = cy + (ch - close) / 2; e[6] = close; e[7] = close;
        int pct = (int) (hud.cfg().scale * 100 + 0.5f);
        if (pct != pctValue) { pctValue = pct; pctText = pct + "%"; }
        int x = hx + cw + gap, bw = ch, pw = Ui.width(pctText, ef) + (int) (ef * 1.2f), rw = Ui.width("Reset", ef) + (int) (ef * 1.2f);
        e[8] = x; e[9] = cy; e[10] = bw; e[11] = ch;
        x += bw + gap / 2;
        e[12] = x; e[13] = cy; e[14] = pw; e[15] = ch;
        x += pw + gap / 2;
        e[16] = x; e[17] = cy; e[18] = bw; e[19] = ch;
        x += bw + gap;
        e[20] = x; e[21] = cy; e[22] = rw; e[23] = ch;
    }

    private boolean overHud(Huds.Hud hud, int x, int y) {
        if (hud.alpha() < 0.02f) return false;
        int hx = hud.bx(), hy = hud.by();
        if (x >= hx && x < hx + hud.pw && y >= hy && y < hy + hud.ph) return true;
        chips(hud);
        int[] e = hud.ed;
        if (in(e, 0, x, y)) return true;
        // the toolbar only exists for the HUD under the cursor, so it only counts for that one
        return hud == hover && x >= e[8] && x < e[20] + e[22] && y >= e[9] && y < e[9] + e[11];
    }

    private Huds.Hud pick(int x, int y) {
        Huds.Hud[] order = Huds.order();
        for (int i = order.length - 1; i >= 0; i--) if (overHud(order[i], x, y)) return order[i];
        return null;
    }

    private void moveDrag() {
        Huds.Hud d = drag;
        float tx = mx - grabX, ty = my - grabY;
        guideV = guideH = false;
        if (snap && !free) {
            float step = h / 54f;
            tx = Math.round(tx / step) * step;
            ty = Math.round(ty / step) * step;
            if (Math.abs(tx + d.pw / 2f - w / 2f) < step * 0.7f) { tx = w / 2f - d.pw / 2f; guideV = true; }
            if (Math.abs(ty + d.ph / 2f - h / 2f) < step * 0.7f) { ty = h / 2f - d.ph / 2f; guideH = true; }
        }
        tx = Math.max(0, Math.min(tx, w - d.pw));
        ty = Math.max(0, Math.min(ty, h - d.ph));
        d.cfg().x = tx / w;
        d.cfg().y = ty / h;
    }

    private void endDrag() {
        drag = null;
        guideV = guideH = false;
        Config.save();
    }

    @Override
    public void renderBackground(DrawContext c, int mouseX, int mouseY, float delta) { /* keep the world sharp */ }

    private void chip(DrawContext c, int x, int y, int cw, int ch, String s, boolean lit, float a) {
        Ui.rect(c, x, y, cw, ch, ch / 2f, Ui.color(lit ? Island.COLORS[Config.get().color] : 0x0E0B16, (lit ? 0.85f : 0.78f) * a));
        Ui.text(c, s, x + cw / 2f, y + (ch - ef) / 2f, ef, a);
    }

    @Override
    public void render(DrawContext c, int mouseX, int mouseY, float delta) {
        long now = System.nanoTime();
        dt = last == 0 ? 0 : Math.min((now - last) / 1e9f, 0.05f);
        last = now;
        double s = client.getWindow().getScaleFactor();
        w = client.getWindow().getFramebufferWidth();
        h = client.getWindow().getFramebufferHeight();
        mx = (int) (mouseX * s);
        my = (int) (mouseY * s);
        open = Ui.approach(open, closing ? 0 : 1, closing ? 18 : 11, dt);
        if (closing && open < 0.03f) { client.setScreen(parent); return; }
        ef = h * 0.0165f;
        free = InputUtil.isKeyPressed(client.getWindow(), GLFW.GLFW_KEY_LEFT_ALT)
                || InputUtil.isKeyPressed(client.getWindow(), GLFW.GLFW_KEY_RIGHT_ALT);

        if (drag != null) {
            if (GLFW.glfwGetMouseButton(client.getWindow().getHandle(), GLFW.GLFW_MOUSE_BUTTON_LEFT) != GLFW.GLFW_PRESS) endDrag();
            else moveDrag();
        }
        Huds.begin(w, h, true);
        hover = drag != null ? drag : closing ? null : pick(mx, my);

        c.getMatrices().pushMatrix();
        c.getMatrices().scale((float) (1 / s), (float) (1 / s));
        int accent = Island.COLORS[Config.get().color];
        c.fill(0, 0, w, h, Ui.color(0x05030C, 0.42f * open));
        float step = h / 27f;
        int line = Ui.color(0xFFFFFF, 0.045f * open);
        for (float gx = 0; gx < w; gx += step) c.fill(Math.round(gx), 0, Math.round(gx) + 1, h, line);
        for (float gy = 0; gy < h; gy += step) c.fill(0, Math.round(gy), w, Math.round(gy) + 1, line);
        if (drag != null) {
            if (guideV) c.fill(w / 2 - 1, 0, w / 2 + 1, h, Ui.color(accent, 0.55f * open));
            if (guideH) c.fill(0, h / 2 - 1, w, h / 2 + 1, Ui.color(accent, 0.55f * open));
        }

        for (Huds.Hud hud : Huds.order()) {
            if (hud.alpha() < 0.012f) continue;
            int x = hud.bx(), y = hud.by();
            boolean grabbed = hud == drag;
            if (grabbed) {
                Ui.glow(c, x, y, hud.pw, hud.ph, (int) (ef * 1.2f), (int) (ef * 1.5f), Ui.color(accent, 0.55f * open));
            }
            hud.draw(c);
            int t = Math.max(1, h / 700);
            if (grabbed) Ui.frame(c, x - t * 2, y - t * 2, hud.pw + t * 4, hud.ph + t * 4, t * 2, Ui.color(accent, open));
            else Ui.frame(c, x - t, y - t, hud.pw + t * 2, hud.ph + t * 2, t,
                    Ui.color(0xFFFFFF, (hud == hover ? 0.5f : 0.14f) * open));

            // label chip with a close / restore button
            chips(hud);
            int[] e = hud.ed;
            boolean on = hud.cfg().enabled;
            float la = open * (hud == hover || grabbed ? 1 : 0.8f);
            Ui.rect(c, e[0], e[1], e[2], e[3], e[3] / 2f, Ui.color(0x0E0B16, 0.8f * la));
            Ui.text(c, hud.title(), e[0] + ef * 0.7f + Ui.width(hud.title(), ef) / 2f, e[1] + (e[3] - ef) / 2f, ef, la);
            boolean overClose = in(e, 4, mx, my);
            Ui.rect(c, e[4], e[5], e[6], e[7], e[6] / 2f, Ui.color(on ? 0xFFFFFF : accent, (overClose ? 0.35f : 0.16f) * la));
            Ui.text(c, on ? "×" : "+", e[4] + e[6] / 2f, e[5] + (e[7] - ef) / 2f, ef, la);

            if (hud == hover && !grabbed) {
                String[] label = {"-", pctText, "+", "Reset"};
                for (int k = 0; k < 4; k++) {
                    int o = 8 + k * 4;
                    boolean over = in(e, o, mx, my);
                    Ui.rect(c, e[o], e[o + 1], e[o + 2], e[o + 3], e[o + 3] / 2f, Ui.color(over ? accent : 0x0E0B16, (over ? 0.8f : 0.8f) * open));
                    Ui.text(c, label[k], e[o] + e[o + 2] / 2f, e[o + 1] + (e[o + 3] - ef) / 2f, ef, open);
                }
            }
        }

        // top bar
        int ch = (int) (ef * 2f), pad = (int) (ef * 0.8f), y0 = (int) (ef * 1.4f);
        String title = "HUD Editor", snapText = snap ? "Snap: On" : "Snap: Off";
        int tw = Ui.width(title, ef * 1.1f), sw = Ui.width(snapText, ef) + pad * 2, dw = Ui.width("Done", ef) + pad * 2;
        int total = pad + tw + pad + sw + pad / 2 + dw + pad;
        int x0 = (w - total) / 2;
        float ta = open;
        Ui.rect(c, x0 - 1, y0 - 1, total + 2, ch + 2, (ch + 2) / 2f, Ui.color(0xFFFFFF, 0.14f * ta));
        Ui.rect(c, x0, y0, total, ch, ch / 2f, Ui.color(0x0E0B16, 0.82f * ta));
        Ui.text(c, title, x0 + pad + tw / 2f, y0 + (ch - ef * 1.1f) / 2f, ef * 1.1f, ta);
        int cx = x0 + pad + tw + pad, cyy = y0 + (ch - (int) (ch * 0.78f)) / 2, chh = (int) (ch * 0.78f);
        top[0] = cx; top[1] = cyy; top[2] = sw; top[3] = chh;
        chip(c, cx, cyy, sw, chh, snapText, in(top, 0, mx, my), ta);
        cx += sw + pad / 2;
        top[4] = cx; top[5] = cyy; top[6] = dw; top[7] = chh;
        chip(c, cx, cyy, dw, chh, "Done", in(top, 4, mx, my), ta);
        Ui.text(c, "Drag to move   •   Scroll to resize   •   Hold ALT for free movement", w / 2f, h - ef * 3.2f, ef, open * 0.7f);
        c.getMatrices().popMatrix();
    }

    @Override
    public boolean mouseClicked(Click click, boolean doubled) {
        if (closing || click.button() != 0) return false;
        double s = client.getWindow().getScaleFactor();
        int x = (int) (click.x() * s), y = (int) (click.y() * s);
        if (in(top, 4, x, y)) { close(); return true; }
        if (in(top, 0, x, y)) { snap = !snap; return true; }
        if (hover != null) {
            chips(hover);
            int[] e = hover.ed;
            Config.HudCfg cfg = hover.cfg();
            if (in(e, 4, x, y)) { cfg.enabled = !cfg.enabled; Config.save(); return true; }
            if (x >= e[8] && x < e[20] + e[22] && y >= e[9] && y < e[9] + e[11]) {
                if (in(e, 8, x, y)) cfg.scale = Math.max(0.5f, cfg.scale / 1.1f);
                else if (in(e, 12, x, y)) cfg.scale = 1;
                else if (in(e, 16, x, y)) cfg.scale = Math.min(2.5f, cfg.scale * 1.1f);
                else if (in(e, 20, x, y)) hover.resetPos();
                else return true;
                Config.save();
                return true;
            }
        }
        Huds.Hud hit = pick(x, y);
        if (hit == null) return true;
        drag = hit;
        Huds.bringToFront(hit);
        grabX = x - hit.bx();
        grabY = y - hit.by();
        return true;
    }

    @Override
    public boolean mouseReleased(Click click) {
        if (drag != null) endDrag();
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        if (hover == null || vertical == 0) return false;
        Config.HudCfg cfg = hover.cfg();
        cfg.scale = Math.max(0.5f, Math.min(2.5f, cfg.scale * (vertical > 0 ? 1.07f : 1 / 1.07f)));
        return true;
    }

    @Override
    public boolean keyPressed(KeyInput input) {
        if (input.key() == 256 || input.key() == Config.get().key) { close(); return true; }
        return super.keyPressed(input);
    }

    @Override
    public void close() { closing = true; }

    @Override
    public void removed() { Config.save(); }

    @Override
    public boolean shouldPause() { return false; }
}
