package dev.sunsetmenu.mixin;

import dev.sunsetmenu.Config;
import dev.sunsetmenu.Ui;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.widget.ClickableWidget;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.multiplayer.MultiplayerScreen;
import net.minecraft.client.gui.screen.option.OptionsScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Adds a crisp Sunset accent to vanilla controls without replacing their hitboxes or behavior. */
@Mixin(ClickableWidget.class)
abstract class ClickableWidgetMixin {
    @Shadow public abstract int getX();
    @Shadow public abstract int getY();
    @Shadow public abstract int getWidth();
    @Shadow public abstract int getHeight();
    @Shadow public abstract boolean isHovered();
    @Shadow public abstract boolean isFocused();

    @Inject(method = "render", at = @At("TAIL"))
    private void sunsetmenu$accentControls(DrawContext context, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        if (!Config.get().enabled) return;
        Screen screen = MinecraftClient.getInstance().currentScreen;
        if (!(screen instanceof MultiplayerScreen) && !(screen instanceof OptionsScreen)) return;
        int w = getWidth(), h = getHeight();
        // Ignore tiny slider knobs and other decorative widgets.
        if (w < 48 || h < 14) return;
        boolean hot = isHovered() || isFocused();
        int x = getX(), y = getY();
        if (hot) Ui.glow(context, x, y, w, h, Math.min(8, h / 3), 5, Ui.color(0xFF8A32, 0.48f));
        // A stronger edge remains visible even when a resource pack changes vanilla button textures.
        Ui.frame(context, x, y, w, h, hot ? 2 : 1, Ui.color(hot ? 0xFFB15A : 0xD9782A, hot ? 0.98f : 0.72f));
        if (hot) Ui.frame(context, x + 2, y + 2, w - 4, h - 4, 1, Ui.color(0xFFE0B8, 0.55f));
    }
}
