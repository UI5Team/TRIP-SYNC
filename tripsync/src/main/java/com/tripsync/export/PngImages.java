package com.tripsync.export;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;

import javax.imageio.ImageIO;

/**
 * 화면에서 만든 그림(ARGB 픽셀)을 PNG 파일로 쓴다. JavaFX 의 그림 → 픽셀 배열 변환은 화면 스레드에서 하고,
 * 이 클래스의 파일 쓰기는 다른 스레드에서 해도 된다.
 */
public final class PngImages {

    private PngImages() {
    }

    /**
     * @param argb 한 줄씩 이어 붙인 픽셀 (0xAARRGGBB), 길이 = width × height
     */
    public static void write(int[] argb, int width, int height, File file) throws IOException {
        if (width <= 0 || height <= 0 || argb.length != width * height) {
            throw new IOException("그림 크기가 올바르지 않습니다: " + width + "×" + height);
        }
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(0, 0, width, height, argb, 0, width);
        if (!ImageIO.write(image, "png", file)) {
            throw new IOException("PNG 로 저장할 수 없습니다.");
        }
    }
}
