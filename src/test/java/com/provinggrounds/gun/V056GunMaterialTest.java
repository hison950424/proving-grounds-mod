package com.provinggrounds.gun;

import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** 檔案: V056GunMaterialTest.java  目的: Glock 貼圖的金屬／聚合物質感對比與產生腳本零 numpy 依賴。 */
class V056GunMaterialTest {

    private static double rowLuma(BufferedImage img, int tileX, int tileY, int row) {
        double sum = 0.0;
        for (int x = 16; x < 112; x++) {
            int c = img.getRGB(tileX * 128 + x, tileY * 128 + row);
            sum += 0.299 * ((c >> 16) & 255) + 0.587 * ((c >> 8) & 255) + 0.114 * (c & 255);
        }
        return sum / 96.0;
    }

    private static double[] range(BufferedImage img, int tileX, int tileY) {
        double min = 255.0, max = 0.0;
        for (int row = 8; row < 120; row++) {
            double v = rowLuma(img, tileX, tileY, row);
            min = Math.min(min, v);
            max = Math.max(max, v);
        }
        return new double[] { min, max };
    }

    @Test
    void metalSlideHasSpecularBandsAndEdgeHighlightWhilePolymerStaysMatte() throws IOException {
        BufferedImage img = ImageIO.read(new File("src/main/resources/assets/provinggrounds/textures/item/glock_17.png"));
        assertEquals(512, img.getWidth());
        double[] slide = range(img, 0, 0);
        double[] barrel = range(img, 0, 1);
        double[] polymer = range(img, 0, 2);
        assertTrue(slide[1] - slide[0] > 30.0, "滑套需有高光帶，反差=" + (slide[1] - slide[0]));
        assertTrue(barrel[1] - barrel[0] > 30.0, "槍管需有圓柱高光");
        assertTrue(polymer[1] - polymer[0] < 22.0, "聚合物下槍身需霧面，反差=" + (polymer[1] - polymer[0]));
        assertTrue(rowLuma(img, 0, 0, 1) > rowLuma(img, 0, 0, 126) + 60.0, "上緣亮稜線、下緣 AO");
    }

    @Test
    void modelGeneratorNeedsNoNumpy() throws IOException {
        String script = Files.readString(Path.of("scripts/generate_gun_models.py"), StandardCharsets.UTF_8);
        assertFalse(script.matches("(?s).*\n\s*(import numpy|from numpy).*"));
    }
}
