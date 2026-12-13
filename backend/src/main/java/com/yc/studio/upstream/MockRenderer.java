package com.yc.studio.upstream;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.metadata.IIOMetadataNode;
import javax.imageio.stream.ImageOutputStream;
import java.awt.*;
import java.awt.geom.Ellipse2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.Random;

/**
 * 本地占位内容渲染：不依赖任何模型或 ffmpeg。
 * <p>图片输出「海报风」PNG（提示词排版 + 双色渐变 + 噪点），
 * 视频输出多帧 GIF（同一套排版加移动光带），用于演示播放效果。
 * 所有产物都带「模拟」标识，避免被误认为真实模型输出。
 */
final class MockRenderer {

    private static final int W = 640;
    private static final int H = 360;

    private MockRenderer() {
    }

    static byte[] poster(String prompt, String seed) {
        BufferedImage image = draw(prompt, seed, 0, 1);
        return encode(image, "png");
    }

    static byte[] posterJpeg(String prompt, String seed) {
        BufferedImage image = draw(prompt, seed, 0, 1);
        return encode(image, "jpg");
    }

    static byte[] animation(String prompt, String seed) {
        int frames = 10;
        BufferedImage[] images = new BufferedImage[frames];
        for (int i = 0; i < frames; i++) {
            images[i] = draw(prompt, seed, i, frames);
        }
        return encodeGif(images, 90);
    }

    // ---------------------------------------------------------------- drawing

    private static BufferedImage draw(String prompt, String seed, int frame, int total) {
        BufferedImage image = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);

        int hash = Math.abs((seed + "|" + prompt).hashCode());
        float hue = (hash % 360) / 360f;

        Color dark = Color.getHSBColor(hue, 0.45f, 0.22f);
        Color mid = Color.getHSBColor((hue + 0.08f) % 1f, 0.55f, 0.48f);
        Color light = Color.getHSBColor((hue + 0.16f) % 1f, 0.35f, 0.78f);

        g.setPaint(new GradientPaint(0, 0, dark, W, H, mid));
        g.fillRect(0, 0, W, H);

        // 移动光带：GIF 时随帧移动，静态图固定在中间
        double progress = total <= 1 ? 0.5 : (double) frame / total;
        int bandX = (int) (-W * 0.4 + progress * W * 1.4);
        g.setPaint(new GradientPaint(bandX, 0, new Color(light.getRed(), light.getGreen(), light.getBlue(), 0),
                (float) (bandX + W * 0.45), H, new Color(light.getRed(), light.getGreen(), light.getBlue(), 70), true));
        g.fillRect(0, 0, W, H);

        // 噪点纹理
        Random random = new Random(hash);
        g.setColor(new Color(255, 255, 255, 12));
        for (int i = 0; i < 260; i++) {
            int x = random.nextInt(W);
            int y = random.nextInt(H);
            g.fill(new Ellipse2D.Double(x, y, 1.4, 1.4));
        }

        // 装饰圆
        g.setColor(new Color(255, 255, 255, 18));
        g.fillOval(W - 210, -90, 300, 300);
        g.setColor(new Color(255, 255, 255, 10));
        g.fillOval(-80, H - 140, 260, 260);

        // 提示词排版
        String text = (prompt == null || prompt.isBlank()) ? "未命名画面" : prompt.trim();
        g.setFont(new Font("Dialog", Font.BOLD, 30));
        g.setColor(new Color(255, 255, 255, 235));
        int lineHeight = 42;
        int maxWidth = W - 120;
        java.util.List<String> lines = wrap(g, text, maxWidth, 3);
        int startY = H / 2 - (lines.size() - 1) * lineHeight / 2 + 4;
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            int x = (W - g.getFontMetrics().stringWidth(line)) / 2;
            g.drawString(line, x, startY + i * lineHeight);
        }

        // 模拟标识
        g.setFont(new Font("Dialog", Font.PLAIN, 13));
        g.setColor(new Color(255, 255, 255, 150));
        String tag = "模拟生成 · MOCK";
        g.drawString(tag, 28, H - 26);

        g.setColor(new Color(255, 255, 255, 40));
        g.setStroke(new BasicStroke(1f));
        g.drawRect(0, 0, W - 1, H - 1);
        g.dispose();
        return image;
    }

    private static java.util.List<String> wrap(Graphics2D g, String text, int maxWidth, int maxLines) {
        java.util.List<String> lines = new java.util.ArrayList<>();
        FontMetrics fm = g.getFontMetrics();
        StringBuilder current = new StringBuilder();
        for (char c : text.toCharArray()) {
            if (c == '\n') {
                lines.add(current.toString());
                current.setLength(0);
                continue;
            }
            if (fm.stringWidth(current.toString() + c) > maxWidth) {
                lines.add(current.toString());
                current.setLength(0);
                if (lines.size() == maxLines - 1) {
                    break;
                }
            }
            current.append(c);
        }
        if (lines.size() < maxLines && current.length() > 0) {
            String rest = current.toString();
            if (lines.size() == maxLines - 1) {
                while (fm.stringWidth(rest + "…") > maxWidth && rest.length() > 1) {
                    rest = rest.substring(0, rest.length() - 1);
                }
                rest = rest + "…";
            }
            lines.add(rest);
        }
        return lines.isEmpty() ? java.util.List.of("") : lines;
    }

    // ---------------------------------------------------------------- encoding

    private static byte[] encode(BufferedImage image, String format) {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            ImageIO.write(image, format, out);
            return out.toByteArray();
        } catch (Exception e) {
            throw new IllegalStateException("encode " + format + " failed", e);
        }
    }

    private static byte[] encodeGif(BufferedImage[] images, int delayMs) {
        ImageWriter writer = ImageIO.getImageWritersByFormatName("gif").next();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ImageOutputStream stream = ImageIO.createImageOutputStream(out)) {
            writer.setOutput(stream);
            writer.prepareWriteSequence(null);
            for (int i = 0; i < images.length; i++) {
                ImageWriteParam param = writer.getDefaultWriteParam();
                IIOMetadata metadata = writer.getDefaultImageMetadata(
                        new javax.imageio.ImageTypeSpecifier(images[i]), param);
                configureGif(metadata, delayMs, i == 0);
                writer.writeToSequence(new IIOImage(images[i], null, metadata), param);
            }
            writer.endWriteSequence();
        } catch (Exception e) {
            throw new IllegalStateException("encode gif failed", e);
        } finally {
            writer.dispose();
        }
        return out.toByteArray();
    }

    private static void configureGif(IIOMetadata metadata, int delayMs, boolean firstFrame) throws Exception {
        String format = metadata.getNativeMetadataFormatName();
        IIOMetadataNode root = (IIOMetadataNode) metadata.getAsTree(format);

        IIOMetadataNode gce = child(root, "GraphicControlExtension");
        gce.setAttribute("disposalMethod", "none");
        gce.setAttribute("userInputFlag", "FALSE");
        gce.setAttribute("transparentColorFlag", "FALSE");
        gce.setAttribute("delayTime", String.valueOf(Math.max(2, delayMs / 10)));
        gce.setAttribute("transparentColorIndex", "0");

        if (firstFrame) {
            IIOMetadataNode appExtensions = child(root, "ApplicationExtensions");
            IIOMetadataNode netscape = new IIOMetadataNode("ApplicationExtension");
            netscape.setAttribute("applicationID", "NETSCAPE");
            netscape.setAttribute("authenticationCode", "2.0");
            netscape.setUserObject(new byte[]{0x1, 0x0, 0x0});
            appExtensions.appendChild(netscape);
        }
        metadata.setFromTree(format, root);
    }

    private static IIOMetadataNode child(IIOMetadataNode root, String name) {
        for (int i = 0; i < root.getLength(); i++) {
            if (root.item(i).getNodeName().equalsIgnoreCase(name)) {
                return (IIOMetadataNode) root.item(i);
            }
        }
        IIOMetadataNode node = new IIOMetadataNode(name);
        root.appendChild(node);
        return node;
    }
}
