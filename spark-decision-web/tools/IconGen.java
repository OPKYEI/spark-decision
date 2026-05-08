import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

/**
 * Generates the Spark Decision PWA app icon at the sizes Safari + Chrome + Android home screen
 * actually consume. Run from the project root:
 *
 *   javac tools/IconGen.java && java -cp tools IconGen
 *
 * Outputs:
 *   public/icons/icon-180.png   (apple-touch-icon, iOS Add to Home Screen)
 *   public/icons/icon-192.png   (manifest standard)
 *   public/icons/icon-512.png   (manifest large + maskable)
 *
 * Design mirrors the Android adaptive icon: ascending bars + mint check on charcoal.
 */
public class IconGen {

    private static final int[] SIZES = {180, 192, 512};

    private static final Color BG    = new Color(0x0B, 0x0F, 0x19);
    private static final Color BAR   = new Color(0xE8, 0xEC, 0xF2);
    private static final Color CHECK = new Color(0x7C, 0xD9, 0xA1);

    public static void main(String[] args) throws Exception {
        File outDir = new File("public/icons");
        if (!outDir.exists() && !outDir.mkdirs()) {
            throw new RuntimeException("Could not create " + outDir.getAbsolutePath());
        }

        for (int s : SIZES) {
            BufferedImage img = render(s);
            File f = new File(outDir, "icon-" + s + ".png");
            ImageIO.write(img, "PNG", f);
            System.out.println("Wrote " + f.getAbsolutePath());
        }
    }

    private static BufferedImage render(int size) {
        BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);

            // Square background — iOS applies its own squircle mask on Add to Home Screen,
            // and Android Chrome will mask too on devices that support maskable icons.
            g.setColor(BG);
            g.fillRect(0, 0, size, size);

            // Source coordinates use the same 108-unit space as the Android adaptive icon, so
            // the silhouette stays identical across platforms. Scale to the target size.
            double sc = size / 108.0;

            g.setColor(BAR);
            g.fillRect((int) (32 * sc), (int) (60 * sc), (int) (12 * sc), (int) (18 * sc));
            g.fillRect((int) (48 * sc), (int) (50 * sc), (int) (12 * sc), (int) (28 * sc));
            g.fillRect((int) (64 * sc), (int) (40 * sc), (int) (12 * sc), (int) (38 * sc));

            g.setColor(CHECK);
            g.setStroke(new BasicStroke((float) (10 * sc), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            int[] xs = { (int) (24 * sc), (int) (40 * sc), (int) (80 * sc) };
            int[] ys = { (int) (52 * sc), (int) (68 * sc), (int) (26 * sc) };
            g.drawPolyline(xs, ys, 3);
        } finally {
            g.dispose();
        }
        return img;
    }
}
