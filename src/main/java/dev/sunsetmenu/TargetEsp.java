package dev.sunsetmenu;

import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.RenderLayers;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.LivingEntity;
import net.minecraft.util.math.Vec3d;

/**
 * Three comet-like "ghosts": a round glowing head with a tapered tail.
 * Everything is vertex-coloured triangles (no textures), additive and depth tested.
 * The tail is computed from the orbit formula, so there is no history to store.
 */
public final class TargetEsp {
    private static LivingEntity shown;
    private static final int GHOSTS = 3;
    private static final int TAIL_STEPS = 24;
    private static final int DISC_STEPS = 24;
    private static final float TAU = (float) (Math.PI * 2);

    private static final float ORBIT_SPEED = TAU / 2.4f;   // one turn in 2.4 s
    private static final float BOB_SPEED = TAU / 3.3f;     // vertical wave
    private static final float TAIL_SECONDS = 0.30f;

    // fire red, bright orange, gold
    private static final int[][] COLORS = {{255, 42, 16}, {255, 112, 8}, {255, 178, 36}};

    private static float alpha;
    private static long lastFrame;
    private static double anchorX, anchorY, anchorZ;
    private static float width = 0.6f, height = 1.95f;

    // state of the current frame (render thread only)
    private static VertexConsumer out;
    private static MatrixStack.Entry pose;
    private static float cx, cy, cz;                        // feet, camera-relative

    private static final float[] P = new float[3];
    private static final float[][] PATH = new float[TAIL_STEPS + 1][3];
    private static final float[][] SIDE = new float[TAIL_STEPS + 1][3];

    static void clear() {
        alpha = 0;
        shown = null;
    }

    public static void register() {
        WorldRenderEvents.AFTER_ENTITIES.register(TargetEsp::render);
    }

    private static void render(WorldRenderContext context) {
        long now = System.nanoTime();
        float dt = Math.min((now - lastFrame) / 1.0e9f, 0.1f);
        lastFrame = now;

        Config cfg = Config.get();
        var client = MinecraftClient.getInstance();
        var player = client.player;
        if (!cfg.enabled || !cfg.targetEsp || player == null) {
            clear();
            return;
        }
        LivingEntity hit = Extras.target();
        boolean active = hit != null && System.currentTimeMillis() - Extras.hitTime() < 3000
                && hit.isAlive() && !hit.isRemoved() && !hit.isInvisibleTo(player) && player.canSee(hit);
        if (active && hit != shown) {
            shown = hit;
            alpha = 0;
        }
        if (shown == null) return;
        alpha = active ? Math.min(1f, alpha + dt / 0.2f) : Math.max(0f, alpha - dt / 0.5f);
        if (alpha <= 0f) {
            if (!active) shown = null;
            return;
        }

        // While fading out the position stays frozen: a hidden target is never followed.
        if (active) {
            Vec3d p = shown.getLerpedPos(client.getRenderTickCounter().getTickProgress(false));
            anchorX = p.x;
            anchorY = p.y;
            anchorZ = p.z;
            width = shown.getWidth();
            height = shown.getHeight();
        }

        MatrixStack matrices = context.matrices();
        if (matrices == null || context.consumers() == null) return;
        Vec3d camera = context.worldState().cameraRenderState.pos;
        cx = (float) (anchorX - camera.x);
        cy = (float) (anchorY - camera.y);
        cz = (float) (anchorZ - camera.z);
        pose = matrices.peek();
        out = context.consumers().getBuffer(RenderLayers.dragonRays());

        // wrapped every 1056 s, a whole number of orbit, wave and flicker cycles
        float time = (float) ((now % 1_056_000_000_000L) / 1.0e9);
        for (int i = 0; i < GHOSTS; i++) ghost(i, time);

        out = null;
        pose = null;
    }

    private static void orbit(int i, float t, float[] dst) {
        float phase = i * TAU / GHOSTS;
        float angle = t * ORBIT_SPEED + phase;
        float radius = width * 0.5f + 0.46f + 0.05f * (float) Math.sin(t * BOB_SPEED * 2 + phase);
        float level = 0.50f + 0.36f * (float) Math.sin(t * BOB_SPEED + phase * 2 + i);
        dst[0] = cx + (float) Math.cos(angle) * radius;
        dst[1] = cy + height * level;
        dst[2] = cz + (float) Math.sin(angle) * radius;
    }

    private static void ghost(int i, float time) {
        int[] c = COLORS[i];
        float flicker = 0.93f + 0.07f * (float) (Math.sin(time * TAU * 1.5f + i * 2.1f)
                * Math.sin(time * TAU * 0.5f + i));
        float a = alpha * flicker;

        for (int s = 0; s <= TAIL_STEPS; s++) {
            orbit(i, time - TAIL_SECONDS * s / TAIL_STEPS, PATH[s]);
        }
        for (int s = 0; s <= TAIL_STEPS; s++) {
            float[] from = PATH[Math.max(0, s - 1)];
            float[] to = PATH[Math.min(TAIL_STEPS, s + 1)];
            float[] p = PATH[s];
            // side vector = direction x view, so the ribbon always faces the camera
            cross(to[0] - from[0], to[1] - from[1], to[2] - from[2], p[0], p[1], p[2], SIDE[s]);
        }

        tail(0.150f, c[0], c[1], c[2], 0.30f * a);                          // glow
        tail(0.078f, c[0], mix(c[1], 205, 0.35f), mix(c[2], 120, 0.25f), 0.80f * a); // body

        float[] h = PATH[0];
        disc(h, 0.27f, c[0], c[1], c[2], 0.26f * a, 0f);
        disc(h, 0.125f, c[0], mix(c[1], 180, 0.25f), c[2], 0.90f * a, 0.15f * a);
        disc(h, 0.065f, 255, mix(c[1], 240, 0.75f), mix(c[2], 190, 0.70f), 0.95f * a, 0.1f * a);

        // soft light on the ground under each ghost
        ground(h[0], cy + 0.02f, h[2], 0.55f, c, 0.09f * a);
    }

    private static void tail(float half, int r, int g, int b, float a) {
        for (int s = 0; s < TAIL_STEPS; s++) {
            float k0 = 1f - (float) s / TAIL_STEPS;
            float k1 = 1f - (float) (s + 1) / TAIL_STEPS;
            float w0 = half * (float) Math.pow(k0, 0.85f);
            float w1 = half * (float) Math.pow(k1, 0.85f);
            int a0 = byteOf(a * k0 * (float) Math.sqrt(k0));
            int a1 = byteOf(a * k1 * (float) Math.sqrt(k1));
            float[] p = PATH[s], q = PATH[s + 1], u = SIDE[s], v = SIDE[s + 1];
            for (int edge = -1; edge <= 1; edge += 2) {   // bright centre, transparent edges
                float ex = p[0] + u[0] * w0 * edge, ey = p[1] + u[1] * w0 * edge, ez = p[2] + u[2] * w0 * edge;
                float fx = q[0] + v[0] * w1 * edge, fy = q[1] + v[1] * w1 * edge, fz = q[2] + v[2] * w1 * edge;
                tri(p[0], p[1], p[2], a0, ex, ey, ez, 0, fx, fy, fz, 0, r, g, b);
                tri(p[0], p[1], p[2], a0, fx, fy, fz, 0, q[0], q[1], q[2], a1, r, g, b);
            }
        }
    }

    /** Camera-facing soft circle: centre alpha, middle ring, transparent rim. */
    private static void disc(float[] p, float radius, int r, int g, int b, float centre, float rim) {
        cross(0, 1, 0, -p[0], -p[1], -p[2], P);
        float rx = P[0], ry = P[1], rz = P[2];
        cross(-p[0], -p[1], -p[2], rx, ry, rz, P);
        float ux = P[0], uy = P[1], uz = P[2];

        int ac = byteOf(centre);
        int am = byteOf(centre * 0.5f + rim * 0.5f);
        float mid = radius * 0.55f;
        float px = rx, py = ry, pz = rz;
        for (int s = 1; s <= DISC_STEPS; s++) {
            float angle = s * TAU / DISC_STEPS;
            float cos = (float) Math.cos(angle), sin = (float) Math.sin(angle);
            float nx = rx * cos + ux * sin, ny = ry * cos + uy * sin, nz = rz * cos + uz * sin;

            float ax = p[0] + px * mid, ay = p[1] + py * mid, az = p[2] + pz * mid;
            float bx = p[0] + nx * mid, by = p[1] + ny * mid, bz = p[2] + nz * mid;
            float ox = p[0] + px * radius, oy = p[1] + py * radius, oz = p[2] + pz * radius;
            float qx = p[0] + nx * radius, qy = p[1] + ny * radius, qz = p[2] + nz * radius;

            tri(p[0], p[1], p[2], ac, ax, ay, az, am, bx, by, bz, am, r, g, b);
            tri(ax, ay, az, am, ox, oy, oz, 0, qx, qy, qz, 0, r, g, b);
            tri(ax, ay, az, am, qx, qy, qz, 0, bx, by, bz, am, r, g, b);
            px = nx;
            py = ny;
            pz = nz;
        }
    }

    private static void ground(float x, float y, float z, float radius, int[] c, float a) {
        int centre = byteOf(a);
        float px = radius, pz = 0;
        for (int s = 1; s <= DISC_STEPS; s++) {
            float angle = s * TAU / DISC_STEPS;
            float nx = (float) Math.cos(angle) * radius, nz = (float) Math.sin(angle) * radius;
            tri(x, y, z, centre, x + px, y, z + pz, 0, x + nx, y, z + nz, 0, c[0], c[1], c[2]);
            px = nx;
            pz = nz;
        }
    }

    /** Emits a triangle wound towards the camera (which sits at 0,0,0). */
    private static void tri(float ax, float ay, float az, int aa,
                            float bx, float by, float bz, int ba,
                            float dx, float dy, float dz, int da,
                            int r, int g, int b) {
        float ux = bx - ax, uy = by - ay, uz = bz - az;
        float vx = dx - ax, vy = dy - ay, vz = dz - az;
        float facing = (uy * vz - uz * vy) * ax + (uz * vx - ux * vz) * ay + (ux * vy - uy * vx) * az;
        vertex(ax, ay, az, r, g, b, aa);
        if (facing < 0) {
            vertex(bx, by, bz, r, g, b, ba);
            vertex(dx, dy, dz, r, g, b, da);
        } else {
            vertex(dx, dy, dz, r, g, b, da);
            vertex(bx, by, bz, r, g, b, ba);
        }
    }

    private static void vertex(float x, float y, float z, int r, int g, int b, int a) {
        out.vertex(pose, x, y, z).color(r, g, b, a);
    }

    /** Normalised cross product written into dst. */
    private static void cross(float ax, float ay, float az, float bx, float by, float bz, float[] dst) {
        float x = ay * bz - az * by, y = az * bx - ax * bz, z = ax * by - ay * bx;
        float len = (float) Math.sqrt(x * x + y * y + z * z);
        if (len < 1.0e-6f) {
            dst[0] = 1;
            dst[1] = 0;
            dst[2] = 0;
            return;
        }
        dst[0] = x / len;
        dst[1] = y / len;
        dst[2] = z / len;
    }

    private static int mix(int from, int to, float k) {
        return (int) (from + (to - from) * k);
    }

    private static int byteOf(float a) {
        return Math.max(0, Math.min(255, (int) (a * 255f)));
    }
}
