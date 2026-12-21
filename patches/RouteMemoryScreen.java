package com.example.boatbot;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;

/** Small route recorder/playback menu opened with Right Shift. */
public final class RouteMemoryScreen extends Screen {
    public RouteMemoryScreen() {
        super(Text.literal("BoatBot — trasy"));
    }

    @Override
    protected void init() {
        int center = this.width / 2;
        int top = this.height / 2 - 48;

        addDrawableChild(ButtonWidget.builder(
                Text.literal("Nagrywaj / zapisz trasę"),
                button -> { RouteMemory.toggleRecording(client); close(); })
            .dimensions(center - 105, top, 210, 22)
            .build());

        addDrawableChild(ButtonWidget.builder(
                Text.literal("Odtwarzaj / zatrzymaj"),
                button -> { RouteMemory.togglePlayback(client); close(); })
            .dimensions(center - 105, top + 28, 210, 22)
            .build());

        addDrawableChild(ButtonWidget.builder(
                Text.literal("Zamknij"),
                button -> close())
            .dimensions(center - 105, top + 62, 210, 20)
            .build());
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        renderBackground(context, mouseX, mouseY, delta);
        context.drawCenteredTextWithShadow(textRenderer,
            Text.literal("BoatBot — pamięć trasy"), width / 2, height / 2 - 82, 0xFFFFFF);
        context.drawCenteredTextWithShadow(textRenderer,
            Text.literal("Nagraj przejazd, zapisz go i odtwórz przy kolejnej jeździe."),
            width / 2, height / 2 - 62, 0xCCCCCC);
        super.render(context, mouseX, mouseY, delta);
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
