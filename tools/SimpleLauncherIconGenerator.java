import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

public final class SimpleLauncherIconGenerator {
    private static final Color BG_TOP = new Color(0x1a, 0x4d, 0x3f);
    private static final Color BG_BOTTOM = new Color(0x0b, 0x21, 0x1d);
    private static final Color TILE_LIGHT = new Color(0xbd, 0xe8, 0xc9);
    private static final Color TILE_DARK = new Color(0x83, 0xc4, 0x9b);

    private static void rounded(Graphics2D g, float x, float y, float w, float h, float r, Color color) {
        g.setColor(color);
        g.fill(new RoundRectangle2D.Float(x, y, w, h, r, r));
    }

    private static void draw(int size, File output, boolean round) throws Exception {
        BufferedImage image = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        float s = size / 108f;
        Shape mask = round
                ? new java.awt.geom.Ellipse2D.Float(1, 1, size - 2, size - 2)
                : new RoundRectangle2D.Float(1, 1, size - 2, size - 2, size * .24f, size * .24f);
        g.clip(mask);
        g.setPaint(new GradientPaint(0, 0, BG_TOP, size, size, BG_BOTTOM));
        g.fillRect(0, 0, size, size);

        // Exactly four simple square app tiles arranged as a home-screen grid.
        rounded(g, 25*s, 25*s, 24*s, 24*s, 0, TILE_LIGHT);
        rounded(g, 59*s, 25*s, 24*s, 24*s, 0, TILE_DARK);
        rounded(g, 25*s, 59*s, 24*s, 24*s, 0, TILE_DARK);
        rounded(g, 59*s, 59*s, 24*s, 24*s, 0, TILE_LIGHT);

        g.dispose();
        ImageIO.write(image, "png", output);
    }

    public static void main(String[] args) throws Exception {
        File res = new File(args[0]);
        int[] sizes = {48, 72, 96, 144, 192};
        String[] folders = {"mipmap-mdpi", "mipmap-hdpi", "mipmap-xhdpi", "mipmap-xxhdpi", "mipmap-xxxhdpi"};
        for (int i = 0; i < sizes.length; i++) {
            File folder = new File(res, folders[i]);
            draw(sizes[i], new File(folder, "ic_launcher.png"), false);
            draw(sizes[i], new File(folder, "ic_launcher_round.png"), true);
        }
    }
}