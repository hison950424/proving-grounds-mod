package com.provinggrounds.data;

import com.provinggrounds.data.BRMapLayout.Plan;
import com.provinggrounds.data.BRMapPresets.Preset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Assumptions;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;

/**
 * 檔案: BRMapPreviewTest.java
 * 目的: 不進遊戲就把五張主題地圖的地形、水系、道路與建築畫成俯視圖（build/map-preview/*.png），
 *       調整生成器時用肉眼檢查。只有設定環境變數 PG_MAP_PREVIEW=1 才會跑（平常 check 不跑，省時間）。
 */
class BRMapPreviewTest {

    @Test
    void renderPreviews() throws Exception {
        Assumptions.assumeTrue(System.getenv("PG_MAP_PREVIEW") != null, "未設定 PG_MAP_PREVIEW，略過俯視圖");
        File dir = new File("build/map-preview");
        dir.mkdirs();
        String only = System.getenv("PG_MAP_ONLY"); // 只畫某一張（預設 key，例如 neon）
        int scaleEnv = System.getenv("PG_MAP_SCALE") == null ? 2 : Math.max(1, Integer.parseInt(System.getenv("PG_MAP_SCALE")));
        for (Preset preset : BRMapPresets.all()) {
            if (only != null && !only.equals(preset.key())) continue;
            long t0 = System.currentTimeMillis();
            Plan plan = BRMapLayout.rollPlan(preset, preset.seed(), 5000, 5000);
            long t1 = System.currentTimeMillis();
            int r = preset.radius();
            int scale = scaleEnv;
            int size = (2 * r + 40) / scale;
            BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_RGB);
            int cx = plan.centerX, cz = plan.centerZ;
            for (int py = 0; py < size; py++) {
                for (int px = 0; px < size; px++) {
                    int wx = cx - r - 20 + px * scale, wz = cz - r - 20 + py * scale;
                    img.setRGB(px, py, colorAt(plan, wx, wz, scale));
                }
            }
            for (BRMapLayout.RoadSeg s : plan.roads) {
                drawLine(img, plan, s.x0(), s.z0(), s.x1(), s.z1(), r, scale, switch (s.kind()) { case 0 -> 0x404040; case 1 -> 0xE8E0C0; case 2 -> 0xFFE060; default -> 0xFF8040; });
            }
            for (BRMapLayout.PlacedBuilding b : plan.buildings) fill(img, plan, b.minX(), b.maxX(), b.minZ(), b.maxZ(), r, scale, 0xD04030);
            for (BRMapLayout.SmallBuilding b : plan.smallBuildings) fill(img, plan, b.minX(), b.maxX(), b.minZ(), b.maxZ(), r, scale, 0xE08040);
            for (net.minecraft.core.BlockPos a : plan.altars) fill(img, plan, a.getX() - 3, a.getX() + 3, a.getZ() - 3, a.getZ() + 3, r, scale, 0xFFFF00);
            long v0 = System.currentTimeMillis();
            BRVegetation.Region reg = new BRVegetation.Region(plan, plan.centerX - r, plan.centerX + r, plan.centerZ - r, plan.centerZ + r);
            java.util.List<BRVegetation.Plant> trees = BRVegetation.trees(reg, plan.centerX - r, plan.centerX + r, plan.centerZ - r, plan.centerZ + r);
            for (BRVegetation.Plant t : trees) {
                int rgb = switch (t.kind()) {
                    case SPRUCE, SNAG -> 0x0B3D2E;
                    case CHERRY -> 0xE87FB0;
                    case ACACIA -> 0x9A9A2A;
                    case BIRCH -> 0x5FAE3A;
                    default -> 0x1F6B1F;
                };
                fill(img, plan, t.x() - 2, t.x() + 2, t.z() - 2, t.z() + 2, r, scale, rgb);
            }
            for (BRVegetation.Plant st : BRVegetation.sites(reg, plan.centerX - r, plan.centerX + r, plan.centerZ - r, plan.centerZ + r)) {
                int rgb = switch (st.kind()) {
                    case FIELD -> 0xE8D040;
                    case CAMP -> 0xFF8800;
                    case RUIN -> 0x888888;
                    case BOULDER -> 0x555555;
                    default -> 0x7A4A20;
                };
                fill(img, plan, st.x() - st.rx() / 2, st.x() + st.rx() / 2, st.z() - st.rz() / 2, st.z() + st.rz() / 2, r, scale, rgb);
            }
            long v1 = System.currentTimeMillis();
            int smallCount = BRVegetation.smalls(reg, plan.centerX - r, plan.centerX + r, plan.centerZ - r, plan.centerZ + r).size();
            System.out.println(preset.key() + " trees " + trees.size() + " smalls " + smallCount + " treesMs " + (v1 - v0)
                + " smallsMs " + (System.currentTimeMillis() - v1));
            ImageIO.write(img, "png", new File(dir, preset.key() + ".png"));
            int inland = 0, sea = 0, tot = 0;
            for (int x = -r; x <= r; x += 4) {
                for (int z = -r; z <= r; z += 4) {
                    if (Math.hypot(x, z) > r) continue;
                    tot++;
                    if (plan.inlandWater(cx + x, cz + z)) inland++;
                    else if (plan.waterTop(cx + x, cz + z) != Plan.NO_WATER) sea++;
                }
            }
            System.out.printf("%s water ratio: inland %.1f%% sea %.1f%%%n", preset.key(), 100.0 * inland / tot, 100.0 * sea / tot);
            BRHydrology hy = BRHydrology.of(plan.preset);
            System.out.printf("%s plan %d ms segs %d riverLen %.0f lakeCells %d ponds %d salt %d conflicts %d%n",
                preset.key(), t1 - t0, hy.segments(), hy.riverLength, hy.lakeCells, hy.ponds(), hy.salt(), hy.conflicts);
        }
    }

    static int colorAt(Plan plan, int wx, int wz, int step) {
        int y = plan.surfaceY(wx, wz);
        int wt = plan.waterTop(wx, wz);
        double slope = (plan.surfaceY(wx + step, wz) - plan.surfaceY(wx - step, wz)) * 0.9
            + (plan.surfaceY(wx, wz + step) - plan.surfaceY(wx, wz - step)) * 0.9;
        double shade = Math.max(-0.6, Math.min(0.6, -slope * 0.12));
        if (wt != Plan.NO_WATER) {
            int depth = wt - y;
            int b = Math.max(90, 230 - depth * 18);
            return (40 << 16) | (90 + (int) (20 * shade) << 8) | b;
        }
        double h = Math.max(0, Math.min(1, (y - 60) / 40.0));
        int rr = (int) (70 + 130 * h), gg = (int) (130 + 70 * (1 - Math.abs(h - 0.35))), bb = (int) (60 + 120 * h * h);
        rr = clamp((int) (rr * (1 + shade)));
        gg = clamp((int) (gg * (1 + shade)));
        bb = clamp((int) (bb * (1 + shade)));
        return (rr << 16) | (gg << 8) | bb;
    }

    private static int clamp(int v) { return Math.max(0, Math.min(255, v)); }

    private static void fill(BufferedImage img, Plan plan, int x0, int x1, int z0, int z1, int r, int scale, int rgb) {
        for (int x = x0; x <= x1; x += 1) {
            for (int z = z0; z <= z1; z += 1) set(img, plan, x, z, r, scale, rgb);
        }
    }

    private static void drawLine(BufferedImage img, Plan plan, int x0, int z0, int x1, int z1, int r, int scale, int rgb) {
        int n = Math.max(Math.abs(x1 - x0), Math.abs(z1 - z0));
        for (int i = 0; i <= n; i++) {
            set(img, plan, x0 + (x1 - x0) * i / Math.max(1, n), z0 + (z1 - z0) * i / Math.max(1, n), r, scale, rgb);
        }
    }

    private static void set(BufferedImage img, Plan plan, int wx, int wz, int r, int scale, int rgb) {
        int px = (wx - (plan.centerX - r - 20)) / scale, py = (wz - (plan.centerZ - r - 20)) / scale;
        if (px >= 0 && py >= 0 && px < img.getWidth() && py < img.getHeight()) img.setRGB(px, py, rgb);
    }
}
