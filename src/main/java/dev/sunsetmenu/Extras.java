package dev.sunsetmenu;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.particle.DustParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.ActionResult;
import net.minecraft.util.math.BlockPos;

/** Extra HUD panels, hit effects and helpers. Only shows data the client already has. */
public final class Extras {
    private static final EquipmentSlot[] ARMOR = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
    private record Damage(float amount, long born, float side) {}

    private static final List<Damage> DAMAGE = new ArrayList<>();
    private static LivingEntity target;
    private static float targetHealth;
    private static long hitTime;
    private static boolean registered, wasDead, lowHp, lowArmor;
    private static String death;
    private static Object world;
    private static boolean wasOnGround = true;
    private static float shownHealth;
    private static double waveX, waveY, waveZ;
    private static int wave = 99;
    private static int ticks;

    static LivingEntity target() { return target; }
    static long hitTime() { return hitTime; }

    static void clear() {
        target = null;
        wave = 99;
        DAMAGE.clear();
    }

    private static void sound(int kind) {
        var manager = MinecraftClient.getInstance().getSoundManager();
        if (kind == 1) manager.play(PositionedSoundInstance.ui(SoundEvents.ENTITY_EXPERIENCE_ORB_PICKUP, 1.4f));
        else if (kind == 2) manager.play(PositionedSoundInstance.ui(SoundEvents.ENTITY_ARROW_HIT_PLAYER, 1f));
        else if (kind == 3) manager.play(PositionedSoundInstance.ui(SoundEvents.BLOCK_AMETHYST_BLOCK_HIT, 1.2f));
    }

    private static void burst(MinecraftClient client, LivingEntity e, int count) {
        for (int i = 0; i < count; i++) {
            double a = Math.random() * Math.PI * 2;
            client.particleManager.addParticle(ParticleTypes.END_ROD, e.getX(), e.getY() + e.getHeight() * 0.6, e.getZ(),
                    Math.cos(a) * 0.12, Math.random() * 0.12, Math.sin(a) * 0.12);
        }
    }

    private static void sparkles(MinecraftClient client, LivingEntity e) {
        for (int i = 0; i < (Boost.light() ? 8 : 22); i++) {
            double a = Math.random() * Math.PI * 2, speed = 0.08 + Math.random() * 0.22;
            client.particleManager.addParticle(i % 3 == 0 ? ParticleTypes.END_ROD : ParticleTypes.FIREWORK,
                    e.getX(), e.getY() + e.getHeight() * 0.55, e.getZ(),
                    Math.cos(a) * speed, 0.08 + Math.random() * 0.22, Math.sin(a) * speed);
        }
    }

    /** Outlines block tiles in a ring that spreads from the hit point. */
    private static void waveStep(MinecraftClient client) {
        int radius = wave / 2;
        if (wave++ % 2 != 0 || radius > 3 || client.world == null) return;
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                if (Math.round(Math.sqrt(dx * dx + dz * dz)) != radius) continue;
                BlockPos pos = BlockPos.ofFloored(waveX + dx, waveY + 0.5, waveZ + dz);
                for (int i = 0; i < 4 && client.world.getBlockState(pos).isAir(); i++) pos = pos.down();
                if (client.world.getBlockState(pos).isAir()) continue;
                double y = pos.getY() + 1.03;
                for (double t = 0.05; t < 1; t += Boost.light() ? 0.3 : 0.18) {
                    dust(client, pos.getX() + t, y, pos.getZ() + 0.05);
                    dust(client, pos.getX() + t, y, pos.getZ() + 0.95);
                    dust(client, pos.getX() + 0.05, y, pos.getZ() + t);
                    dust(client, pos.getX() + 0.95, y, pos.getZ() + t);
                }
            }
        }
    }

    /** Rotating ring with four arrows under the target. */
    private static void marker(MinecraftClient client, LivingEntity e) {
        double turn = ticks * 0.08, y = e.getY() + 0.05;
        for (int i = 0; i < 24; i++) {
            double a = turn + i * Math.PI / 12;
            dust(client, e.getX() + Math.cos(a) * 1.0, y, e.getZ() + Math.sin(a) * 1.0);
        }
        for (int k = 0; k < 4; k++) {
            double a = -turn + k * Math.PI / 2;
            for (int j = 0; j < 4; j++) {
                double r = 1.25 + j * 0.13, spread = j * 0.07;
                for (int side = -1; side <= 1; side += 2)
                    dust(client, e.getX() + Math.cos(a + side * spread) * r, y, e.getZ() + Math.sin(a + side * spread) * r);
            }
        }
    }

    private static void dust(MinecraftClient client, double x, double y, double z) {
        client.particleManager.addParticle(new DustParticleEffect(Island.COLORS[Config.get().color], 0.7f), x, y, z, 0, 0, 0);
    }

    /** World effects. Particles are hidden by blocks, so nothing shows through walls. */
    private static void effects(MinecraftClient client) {
        var p = client.player;
        Config cfg = Config.get();
        ticks++;
        waveStep(client);
        if (cfg.groundMarker && target != null && p.canSee(target) && ticks % 3 == 0) marker(client, target);
        boolean ground = p.isOnGround();
        if (cfg.jumpCircle && wasOnGround && !ground && p.getVelocity().y > 0.1) {
            for (int i = 0; i < 36; i++) {
                double a = i * Math.PI / 18;
                dust(client, p.getX() + Math.cos(a) * 0.9, p.getY() + 0.05, p.getZ() + Math.sin(a) * 0.9);
            }
        }
        wasOnGround = ground;
        if (cfg.trail && !Boost.light() && p.getVelocity().horizontalLengthSquared() > 0.004) dust(client, p.getX(), p.getY() + 0.15, p.getZ());
        if (cfg.ambient && !Boost.light() && ticks % 3 == 0) {
            client.particleManager.addParticle(ParticleTypes.CHERRY_LEAVES, p.getX() + (Math.random() - 0.5) * 16,
                    p.getY() + 3 + Math.random() * 4, p.getZ() + (Math.random() - 0.5) * 16, 0, 0, 0);
        }
    }

    private static void targetHud(DrawContext c, int w, int h, float u) {
        var player = MinecraftClient.getInstance().player;
        if (!Config.get().targetHud || target == null || !player.canSee(target)) return;
        int x = w / 2 + (int) (h * 0.12f), y = h / 2 + (int) (h * 0.05f), pw = (int) (u * 8), ph = (int) (u * 3.3f);
        float max = Math.max(1, target.getMaxHealth());
        shownHealth += (Ui.clamp(target.getHealth() / max) - shownHealth) * 0.12f;
        Ui.glow(c, x, y, pw, ph, (int) (u * 0.6f), (int) (u * 0.4f), Ui.color(Island.COLORS[Config.get().color], 0.4f));
        Ui.rect(c, x, y, pw, ph, u * 0.6f, Ui.color(0x0E0B16, 0.82f));
        left(c, target.getName().getString(), x + u * 0.5f, y + u * 0.25f, u * 0.65f);
        left(c, String.format("%.1f HP  •  %.1f m", target.getHealth(), player.distanceTo(target)),
                x + u * 0.5f, y + u * 1.05f, u * 0.48f);
        for (int i = 0; i < 4; i++) {
            ItemStack s = target.getEquippedStack(ARMOR[i]);
            if (!s.isEmpty()) item(c, s, x + (int) (u * (0.5f + i * 1.1f)), y + (int) (u * 1.7f), u * 0.9f);
        }
        int bx = x + (int) (u * 0.5f), by = y + (int) (u * 2.8f), bw = pw - (int) u, bh = Math.max(4, (int) (u * 0.22f));
        Ui.rect(c, bx, by, bw, bh, bh / 2f, Ui.color(0xFFFFFF, 0.15f));
        Ui.rect(c, bx, by, (int) (bw * Ui.clamp(shownHealth)), bh, bh / 2f, Ui.color(Island.COLORS[Config.get().color], 1));
    }

    public static void tick(MinecraftClient client) {
        if (!registered) {
            registered = true;
            TargetEsp.register();
            AttackEntityCallback.EVENT.register((player, w, hand, entity, hit) -> {
                MinecraftClient mc = MinecraftClient.getInstance();
                if (Config.get().enabled && player == mc.player && entity instanceof LivingEntity living) {
                    target = living;
                    targetHealth = living.getHealth();
                    hitTime = System.currentTimeMillis();
                    sound(Config.get().hitSound);
                    if (Config.get().groundWave && wave > 7) {
                        waveX = living.getX();
                        waveY = living.getY();
                        waveZ = living.getZ();
                        wave = 0;
                    }
                    if (Config.get().hitParticles) sparkles(mc, living);
                }
                return ActionResult.PASS;
            });
        }
        if (client.world != world) {
            world = client.world;
            target = null;
            TargetEsp.clear();
            Huds.reset();
            wasDead = lowHp = lowArmor = false;
            DAMAGE.clear();
        }
        var player = client.player;
        if (player == null) return;
        Config cfg = Config.get();
        if (!cfg.enabled) return;

        if (target != null) {
            float health = target.getHealth();
            if (health < targetHealth && cfg.damageNumbers)
                DAMAGE.add(new Damage(targetHealth - health, System.currentTimeMillis(), (float) Math.random() - 0.5f));
            targetHealth = health;
            boolean recent = System.currentTimeMillis() - hitTime < 4000;
            if (recent && target.isDead()) {
                if (cfg.deathSound) sound(3);
                if (cfg.hitParticles) burst(client, target, 30);
            }
            if (!recent || target.isDead()) target = null;
        }

        effects(client);

        boolean dead = player.getHealth() <= 0;
        if (dead && !wasDead) {
            death = player.getBlockX() + " " + player.getBlockY() + " " + player.getBlockZ();
            if (cfg.deathPoint) Island.notify("Death point", death);
        }
        wasDead = dead;

        boolean hp = !dead && player.getHealth() <= 6;
        if (hp && !lowHp && cfg.warnings) Island.notify("Low health", "Remaining: " + (int) player.getHealth() + " HP");
        lowHp = hp;
        boolean worn = false;
        for (EquipmentSlot slot : ARMOR) {
            ItemStack s = player.getEquippedStack(slot);
            worn |= s.isDamageable() && s.getMaxDamage() - s.getDamage() < s.getMaxDamage() / 10;
        }
        if (worn && !lowArmor && cfg.warnings) Island.notify("Armor", "Durability below 10%");
        lowArmor = worn;
    }

    private static void item(DrawContext c, ItemStack stack, int x, int y, float size) {
        c.getMatrices().pushMatrix();
        c.getMatrices().translate(x, y);
        c.getMatrices().scale(size / 16f, size / 16f);
        c.drawItem(stack, 0, 0);
        c.drawStackOverlay(MinecraftClient.getInstance().textRenderer, stack, 0, 0);
        c.getMatrices().popMatrix();
    }

    private static void panel(DrawContext c, int x, int y, int w, int h) {
        Ui.rect(c, x, y, w, h, Math.min(h / 2f, w / 4f), Ui.color(0x0E0B16, 0.6f));
    }

    private static void left(DrawContext c, String s, float x, float y, float size) {
        Ui.text(c, s, x + Ui.width(s, size) / 2f, y, size, 1);
    }

    private static void key(DrawContext c, KeyBinding binding, String label, int x, int y, int w, int h) {
        Ui.rect(c, x, y, w, h, h * 0.25f, binding.isPressed()
                ? Ui.color(Island.COLORS[Config.get().color], 0.85f) : Ui.color(0x0E0B16, 0.6f));
        Ui.text(c, label, x + w / 2f, y + h * 0.3f, h * 0.38f, 1);
    }

    /** Coordinates are physical window pixels. */
    public static void render(DrawContext c, int w, int h) {
        MinecraftClient client = MinecraftClient.getInstance();
        var player = client.player;
        if (player == null) return;
        Config cfg = Config.get();
        float u = h * 0.04f, font = u * 0.55f;
        int accent = Island.COLORS[cfg.color];

        if (cfg.cooldowns) {
            var seen = new HashSet<Item>();
            var list = new ArrayList<ItemStack>();
            for (int i = 0; i < 10; i++) {
                ItemStack s = i < 9 ? player.getInventory().getStack(i) : player.getOffHandStack();
                if (!s.isEmpty() && player.getItemCooldownManager().isCoolingDown(s) && seen.add(s.getItem())) list.add(s);
            }
            int x = w / 2 - (int) (list.size() * u * 0.75f), y = (int) (h * 0.62f);
            for (ItemStack s : list) {
                panel(c, x, y, (int) (u * 1.4f), (int) (u * 1.6f));
                item(c, s, x + (int) (u * 0.2f), y + (int) (u * 0.15f), u);
                float left = player.getItemCooldownManager().getCooldownProgress(s, 0);
                c.fill(x + 4, y + (int) (u * 1.35f), x + 4 + (int) ((u * 1.4f - 8) * left), y + (int) (u * 1.45f), Ui.color(accent, 1));
                x += (int) (u * 1.5f);
            }
        }
        if (cfg.keys) {
            var o = client.options;
            int k = (int) (u * 1.4f), g = Math.max(3, k / 10), x = (int) (h * 0.02f), y = (int) (h * 0.4f);
            key(c, o.forwardKey, "W", x + k + g, y, k, k);
            key(c, o.leftKey, "A", x, y + k + g, k, k);
            key(c, o.backKey, "S", x + k + g, y + k + g, k, k);
            key(c, o.rightKey, "D", x + 2 * (k + g), y + k + g, k, k);
            key(c, o.attackKey, "LMB", x, y + 2 * (k + g), (3 * k + g) / 2, k);
            key(c, o.useKey, "RMB", x + (3 * k + g) / 2 + g, y + 2 * (k + g), (3 * k + g) / 2, k);
            key(c, o.jumpKey, "Space", x, y + 3 * (k + g), 3 * k + 2 * g, (int) (k * 0.7f));
        }
        List<String> info = new ArrayList<>();
        if (cfg.totems) {
            int totems = 0;
            for (int i = 0; i < player.getInventory().size(); i++) {
                ItemStack s = player.getInventory().getStack(i);
                if (s.isOf(Items.TOTEM_OF_UNDYING)) totems += s.getCount();
            }
            info.add("Totems: " + totems);
        }
        if (cfg.deathPoint && death != null) info.add("Death: " + death);
        int iy = (int) (h * 0.14f);
        for (String s : info) {
            panel(c, (int) (h * 0.02f), iy, Ui.width(s, font) + (int) u, (int) u);
            left(c, s, h * 0.02f + u / 2, iy + u * 0.22f, font);
            iy += (int) (u * 1.15f);
        }

        targetHud(c, w, h, u);

        int cx = w / 2, cy = h / 2, t = Math.max(2, h / 540);
        if (cfg.crosshair && client.options.getPerspective().isFirstPerson()) {
            int gap = t * 2, len = t * 4, color = Ui.color(accent, 1);
            c.fill(cx - gap - len, cy - t / 2, cx - gap, cy + t - t / 2, color);
            c.fill(cx + gap, cy - t / 2, cx + gap + len, cy + t - t / 2, color);
            c.fill(cx - t / 2, cy - gap - len, cx + t - t / 2, cy - gap, color);
            c.fill(cx - t / 2, cy + gap, cx + t - t / 2, cy + gap + len, color);
            float charge = player.getAttackCooldownProgress(0);
            if (charge < 1) c.fill(cx - len, cy + gap + len + t * 2, cx - len + (int) (2 * len * charge), cy + gap + len + t * 3, color);
        }
        long now = System.currentTimeMillis();
        float mark = 1 - (now - hitTime) / 250f;
        if (cfg.hitMarker && mark > 0) {
            for (int i = 5; i < 11; i++)
                for (int sx = -1; sx <= 1; sx += 2)
                    for (int sy = -1; sy <= 1; sy += 2)
                        c.fill(cx + sx * i * t, cy + sy * i * t, cx + sx * i * t + t, cy + sy * i * t + t, Ui.color(accent, mark));
        }
        DAMAGE.removeIf(d -> now - d.born() > 900);
        for (Damage d : DAMAGE) {
            float age = (now - d.born()) / 900f;
            Ui.text(c, String.format("-%.1f", d.amount()), cx + h * 0.07f + d.side() * h * 0.05f,
                    cy - age * h * 0.08f, u * 0.75f, 1 - age * age);
        }
    }

    private Extras() {}
}
