package com.example.boatbot;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.Entity;
import net.minecraft.text.Text;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Records the boat's trajectory and follows that trajectory during playback.
 * Steering is calculated from the boat's current position to a look-ahead
 * point on the recorded path; recorded positions are not merely displayed.
 */
public final class RouteMemory {
    private RouteMemory() {}

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Type LIST_TYPE = new TypeToken<List<Sample>>() {}.getType();
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("boatbot-route.json");
    private static final Path SETTINGS_FILE = FabricLoader.getInstance().getConfigDir().resolve("boatbot-settings.json");
    private static final int MAX_SAMPLES = 72_000;
    private static final List<Sample> recording = new ArrayList<>();
    private static List<Sample> route = new ArrayList<>();

    private static boolean recordingNow;
    private static boolean playing;
    private static boolean startedInBoat;
    private static int playbackIndex;
    private static int actionIndex;
    private static double lookAheadDistance = 5.0;

    private static final class Sample {
        double x, y, z;
        double speed;
        float yaw;
        boolean forward, back, sneak, use, attack;
        int selectedSlot;
    }

    public static void load() {
        try {
            if (Files.exists(SETTINGS_FILE)) {
                double saved = Double.parseDouble(Files.readString(SETTINGS_FILE).trim());
                if (Double.isFinite(saved)) lookAheadDistance = Math.max(2.0, Math.min(14.0, saved));
            }
        } catch (Exception e) {
            System.err.println("[BoatBot] Settings load failed: " + e.getMessage());
        }
        if (!Files.exists(FILE)) return;
        try {
            List<Sample> loaded = GSON.fromJson(Files.readString(FILE), LIST_TYPE);
            if (loaded != null && !loaded.isEmpty() && loaded.size() <= MAX_SAMPLES) route = loaded;
        } catch (Exception e) {
            System.err.println("[BoatBot] Route load failed: " + e.getMessage());
        }
    }

    public static void toggleRecording(MinecraftClient mc) {
        if (recordingNow) {
            finishRecording(mc, "Trasa zapisana");
            return;
        }
        if (mc.player == null || !isBoat(mc.player.getVehicle())) {
            message(mc, "Wsiądź do łódki przed nagrywaniem.");
            return;
        }
        stopPlayback(mc);
        if (Autopilot.enabled) Autopilot.setEnabled(mc, false);
        recording.clear();
        recordingNow = true;
        message(mc, "Nagrywanie trajektorii ON — zapisuję pozycję, kierunek i prędkość co tick.");
    }

    public static void togglePlayback(MinecraftClient mc) {
        if (playing) {
            stopPlayback(mc);
            message(mc, "Odtwarzanie zatrzymane.");
            return;
        }
        if (recordingNow) finishRecording(mc, "Nagrywanie zakończone");
        if (route.isEmpty()) load();
        if (route.isEmpty()) {
            message(mc, "Brak trasy. Najpierw nagraj ją przyciskiem w GUI.");
            return;
        }
        if (Autopilot.enabled) Autopilot.setEnabled(mc, false);
        playbackIndex = 0;
        actionIndex = 0;
        startedInBoat = false;
        playing = true;
        message(mc, "Trasa uzbrojona — czekam, aż wsiądziesz do łódki.");
    }

    /** Playback owns movement controls while the player is in the boat. */
    public static boolean tickPlayback(MinecraftClient mc) {
        if (!playing) return false;
        ClientPlayerEntity player = mc.player;
        if (player == null || mc.world == null) {
            stopPlayback(mc);
            return false;
        }

        Entity boat = player.getVehicle();
        if (!isBoat(boat)) {
            if (startedInBoat) {
                stopPlayback(mc);
                message(mc, "Wyjście z łódki — odtwarzanie zakończone.");
            }
            return false;
        }

        if (route.isEmpty()) {
            stopPlayback(mc);
            return false;
        }

        Vec3d position = boat.getPos();
        if (!startedInBoat) {
            startedInBoat = true;
            playbackIndex = findNearest(position, 0, Math.min(route.size(), 80));
            actionIndex = playbackIndex;
            message(mc, "Łódka wykryta — odtwarzam zapisaną trajektorię.");
        }

        // Find the closest point only in a short forward window. This prevents
        // jumping backwards to an earlier, nearby part of a winding track.
        int end = Math.min(route.size(), playbackIndex + 32);
        int nearest = findNearest(position, playbackIndex, end);
        if (nearest >= playbackIndex) playbackIndex = nearest;

        // Once the recorded lap ends, start following it again from the start.
        if (playbackIndex >= route.size() - 2) {
            playbackIndex = 0;
            actionIndex = 0;
        }

        int targetIndex = findLookAheadIndex(playbackIndex, lookAheadDistance);
        Sample target = route.get(targetIndex);
        double dx = target.x - position.x;
        double dz = target.z - position.z;

        // Minecraft yaw: 0 points toward +Z; positive yaw turns toward -X.
        float desiredYaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float yawError = MathHelper.wrapDegrees(desiredYaw - boat.getYaw());

        // Steering deadband plus proportional strength avoids constant twitching.
        boolean steerRight = yawError > 3.0f;
        boolean steerLeft = yawError < -3.0f;
        mc.options.leftKey.setPressed(steerLeft);
        mc.options.rightKey.setPressed(steerRight);

        // Follow the recorded forward/reverse intent; the saved coordinates
        // determine steering, not the old key presses.
        Sample action = route.get(Math.min(playbackIndex, route.size() - 1));
        mc.options.forwardKey.setPressed(action.forward || (!action.forward && !action.back));
        mc.options.backKey.setPressed(action.back);
        mc.options.sneakKey.setPressed(action.sneak);
        mc.options.useKey.setPressed(action.use);
        mc.options.attackKey.setPressed(action.attack);
        if (action.selectedSlot >= 0 && action.selectedSlot < 9) {
            player.getInventory().selectedSlot = action.selectedSlot;
        }

        return true;
    }

    private static int findNearest(Vec3d position, int from, int toExclusive) {
        int best = Math.max(0, Math.min(from, route.size() - 1));
        double bestDistance = Double.POSITIVE_INFINITY;
        int end = Math.max(from + 1, Math.min(toExclusive, route.size()));
        for (int i = Math.max(0, from); i < end; i++) {
            Sample sample = route.get(i);
            double dx = sample.x - position.x;
            double dz = sample.z - position.z;
            double distance = dx * dx + dz * dz;
            if (distance < bestDistance) {
                bestDistance = distance;
                best = i;
            }
        }
        return best;
    }

    /** Select a point roughly distance blocks ahead along the recorded curve. */
    private static int findLookAheadIndex(int from, double lookAheadDistance) {
        int index = Math.max(0, Math.min(from, route.size() - 1));
        double travelled = 0.0;
        while (index < route.size() - 1 && travelled < lookAheadDistance) {
            Sample a = route.get(index);
            Sample b = route.get(index + 1);
            double dx = b.x - a.x;
            double dz = b.z - a.z;
            travelled += Math.sqrt(dx * dx + dz * dz);
            index++;
        }
        return index;
    }

    /** Capture the actual boat trajectory after the client tick updates. */
    public static void recordTick(MinecraftClient mc) {
        if (!recordingNow) return;
        ClientPlayerEntity player = mc.player;
        Entity boat = player == null ? null : player.getVehicle();
        if (player == null || !isBoat(boat)) {
            finishRecording(mc, "Wyjście z łódki — trasa zapisana");
            return;
        }
        if (recording.size() >= MAX_SAMPLES) {
            finishRecording(mc, "Limit nagrania — trasa zapisana");
            return;
        }

        Sample sample = new Sample();
        Vec3d position = boat.getPos();
        Vec3d velocity = boat.getVelocity();
        sample.x = position.x;
        sample.y = position.y;
        sample.z = position.z;
        sample.yaw = boat.getYaw();
        sample.speed = Math.sqrt(velocity.x * velocity.x + velocity.z * velocity.z);
        sample.forward = mc.options.forwardKey.isPressed();
        sample.back = mc.options.backKey.isPressed();
        sample.sneak = mc.options.sneakKey.isPressed();
        sample.use = mc.options.useKey.isPressed();
        sample.attack = mc.options.attackKey.isPressed();
        sample.selectedSlot = player.getInventory().selectedSlot;
        recording.add(sample);
    }

    private static void finishRecording(MinecraftClient mc, String status) {
        recordingNow = false;
        if (recording.isEmpty()) {
            message(mc, "Puste nagranie — nic nie zapisano.");
            return;
        }
        try {
            Files.createDirectories(FILE.getParent());
            Files.writeString(FILE, GSON.toJson(recording));
            route = new ArrayList<>(recording);
            message(mc, status + " (" + route.size() + " próbek trajektorii).");
        } catch (IOException e) {
            message(mc, "Błąd zapisu trasy: " + e.getMessage());
        }
    }

    private static void stopPlayback(MinecraftClient mc) {
        playing = false;
        startedInBoat = false;
        playbackIndex = 0;
        actionIndex = 0;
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

    public static double getLookAheadDistance() { return lookAheadDistance; }
    public static void adjustLookAhead(double delta) {
        lookAheadDistance = Math.max(2.0, Math.min(14.0, lookAheadDistance + delta));
        try {
            Files.createDirectories(SETTINGS_FILE.getParent());
            Files.writeString(SETTINGS_FILE, Double.toString(lookAheadDistance));
        } catch (IOException e) {
            System.err.println("[BoatBot] Settings save failed: " + e.getMessage());
        }
    }

    public static boolean isRecording() { return recordingNow; }
    public static boolean isPlaying() { return playing && startedInBoat; }
    public static boolean isPlaybackArmed() { return playing && !startedInBoat; }
    public static int getRouteSamples() { return route.size(); }
    public static int getRecordingSamples() { return recording.size(); }
    public static int getPlaybackProgress() { return playbackIndex; }

    /** Delete the saved route from memory and disk. */
    public static boolean clearSavedRoute() {
        if (recordingNow || playing) return false;
        route.clear();
        try {
            Files.deleteIfExists(FILE);
            return true;
        } catch (IOException e) {
            System.err.println("[BoatBot] Route delete failed: " + e.getMessage());
            return false;
        }
    }

    public static String getStatus() {
        if (recordingNow) return "NAGRYWANIE";
        if (playing && startedInBoat) return "ODTWARZANIE";
        if (playing) return "OCZEKIWANIE NA ŁÓDKĘ";
        if (!route.isEmpty()) return "TRASA GOTOWA";
        return "BRAK ZAPISANEJ TRASY";
    }

    private static boolean isBoat(Entity entity) {
        if (entity == null) return false;
        String path = net.minecraft.registry.Registries.ENTITY_TYPE.getId(entity.getType()).getPath();
        return path.endsWith("boat") || path.endsWith("raft");
    }

    private static void message(MinecraftClient mc, String value) {
        if (mc.player != null) {
            mc.player.sendMessage(Text.literal("[BoatBot] " + value), false);
        }
    }
}
