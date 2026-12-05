package gg.heartfall;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.generator.ChunkGenerator;

import java.util.Random;

/** Builds the lobby: a floating obsidian island with a giant glowing heart. */
final class HubBuilder {

    private HubBuilder() { }

    /** Empty world generator (pure void). */
    static final class VoidGen extends ChunkGenerator {
        @Override
        public Location getFixedSpawnLocation(World world, Random random) {
            return new Location(world, 0.5, 101, 0.5);
        }
    }

    private static final String[] HEART = {
            ".XXX...XXX.",
            "XXXXX.XXXXX",
            "XXXXXXXXXXX",
            "XXXXXXXXXXX",
            "XXXXXXXXXXX",
            ".XXXXXXXXX.",
            "..XXXXXXX..",
            "...XXXXX...",
            "....XXX....",
            ".....X....."
    };

    private static void set(World w, int x, int y, int z, Material m) {
        w.getBlockAt(x, y, z).setType(m, false);
    }

    /** Builds the lobby around (0, 100, 0) and returns the spawn point. */
    static Location build(World w) {
        final int cx = 0, cz = 0, y = 100, radius = 18;

        // top deck: checkerboard, ember ring, crying-obsidian rim
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                double d = Math.sqrt(dx * dx + dz * dz);
                if (d > radius) continue;
                Material m;
                if (d > radius - 1.5) m = Material.CRYING_OBSIDIAN;
                else if (d >= 11 && d < 12.5) m = Material.SHROOMLIGHT;
                else m = ((dx + dz) & 1) == 0 ? Material.POLISHED_DEEPSLATE : Material.DEEPSLATE_TILES;
                set(w, cx + dx, y - 1, cz + dz, m);
            }
        }

        // tapered underside so it reads as a floating island
        for (int depth = 1; depth <= 6; depth++) {
            int r = radius - depth * 3;
            if (r <= 0) break;
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (Math.sqrt(dx * dx + dz * dz) > r) continue;
                    set(w, cx + dx, y - 1 - depth, cz + dz, depth == 1 ? Material.OBSIDIAN : Material.DEEPSLATE);
                }
            }
        }

        // four corner pillars with soul lanterns
        int[][] pillars = {{10, 10}, {-10, 10}, {10, -10}, {-10, -10}};
        for (int[] p : pillars) {
            for (int h = 0; h < 6; h++) set(w, cx + p[0], y + h, cz + p[1], Material.POLISHED_BLACKSTONE_BRICKS);
            set(w, cx + p[0], y + 6, cz + p[1], Material.SOUL_LANTERN);
        }

        // pedestal
        for (int h = 0; h < 7; h++) set(w, cx, y + h, cz, Material.CRYING_OBSIDIAN);

        // the giant heart: ruby glass in front, shroomlight behind so it glows
        int top = y + 16;
        for (int r = 0; r < HEART.length; r++) {
            for (int c = 0; c < HEART[r].length(); c++) {
                if (HEART[r].charAt(c) != 'X') continue;
                int x = cx - 5 + c;
                int yy = top - r;
                set(w, x, yy, cz, Material.RED_STAINED_GLASS);
                set(w, x, yy, cz - 1, Material.SHROOMLIGHT);
            }
        }

        return new Location(w, cx + 0.5, y, cz + 10.5, 180f, 0f);
    }
}
