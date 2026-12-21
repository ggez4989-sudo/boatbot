package com.example.boatbot;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.Entity;
import net.minecraft.text.Text;
import net.minecraft.util.math.Vec3d;

import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Records actual boat-control inputs and replays them in a loop until dismount. */
public final class RouteMemory {
    private RouteMemory() {}
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Type LIST_TYPE = new TypeToken<List<Sample>>() {}.getType();
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("boatbot-route.json");
    private static final int MAX_SAMPLES = 72_000;
    private static final List<Sample> recording = new ArrayList<>();
    private static List<Sample> route = new ArrayList<>();
    private static boolean recordingNow = false, playing = false;
    private static boolean startedInBoat = false;
    private static int playbackIndex = 0;

    private static final class Sample {
        double x, y, z;
        float yaw;
        boolean forward, back, left, right, sneak, use, attack;
        int selectedSlot;
    }

    public static void load() {
        if (!Files.exists(FILE)) return;
        try {
            List<Sample> loaded = GSON.fromJson(Files.readString(FILE), LIST_TYPE);
            if (loaded != null && !loaded.isEmpty() && loaded.size() <= MAX_SAMPLES) route = loaded;
        } catch (Exception e) {
            System.err.println("[BoatBot] Route load failed: " + e.getMessage());
        }
    }

    public static void toggleRecording(MinecraftClient mc) {
        if (recordingNow) { finishRecording(mc, "Trasa zapisana"); return; }
        if (mc.player == null || !isBoat(mc.player.getVehicle())) {
            message(mc, "Wsiądź do łódki przed nagrywaniem.");
            return;
        }
        stopPlayback(mc);
        if (Autopilot.enabled) Autopilot.setEnabled(mc, false);
        recording.clear();
        recordingNow = true;
        message(mc, "Nagrywanie ON — kliknij przycisk nagrywania ponownie, aby zapisać.");
    }

    public static void togglePlayback(MinecraftClient mc) {
        if (playing) {
            stopPlayback(mc);
            message(mc, "Odtwarzanie zatrzymane.");
            return;
        }
        if (recordingNow) finishRecording(mc, "Nagrywanie zakończone");
        if (route.isEmpty()) load();
        if (route.isEmpty()) { message(mc, "Brak trasy. Najpierw nagraj ją przyciskiem w GUI."); return; }
        if (Autopilot.enabled) Autopilot.setEnabled(mc, false);
        playbackIndex = 0;
        startedInBoat = false;
        playing = true;
        message(mc, "Tryb trasy uzbrojony — gdy wsiądziesz do łódki, od razu ruszy.");
    }

    /** True means replay owns movement controls for this tick. */
    public static boolean tickPlayback(MinecraftClient mc) {
        if (!playing) return false;
        ClientPlayerEntity p = mc.player;
        if (p == null || mc.world == null) {
            stopPlayback(mc);
            return false;
        }
        Entity boat = p.getVehicle();
        if (!isBoat(boat)) {
            if (startedInBoat) {
                stopPlayback(mc);
                message(mc, "Wyjście z łódki — odtwarzanie zakończone.");
            }
            // Oczekuj na wejście do łódki. Nie przejmuj sterowania pieszo.
            return false;
        }
        if (!startedInBoat) {
            startedInBoat = true;
            playbackIndex = 0;
            message(mc, "Łódka wykryta — odtwarzam zapisaną trasę.");
        }
        if (route.isEmpty()) { stopPlayback(mc); return false; }
        if (playbackIndex >= route.size()) playbackIndex = 0;
        Sample s = route.get(playbackIndex++);
        mc.options.forwardKey.setPressed(s.forward);
        mc.options.backKey.setPressed(s.back);
        mc.options.leftKey.setPressed(s.left);
        mc.options.rightKey.setPressed(s.right);
        mc.options.sneakKey.setPressed(s.sneak);
        mc.options.useKey.setPressed(s.use);
        mc.options.attackKey.setPressed(s.attack);
        if (s.selectedSlot >= 0 && s.selectedSlot < 9) p.getInventory().selectedSlot = s.selectedSlot;
        return true;
    }

    /** Capture the controls after the rest of the client tick has updated them. */
    public static void recordTick(MinecraftClient mc) {
        if (!recordingNow) return;
        ClientPlayerEntity p = mc.player;
        Entity boat = p == null ? null : p.getVehicle();
        if (p == null || !isBoat(boat)) { finishRecording(mc, "Wyjście z łódki — trasa zapisana"); return; }
        if (recording.size() >= MAX_SAMPLES) { finishRecording(mc, "Limit nagrania — trasa zapisana"); return; }
        Sample s = new Sample();
        Vec3d pos = boat.getPos();
        s.x = pos.x; s.y = pos.y; s.z = pos.z; s.yaw = boat.getYaw();
        s.forward = mc.options.forwardKey.isPressed();
        s.back = mc.options.backKey.isPressed();
        s.left = mc.options.leftKey.isPressed();
        s.right = mc.options.rightKey.isPressed();
        s.sneak = mc.options.sneakKey.isPressed();
        s.use = mc.options.useKey.isPressed();
        s.attack = mc.options.attackKey.isPressed();
        s.selectedSlot = p.getInventory().selectedSlot;
        recording.add(s);
    }

    private static void finishRecording(MinecraftClient mc, String status) {
        recordingNow = false;
        if (recording.isEmpty()) { message(mc, "Puste nagranie — nic nie zapisano."); return; }
        try {
            Files.createDirectories(FILE.getParent());
            Files.writeString(FILE, GSON.toJson(recording));
            route = new ArrayList<>(recording);
            message(mc, status + " (" + route.size() + " ticków).");
        } catch (IOException e) { message(mc, "Błąd zapisu trasy: " + e.getMessage()); }
    }

    private static void stopPlayback(MinecraftClient mc) {
        playing = false;
        startedInBoat = false;
        playbackIndex = 0;
        releaseKeys(mc);
    }

    private static void releaseKeys(MinecraftClient mc) {
        mc.options.forwardKey.setPressed(false);
        mc.options.backKey.setPressed(false);
        mc.options.leftKey.setPressed(false);
        mc.options.rightKey.setPressed(false);
        mc.options.sneakKey.setPressed(false);
        mc.options.useKey.setPressed(false);
        mc.options.attackKey.setPressed(false);
    }

    private static boolean isBoat(Entity e) {
        if (e == null) return false;
        String path = net.minecraft.registry.Registries.ENTITY_TYPE.getId(e.getType()).getPath();
        return path.endsWith("boat") || path.endsWith("raft");
    }

    private static void message(MinecraftClient mc, String value) {
        if (mc.player != null) mc.player.sendMessage(Text.literal("[BoatBot] " + value), false);
    }
}
