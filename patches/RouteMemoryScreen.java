package com.example.boatbot;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;

/** Animated, compact control dashboard for BoatBot route memory. */
public final class RouteMemoryScreen extends Screen {
    private float animation;
    private static final int PANEL = 0xF0141928;
    private static final int PANEL_ALT = 0xF01B2436;
    private static final int BORDER = 0xFF34445F;
    private static final int TEXT = 0xFFF0F4FF;
    private static final int MUTED = 0xFF9BAAC2;
    private static final int PURPLE = 0xFF9B72FF;
    private static final int CYAN = 0xFF50D9E8;
    private static final int RED = 0xFFFF7185;

    public RouteMemoryScreen() {
        super(Text.literal("BoatBot"));
        RouteMemory.load();
    }

    @Override
    public void tick() {
        super.tick();
        animation += 0.045f;
    }

    private int panelWidth() {
        return Math.min(360, Math.max(250, width - 24));
    }

    private int left() {
        return (width - panelWidth()) / 2;
    }

    private int buttonTop() {
        return height / 2 - 14;
    }

    private boolean inside(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx <= x + w && my >= y && my <= y + h;
    }

    private void drawButton(DrawContext context, int x, int y, int w, int h,
                            String title, String subtitle, int accent,
                            boolean hovered, boolean active) {
        int base = hovered ? 0xFF293650 : PANEL_ALT;
        context.fill(x, y, x + w, y + h, active ? 0xFF28334A : base);
        context.fill(x, y, x + 3, y + h, accent);
        context.fill(x + 3, y, x + w, y + 1, hovered ? accent : BORDER);
        context.fill(x + 3, y + h - 1, x + w, y + h, BORDER);
        context.drawText(textRenderer, Text.literal(title), x + 13, y + 7, TEXT, true);
        context.drawText(textRenderer, Text.literal(subtitle), x + 13, y + 21, MUTED, false);
        if (active) {
            float pulse = (float)(0.5 + 0.5 * Math.sin(animation * 2.0));
            int alpha = 90 + (int)(100 * pulse);
            int dot = (alpha << 24) | (accent & 0x00FFFFFF);
            context.fill(x + w - 17, y + 13, x + w - 9, y + 21, dot);
        }
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        renderBackground(context, mouseX, mouseY, delta);

        int x = left();
        int w = panelWidth();
        int top = Math.max(8, height / 2 - 124);
        int bottom = Math.min(height - 8, height / 2 + 124);

        // Layered dashboard panel and animated accent strip.
        context.fill(x - 5, top - 5, x + w + 5, bottom + 5, 0xA0080C15);
        context.fill(x, top, x + w, bottom, PANEL);
        context.fill(x, top, x + w, top + 2, BORDER);
        int glow = 0xFF000000 | (PURPLE & 0x00FFFFFF);
        int glowWidth = 34 + (int)(18 * (0.5 + 0.5 * Math.sin(animation)));
        context.fill(x, top, x + glowWidth, top + 2, glow);

        context.drawCenteredTextWithShadow(textRenderer, Text.literal("BOATBOT"), width / 2, top + 13, TEXT);
        context.drawCenteredTextWithShadow(textRenderer, Text.literal("RACE CONTROL  •  ROUTE MEMORY"),
            width / 2, top + 29, CYAN);

        String status = RouteMemory.getStatus();
        int statusColor = RouteMemory.isRecording() ? RED :
            (RouteMemory.isPlaying() || RouteMemory.isPlaybackArmed() ? CYAN :
                (RouteMemory.getRouteSamples() > 0 ? PURPLE : MUTED));
        context.fill(x + 15, top + 51, x + w - 15, top + 78, 0xFF111827);
        context.fill(x + 15, top + 51, x + 18, top + 78, statusColor);
        context.drawText(textRenderer, Text.literal("STATUS"), x + 27, top + 56, MUTED, false);
        context.drawText(textRenderer, Text.literal(status), x + 27, top + 66, statusColor, true);

        int samples = RouteMemory.isRecording() ? RouteMemory.getRecordingSamples() : RouteMemory.getRouteSamples();
        String routeInfo = samples == 0 ? "Brak zapisanej trasy" : String.format("%,d próbek  •  %.1f s", samples, samples / 20.0);
        context.drawText(textRenderer, Text.literal("TRASA"), x + 16, top + 88, MUTED, false);
        context.drawText(textRenderer, Text.literal(routeInfo), x + 16, top + 101, TEXT, true);

        // Regulowany look-ahead: krótszy = ciaśniejsze zakręty, dłuższy = płynniejsza jazda.
        int settingY = top + 94;
        int minusX = x + w - 76;
        int plusX = x + w - 34;
        context.fill(minusX, settingY, minusX + 20, settingY + 22, 0xFF293650);
        context.fill(plusX, settingY, plusX + 20, settingY + 22, 0xFF293650);
        context.drawCenteredTextWithShadow(textRenderer, Text.literal("−"), minusX + 10, settingY + 7, TEXT);
        context.drawCenteredTextWithShadow(textRenderer, Text.literal("+"), plusX + 10, settingY + 7, TEXT);
        context.drawCenteredTextWithShadow(textRenderer,
            Text.literal(String.format(java.util.Locale.ROOT, "%.1fm", RouteMemory.getLookAheadDistance())),
            x + w - 55, top + 84, CYAN);

        int bx = x + 14;
        int bw = w - 28;
        int by = buttonTop();
        boolean recording = RouteMemory.isRecording();
        boolean playing = RouteMemory.isPlaying() || RouteMemory.isPlaybackArmed();
        drawButton(context, bx, by, bw, 38,
            recording ? "Zapisz nagranie" : "Nagrywaj trasę",
            recording ? "Zakończ i zapisz aktualny przejazd" : "Zapisuj pozycję, kierunek i prędkość",
            RED, inside(mouseX, mouseY, bx, by, bw, 38), recording);

        int py = by + 44;
        drawButton(context, bx, py, bw, 38,
            playing ? "Zatrzymaj odtwarzanie" : "Odtwarzaj trasę",
            playing ? "Przerwij automatyczny przejazd" : "Uruchom zapisany przejazd po wejściu do łódki",
            CYAN, inside(mouseX, mouseY, bx, py, bw, 38), playing);

        int dy = py + 44;
        boolean canDelete = samples > 0 && !recording && !playing;
        drawButton(context, bx, dy, bw, 34, "Usuń zapisaną trasę",
            canDelete ? "Wyczyść pamięć trasy z pliku" : "Dostępne po zatrzymaniu bota",
            canDelete ? RED : MUTED, inside(mouseX, mouseY, bx, dy, bw, 34), false);

        context.drawCenteredTextWithShadow(textRenderer,
            Text.literal("G  •  MENU     |     ESC  •  ZAMKNIJ"),
            width / 2, bottom - 15, MUTED);

        super.render(context, mouseX, mouseY, delta);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0) return super.mouseClicked(mouseX, mouseY, button);
        int x = left() + 14;
        int w = panelWidth() - 28;
        int panelX = left();
        int panelW = panelWidth();
        int panelTop = Math.max(8, height / 2 - 124);
        int settingY = panelTop + 94;
        int minusX = panelX + panelW - 76;
        int plusX = panelX + panelW - 34;
        if (inside(mouseX, mouseY, minusX, settingY, 20, 22)) {
            RouteMemory.adjustLookAhead(-1.0);
            return true;
        }
        if (inside(mouseX, mouseY, plusX, settingY, 20, 22)) {
            RouteMemory.adjustLookAhead(1.0);
            return true;
        }
        int y = buttonTop();

        if (inside(mouseX, mouseY, x, y, w, 38)) {
            RouteMemory.toggleRecording(client);
            return true;
        }
        y += 44;
        if (inside(mouseX, mouseY, x, y, w, 38)) {
            RouteMemory.togglePlayback(client);
            return true;
        }
        y += 44;
        if (inside(mouseX, mouseY, x, y, w, 34)) {
            if (RouteMemory.clearSavedRoute() && client.player != null) {
                client.player.sendMessage(Text.literal("[BoatBot] Zapisana trasa została usunięta."), false);
            }
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
