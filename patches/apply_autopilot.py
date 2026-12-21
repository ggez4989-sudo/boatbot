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
        if (!mapReady || scanCooldown <= 0 || Math.abs(px - mapCenterX) > 24 || Math.abs(pz - mapCenterZ) > 24) {
            scanIce(world, new BlockPos(px, MathHelper.floor(pos.y - 0.3), pz));
            scanCooldown = 200;
        } else scanCooldown--;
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

    /** Skanuje załadowany teren wokół łódki, bez doczytywania nowych chunków. */
    private static void scanIce(ClientWorld world, BlockPos center) {
        iceMap.clear();
        final int radius = 64;
        final int baseY = center.getY();
        BlockPos.Mutable mutable = new BlockPos.Mutable();
        for (int x = center.getX() - radius; x <= center.getX() + radius; x++) {
            for (int z = center.getZ() - radius; z <= center.getZ() + radius; z++) {
                if (!world.isChunkLoaded(x >> 4, z >> 4)) continue;
                for (int y = baseY - 2; y <= baseY + 2; y++) {
                    mutable.set(x, y, z);
                    if (world.getBlockState(mutable).isIn(BlockTags.ICE)) {
                        iceMap.put(iceKey(x, z), y);
                        break;
                    }
                }
            }
        }
        mapCenterX = center.getX();
        mapCenterZ = center.getZ();
        mapReady = true;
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
    """            (have.contains("TURBO") && (last || (front >= c.lookAhead * 0.8 && Math.abs(heading) <= 12)));""",
    """            ((have.contains("TURBO") || have.contains("TRIPLE_TURBO")) && (last || (front >= c.lookAhead * 0.8 && Math.abs(heading) <= 12)));""",
    "triple turbo activation"
)

p.write_text(s, encoding="utf-8")
print(f"Applied autopilot patch to {p}")
