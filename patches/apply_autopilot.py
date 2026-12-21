from pathlib import Path

matches = list(Path("extracted").glob("**/src/main/java/com/example/boatbot/Autopilot.java"))
if len(matches) != 1:
    raise SystemExit(f"Expected one Autopilot.java, found {len(matches)}")
p = matches[0]
s = p.read_text(encoding="utf-8")

def replace_once(old, new, label):
    global s
    count = s.count(old)
    if count != 1:
        raise SystemExit(f"Patch mismatch for {label}: expected 1 match, got {count}")
    s = s.replace(old, new, 1)

replace_once(
    "import java.util.HashSet;\nimport java.util.List;\nimport java.util.Set;\n",
    "import java.util.HashSet;\nimport java.util.List;\nimport java.util.Set;\nimport java.util.HashMap;\nimport java.util.Map;\n",
    "imports"
)
replace_once(
    "    private static boolean sneaking = false;\n",
    """    private static boolean sneaking = false;

    // Mapa lodu skanowany po włączeniu autopilota i odświeżany w miarę jazdy.
    // BlockTags.ICE obejmuje wszystkie odmiany lodu zdefiniowane w tagu Minecrafta.
    private static final Map<Long, Integer> iceMap = new HashMap<>();
    private static boolean mapReady = false;
    private static int scanCooldown = 0;
    private static int mapCenterX = Integer.MIN_VALUE, mapCenterZ = Integer.MIN_VALUE;
    private static boolean scanActive = false;
    private static int scanX, scanZ, scanBaseY;
    private static int steeringState = 0; // -1 lewo, 0 prosto, +1 prawo
""",
    "state"
)
replace_once(
    "        cooldown = 0; sneakHold = 0; stuckTicks = 0; reverseTicks = 0; sneaking = false;\n",
    "        cooldown = 0; sneakHold = 0; stuckTicks = 0; reverseTicks = 0; sneaking = false;\n        iceMap.clear(); mapReady = false; scanCooldown = 0;\n        mapCenterX = Integer.MIN_VALUE; mapCenterZ = Integer.MIN_VALUE; steeringState = 0;\n",
    "reset"
)
replace_once(
    "        Config c = Config.I;\n        Vec3d pos = boat.getPos();\n",
    """        Config c = Config.I;
        Vec3d pos = boat.getPos();
        // Skan mapy przed wyborem linii jazdy; odświeżenie co 10 s lub po przesunięciu.
        int px = MathHelper.floor(pos.x), pz = MathHelper.floor(pos.z);
        if (!scanActive && (!mapReady || scanCooldown <= 0 || Math.abs(px - mapCenterX) > 24 || Math.abs(pz - mapCenterZ) > 24)) {
            startIceScan(new BlockPos(px, MathHelper.floor(pos.y - 0.3), pz));
            scanCooldown = 200;
        } else if (!scanActive && scanCooldown > 0) scanCooldown--;
        if (scanActive) scanIceStep(world, 512);
""",
    "initial scan"
)
replace_once(
    "        smoothAngle = smoothAngle * 0.3 + desired * 0.7;               // lekkie wygładzenie",
    "        smoothAngle = smoothAngle * 0.68 + desired * 0.32;             // płynniejsze korekty kierunku",
    "smoothing"
)
replace_once(
    """        boolean turnRight = predicted > c.deadzone;
        boolean turnLeft = predicted < -c.deadzone;
""",
    """        // Histereza zapobiega miganiu klawiszy przy granicy martwej strefy.
        double engage = Math.max(1.5, c.deadzone);
        double release = Math.max(0.7, engage * 0.45);
        if (predicted > engage) steeringState = 1;
        else if (predicted < -engage) steeringState = -1;
        else if (Math.abs(predicted) < release) steeringState = 0;
        boolean turnRight = steeringState > 0;
        boolean turnLeft = steeringState < 0;
""",
    "steering hysteresis"
)
replace_once(
    """        status = String.format("ON  okr. %s  kurs %.0f°  wolne %.0f bl.",
            LapTracker.summary(), smoothAngle, front);
""",
    """        status = String.format("ON  mapa lodu: %d pól  okr. %s  kurs %.0f°  wolne %.0f bl.",
            iceMap.size(), LapTracker.summary(), smoothAngle, front);
""",
    "status"
)
replace_once(
    """    private static boolean isIce(ClientWorld w, double x, double y, double z) {
        return w.getBlockState(BlockPos.ofFloored(x, y - 0.3, z)).isIn(BlockTags.ICE);
    }
""",
    """    private static long iceKey(int x, int z) {
        return (((long) x) << 32) ^ (z & 0xffffffffL);
    }

    /** Rozpoczyna skan; właściwe odczyty są rozłożone na kolejne ticki gry. */
    private static void startIceScan(BlockPos center) {
        iceMap.clear();
        scanX = center.getX() - 64;
        scanZ = center.getZ() - 64;
        scanBaseY = center.getY();
        mapCenterX = center.getX();
        mapCenterZ = center.getZ();
        mapReady = false;
        scanActive = true;
    }

    /** Skanuje maksymalnie limit kolumn X/Z na tick, aby nie powodować przycięć. */
    private static void scanIceStep(ClientWorld world, int limit) {
        BlockPos.Mutable mutable = new BlockPos.Mutable();
        int maxX = mapCenterX + 64;
        int maxZ = mapCenterZ + 64;
        int processed = 0;
        while (scanActive && processed < limit) {
            if (scanX > maxX) {
                scanActive = false;
                mapReady = true;
                break;
            }
            int x = scanX;
            int z = scanZ;
            scanZ++;
            if (scanZ > maxZ) {
                scanZ = mapCenterZ - 64;
                scanX++;
            }
            processed++;
            if (!world.isChunkLoaded(x >> 4, z >> 4)) continue;
            for (int y = scanBaseY - 2; y <= scanBaseY + 2; y++) {
                mutable.set(x, y, z);
                if (world.getBlockState(mutable).isIn(BlockTags.ICE)) {
                    iceMap.put(iceKey(x, z), y);
                    break;
                }
            }
        }
    }

    private static boolean isIce(ClientWorld w, double x, double y, double z) {
        int bx = MathHelper.floor(x), bz = MathHelper.floor(z);
        Integer scannedY = iceMap.get(iceKey(bx, bz));
        if (scannedY != null && Math.abs(scannedY - (int)Math.floor(y - 0.3)) <= 2) return true;
        // Fallback dla fragmentu mapy odsłoniętego po ostatnim skanie.
        return w.getBlockState(BlockPos.ofFloored(x, y - 0.3, z)).isIn(BlockTags.ICE);
    }
""",
    "ice scanner"
)


replace_once(
    """        if (boat == null || !isBoat(boat)) {
            status = "ON (czekam na łódkę)";
            haveLastYaw = false;
            refInit = false;   // nowa jazda = nowy kierunek trasy
            return;
        }""",
    """        if (boat == null || !isBoat(boat)) {
            // Czekaj bez poruszania graczem, dopóki nie wsiądzie do łódki.
            mc.options.forwardKey.setPressed(false);
            mc.options.backKey.setPressed(false);
            mc.options.leftKey.setPressed(false);
            mc.options.rightKey.setPressed(false);
            mc.options.sneakKey.setPressed(false);
            sneaking = false;
            sneakHold = 0;
            status = "ON (czekam na wejście do łódki)";
            haveLastYaw = false;
            refInit = false;
            steeringState = 0;
            return;
        }""",
    "wait for boat"
)
replace_once(
    """    private static void add(Set<String> have, Config c, ItemStack s) {
        if (s.isEmpty()) return;
        String type = c.powerups.get(Registries.ITEM.getId(s.getItem()).toString());
        if (type != null) have.add(type.toUpperCase());
    }""",
    """    private static void add(Set<String> have, Config c, ItemStack s) {
        if (s.isEmpty()) return;
        String id = Registries.ITEM.getId(s.getItem()).toString();
        String type = c.powerups.get(id);
        if (type != null) {
            have.add(type.toUpperCase(java.util.Locale.ROOT));
            return;
        }
        // Wykrywaj nazwy power-upów eventowych, nawet przy niestandardowych ID.
        String name = s.getName().getString().toLowerCase(java.util.Locale.ROOT);
        if (name.contains("triple turbo")) have.add("TRIPLE_TURBO");
        else if (name.contains("turbo")) have.add("TURBO");
        else if (name.contains("star of bethlehem") || name.contains("gwiazda betlejemska")) have.add("TURBO");
        else if (name.contains("golden bell") || name.contains("złoty dzwon") || name.contains("zloty dzwon")) have.add("BELL");
        else if (name.contains("bell") || name.contains("dzwon")) have.add("BELL");
        else if (name.contains("grinch ball") || name.contains("grinchowa kula")) have.add("BALL");
    }""",
    "powerup name detection"
)
replace_once(
    """have.contains("TURBO") && (last ||""",
    """(have.contains("TURBO") || have.contains("TRIPLE_TURBO")) && (last ||""",
    "triple turbo activation"
)


# Druga warstwa: sterowanie jest liczone względem aktualnego dziobu łódki.
# Nie używamy kursu startowego ani kierunku wektora prędkości do wybierania skrętu.
replace_once(
    """        // --- czujniki: wokół KIERUNKU TRASY (ref), a nie bieżącego obrotu łódki ---
        if (!refInit) { ref = yaw; refInit = true; }   // trasa = kierunek, w którym się zrespiłeś
        boolean needIce = c.iceOnly && isIce(world, pos.x, pos.y, pos.z); // jeśli stoimy poza lodem, nie wymagaj go
        double[] dist = new double[RAYS];
        for (int i = 0; i < RAYS; i++) dist[i] = cast(world, pos, ref + angleOf(i), c, others, needIce);

        // --- kierunek: średnia ważona kierunków wolnych promieni ---
        double sx = 0, sy = 0;
        int argMax = 6;
        for (int i = 0; i < RAYS; i++) {
            if (i >= 2 && i <= 10 && dist[i] > dist[argMax]) argMax = i;   // tylko +-60 stopni
            double w = Math.max(0, dist[i] - 2.0) / Math.max(1.0, c.lookAhead - 2.0);
            w = w * w;
            double a = Math.toRadians(angleOf(i));
            sx += w * Math.sin(a);
            sy += w * Math.cos(a);
        }
        double gap;
        if (sx * sx + sy * sy < 1e-6) gap = angleOf(argMax);          // zamknięci - w stronę największej wolnej drogi
        else gap = Math.toDegrees(Math.atan2(sx, sy));
        gap = MathHelper.clamp(gap, -75, 75);                          // nigdy nie zawracaj

        // --- dociskanie do środka: porównaj miejsce po lewej i prawej ---
        double left = (dist[0] + dist[1]) / 2, right = (dist[11] + dist[12]) / 2;
        double lateral = (right - left) / Math.max(1.0, right + left); // + = więcej miejsca po prawej
        double desired = MathHelper.clamp(gap + lateral * c.centering, -75, 75);

        smoothAngle = smoothAngle * 0.68 + desired * 0.32;             // płynniejsze korekty kierunku
        double target = ref + smoothAngle;                             // docelowy kurs (absolutny)

        // kierunek trasy powoli podąża za torem (zakręty), ale nie skacze
        ref = MathHelper.wrapDegrees(ref + MathHelper.clamp(gap * 0.25, -c.refTurnRate, c.refTurnRate));
""",
    """        // Czujniki są zawsze ustawione względem DZIÓBKA łódki.
        // Gdy przed łódką jest wolno, nie wymyślaj skrętu — jedź prosto.
        boolean needIce = c.iceOnly && isIce(world, pos.x, pos.y, pos.z);
        double[] dist = new double[RAYS];
        for (int i = 0; i < RAYS; i++) dist[i] = cast(world, pos, yaw + angleOf(i), c, others, needIce);

        double sx = 0, sy = 0;
        int argMax = 6;
        for (int i = 0; i < RAYS; i++) {
            if (i >= 2 && i <= 10 && dist[i] > dist[argMax]) argMax = i;
            double w = Math.max(0, dist[i] - 2.0) / Math.max(1.0, c.lookAhead - 2.0);
            w *= w;
            double a = Math.toRadians(angleOf(i));
            sx += w * Math.sin(a);
            sy += w * Math.cos(a);
        }
        double gap = (sx * sx + sy * sy < 1e-6)
            ? angleOf(argMax) : Math.toDegrees(Math.atan2(sx, sy));
        gap = MathHelper.clamp(gap, -55, 55);

        double left = (dist[0] + dist[1] + dist[2]) / 3.0;
        double right = (dist[10] + dist[11] + dist[12]) / 3.0;
        double lateral = (right - left) / Math.max(1.0, right + left);
        double desired = MathHelper.clamp(gap + lateral * (c.centering * 0.45), -55, 55);

        // Mocne tłumienie zmian celu: wygasza naprzemienne korekty lewo/prawo.
        smoothAngle = smoothAngle * 0.90 + desired * 0.10;
        double target = yaw + smoothAngle;
""",
    "bow-relative smooth steering"
)
replace_once(
    """        // --- przód łódki (do hamowania): wzdłuż dziobu i wzdłuż ruchu ---
        double front = cast(world, pos, yaw, c, others, needIce);
        if (speed > 0.3) {
            Vec3d v = boat.getVelocity();
            double velHeading = Math.toDegrees(Math.atan2(-v.x, v.z));
            front = Math.min(front, cast(world, pos, velHeading, c, others, needIce));
        }
""",
    """        // Hamowanie i ocena przeszkód wyłącznie w kierunku, w którym patrzy dziób.
        double front = cast(world, pos, yaw, c, others, needIce);
""",
    "bow-only front sensor"
)

p.write_text(s, encoding="utf-8")

# Install route memory and wire R/P controls into the client initializer.
route_source = Path("patches/RouteMemory.java")
if not route_source.is_file():
    raise SystemExit("Missing patches/RouteMemory.java")
(route_source.parent.parent / "extracted").mkdir(exist_ok=True)
target_route = p.parent / "RouteMemory.java"
target_route.write_text(route_source.read_text(encoding="utf-8"), encoding="utf-8")

screen_source = Path("patches/RouteMemoryScreen.java")
if not screen_source.is_file():
    raise SystemExit("Missing patches/RouteMemoryScreen.java")
(p.parent / "RouteMemoryScreen.java").write_text(screen_source.read_text(encoding="utf-8"), encoding="utf-8")

client_files = list(p.parent.glob("BoatBotClient.java"))
if len(client_files) != 1:
    raise SystemExit(f"Expected one BoatBotClient.java beside Autopilot.java, found {len(client_files)}")
client = client_files[0]
cs = client.read_text(encoding="utf-8")

def client_replace(old, new, label):
    global cs
    count = cs.count(old)
    if count != 1:
        raise SystemExit(f"BoatBotClient patch mismatch for {label}: expected 1 match, got {count}")
    cs = cs.replace(old, new, 1)

client_replace(
    "private static KeyBinding toggleKey, dumpKey, lapKey;",
    "private static KeyBinding toggleKey, dumpKey, lapKey, recordRouteKey, playRouteKey, guiKey;",
    "route key fields"
)
client_replace(
    '        lapKey = KeyBindingHelper.registerKeyBinding(\n            new KeyBinding("key.boatbot.lapdump", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_L, "category.boatbot"));',
    '        lapKey = KeyBindingHelper.registerKeyBinding(\n            new KeyBinding("key.boatbot.lapdump", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_L, "category.boatbot"));\n        recordRouteKey = KeyBindingHelper.registerKeyBinding(\n            new KeyBinding("key.boatbot.record_route", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_R, "category.boatbot"));\n        playRouteKey = KeyBindingHelper.registerKeyBinding(\n            new KeyBinding("key.boatbot.play_route", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_B, "category.boatbot"));\n        RouteMemory.load();',
    "route key registration"
)
client_replace(
    '        playRouteKey = KeyBindingHelper.registerKeyBinding(\\n            new KeyBinding("key.boatbot.play_route", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_B, "category.boatbot"));\\n        RouteMemory.load();',
    '        playRouteKey = KeyBindingHelper.registerKeyBinding(\\n            new KeyBinding("key.boatbot.play_route", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_B, "category.boatbot"));\\n        guiKey = KeyBindingHelper.registerKeyBinding(\\n            new KeyBinding("key.boatbot.gui", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_RIGHT_SHIFT, "category.boatbot"));\\n        RouteMemory.load();',
    "Right Shift GUI key"
)
client_replace(
    '            while (lapKey.wasPressed()) LapTracker.dump(mc);\\n            while (recordRouteKey.wasPressed()) RouteMemory.toggleRecording(mc);\\n            while (playRouteKey.wasPressed()) RouteMemory.togglePlayback(mc);\\n            LapTracker.tick(mc);',
    '            while (lapKey.wasPressed()) LapTracker.dump(mc);\\n            while (recordRouteKey.wasPressed()) RouteMemory.toggleRecording(mc);\\n            while (playRouteKey.wasPressed()) RouteMemory.togglePlayback(mc);\\n            while (guiKey.wasPressed()) mc.setScreen(new RouteMemoryScreen());\\n            LapTracker.tick(mc);',
    "GUI open"
)
client_replace(
    '            while (lapKey.wasPressed()) LapTracker.dump(mc);\\n            while (recordRouteKey.wasPressed()) RouteMemory.toggleRecording(mc);\\n            while (playRouteKey.wasPressed()) RouteMemory.togglePlayback(mc);\\n            while (guiKey.wasPressed()) mc.setScreen(new RouteMemoryScreen());\\n            LapTracker.tick(mc);\\n            if (RouteMemory.tickPlayback(mc)) return;\\n            Autopilot.tick(mc);\\n            RouteMemory.recordTick(mc);',
    '            while (lapKey.wasPressed()) LapTracker.dump(mc);\\n            while (recordRouteKey.wasPressed()) RouteMemory.toggleRecording(mc);\\n            while (playRouteKey.wasPressed()) RouteMemory.togglePlayback(mc);\\n            while (guiKey.wasPressed()) mc.setScreen(new RouteMemoryScreen());\\n            LapTracker.tick(mc);\\n            if (RouteMemory.tickPlayback(mc)) return;\\n            Autopilot.tick(mc);\\n            RouteMemory.recordTick(mc);',
    "ensure tick integration"
)
client_replace(
    '            while (lapKey.wasPressed()) LapTracker.dump(mc);\n            LapTracker.tick(mc);\n            Autopilot.tick(mc);',
    '            while (lapKey.wasPressed()) LapTracker.dump(mc);\n            while (recordRouteKey.wasPressed()) RouteMemory.toggleRecording(mc);\n            while (playRouteKey.wasPressed()) RouteMemory.togglePlayback(mc);\n            LapTracker.tick(mc);\n            if (RouteMemory.tickPlayback(mc)) return;\n            Autopilot.tick(mc);\n            RouteMemory.recordTick(mc);',
    "route tick integration"
)
client.write_text(cs, encoding="utf-8")

project_roots = [parent for parent in p.parents if (parent / "src/main/resources").is_dir()]
if len(project_roots) != 1:
    raise SystemExit(f"Expected one Gradle project root for language resources, found {len(project_roots)}")
lang_files = [project_roots[0] / "src/main/resources/assets/boatbot/lang/en_us.json"]
if lang_files[0].is_file():
    lang = lang_files[0]
    data = lang.read_text(encoding="utf-8")
    data = data.rstrip()
    if data.endswith("}"):
        data = data[:-1].rstrip() + ',\n  "key.boatbot.record_route": "Record / save boat route (R)",\n  "key.boatbot.play_route": "Play / stop saved route (B)"\n}\n'
        lang.write_text(data, encoding="utf-8")

print(f"Applied autopilot and route-memory patches to {p}")
