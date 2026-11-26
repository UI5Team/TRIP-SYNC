package com.tripsync.export;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** 여행 카드 PNG 저장: 쓴 픽셀이 그대로 다시 읽히는지. */
class PngImagesTest {

    @Test
    void writesPixelsThatReadBackExactly(@TempDir Path dir) throws IOException {
        int[] argb = {0xFF2F6FED, 0xFFFFFFFF, 0x80F07A1C, 0xFF000000, 0xFF2EA362, 0x00000000};
        File file = dir.resolve("card.png").toFile();
        PngImages.write(argb, 3, 2, file);

        BufferedImage back = ImageIO.read(file);
        assertEquals(3, back.getWidth());
        assertEquals(2, back.getHeight());
        assertEquals(0xFF2F6FED, back.getRGB(0, 0));
        assertEquals(0x80F07A1C, back.getRGB(2, 0), "반투명도 그대로");
        assertEquals(0xFF2EA362, back.getRGB(1, 1));
    }

    @Test
    void wrongSizeIsAnError(@TempDir Path dir) {
        File file = dir.resolve("bad.png").toFile();
        assertThrows(IOException.class, () -> PngImages.write(new int[5], 3, 2, file));
        assertThrows(IOException.class, () -> PngImages.write(new int[0], 0, 0, file));
    }
}
