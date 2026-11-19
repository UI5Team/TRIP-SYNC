package com.tripsync.ui;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import javax.imageio.ImageIO;

import javafx.application.Platform;
import javafx.scene.image.PixelReader;
import javafx.scene.image.WritableImage;

/**
 * 개발용 도구: AppIcon.render() 로 그린 로고를 PNG(크기별)와 Windows 아이콘(.ico)으로 저장한다.
 * 로고 그림을 바꿨을 때만 실행한다. 앱 실행에는 쓰이지 않는다.
 *
 * 사용법: AppIconExport <png 폴더> [ico 파일]
 *   예) src/main/resources/com/tripsync/icon   packaging/tripsync.ico
 */
public final class AppIconExport {

    private AppIconExport() {
    }

    public static void main(String[] args) throws Exception {
        Path pngDir = Path.of(args[0]);
        Path ico = args.length > 1 ? Path.of(args[1]) : null;
        Files.createDirectories(pngDir);

        CompletableFuture<List<byte[]>> done = new CompletableFuture<>();
        Platform.startup(() -> {
            try {
                List<byte[]> pngs = new ArrayList<>();
                for (int size : AppIcon.SIZES) {
                    byte[] png = png(AppIcon.render(size));
                    Files.write(pngDir.resolve("tripsync-" + size + ".png"), png);
                    pngs.add(png);
                }
                done.complete(pngs);
            } catch (Exception e) {
                done.completeExceptionally(e);
            }
        });
        List<byte[]> pngs = done.get();
        if (ico != null) {
            if (ico.getParent() != null) {
                Files.createDirectories(ico.getParent());
            }
            Files.write(ico, ico(pngs));
        }
        System.out.println("saved " + pngs.size() + " PNG" + (ico == null ? "" : " + " + ico));
        Platform.exit();
    }

    private static byte[] png(WritableImage image) throws IOException {
        int w = (int) image.getWidth();
        int h = (int) image.getHeight();
        BufferedImage buffered = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        PixelReader reader = image.getPixelReader();
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                buffered.setRGB(x, y, reader.getArgb(x, y));
            }
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(buffered, "png", out);
        return out.toByteArray();
    }

    /** PNG 를 그대로 담은 .ico (Windows Vista 이상이 읽는 형식). */
    private static byte[] ico(List<byte[]> pngs) {
        int count = pngs.size();
        int offset = 6 + 16 * count;
        int total = offset + pngs.stream().mapToInt(p -> p.length).sum();
        ByteBuffer buffer = ByteBuffer.allocate(total).order(ByteOrder.LITTLE_ENDIAN);
        buffer.putShort((short) 0).putShort((short) 1).putShort((short) count);
        for (int i = 0; i < count; i++) {
            int size = AppIcon.SIZES[i];
            byte[] png = pngs.get(i);
            buffer.put((byte) (size >= 256 ? 0 : size)).put((byte) (size >= 256 ? 0 : size));
            buffer.put((byte) 0).put((byte) 0);
            buffer.putShort((short) 1).putShort((short) 32);
            buffer.putInt(png.length).putInt(offset);
            offset += png.length;
        }
        for (byte[] png : pngs) {
            buffer.put(png);
        }
        return buffer.array();
    }
}
