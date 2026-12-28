import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;

public class ScaleIcon {
  private static BufferedImage downscaleProgressive(BufferedImage src, int targetSize) {
    BufferedImage cur = src;
    int curW = cur.getWidth();
    int curH = cur.getHeight();
    while (curW / 2 >= targetSize && curH / 2 >= targetSize) {
      int nextW = Math.max(targetSize, curW / 2);
      int nextH = Math.max(targetSize, curH / 2);
      BufferedImage tmp = new BufferedImage(nextW, nextH, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = tmp.createGraphics();
      g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
      g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
      g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
      g.drawImage(cur, 0, 0, nextW, nextH, null);
      g.dispose();
      cur = tmp;
      curW = nextW;
      curH = nextH;
    }
    if (curW == targetSize && curH == targetSize) {
      return cur;
    }
    BufferedImage out = new BufferedImage(targetSize, targetSize, BufferedImage.TYPE_INT_ARGB);
    Graphics2D g = out.createGraphics();
    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
    g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    g.drawImage(cur, 0, 0, targetSize, targetSize, null);
    g.dispose();
    return out;
  }

  private static BufferedImage buildLegacyMaster(BufferedImage src) {
    BufferedImage crop = new BufferedImage(1536, 1536, BufferedImage.TYPE_INT_ARGB);
    Graphics2D g = crop.createGraphics();
    g.drawImage(src.getSubimage(256, 256, 1536, 1536), 0, 0, null);
    g.dispose();
    for (int y = 0; y < 1536; y++) {
      for (int x = 0; x < 1536; x++) {
        int argb = crop.getRGB(x, y);
        int alpha = (argb >>> 24) & 0xFF;
        if (alpha < 24) {
          crop.setRGB(x, y, 0x00000000);
        }
      }
    }
    return crop;
  }

  private static BufferedImage buildAdaptiveFgMaster(BufferedImage src) {
    final int size = 2250;
    final double cx = 1125.0;
    final double cy = 1125.0;
    final double rInner = 650.0;
    final double rOuter = 715.0;
    BufferedImage master = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
    Graphics2D g = master.createGraphics();
    g.drawImage(src, 101, 101, null);
    g.dispose();

    for (int y = 0; y < size; y++) {
      double dy = y - cy;
      for (int x = 0; x < size; x++) {
        double dx = x - cx;
        double r = Math.hypot(dx, dy);
        if (r >= rOuter) {
          master.setRGB(x, y, 0x00000000);
        } else if (r > rInner) {
          int argb = master.getRGB(x, y);
          int origAlpha = (argb >>> 24) & 0xFF;
          double t = (rOuter - r) / (rOuter - rInner);
          double smooth = t * t * (3.0 - 2.0 * t);
          int featheredAlpha = (int) Math.round(origAlpha * smooth);
          master.setRGB(x, y, (featheredAlpha << 24) | (argb & 0x00FFFFFF));
        }
      }
    }
    return master;
  }

  public static void main(String[] a) throws Exception {
    if (a.length < 2) {
      System.err.println("Usage: java ScaleIcon <icon.png> <resDir> [docsIconOut]");
      System.exit(1);
    }
    BufferedImage src = ImageIO.read(new File(a[0]));
    String resDir = a[1];
    String[] dirs = {"mipmap-mdpi", "mipmap-hdpi", "mipmap-xhdpi", "mipmap-xxhdpi", "mipmap-xxxhdpi"};
    int[] legacySizes = {48, 72, 96, 144, 192};
    int[] fgSizes = {108, 162, 216, 324, 432};

    BufferedImage legacyMaster = buildLegacyMaster(src);
    BufferedImage fgMaster = buildAdaptiveFgMaster(src);

    for (int i = 0; i < dirs.length; i++) {
      File d = new File(resDir, dirs[i]);
      d.mkdirs();

      BufferedImage leg = downscaleProgressive(legacyMaster, legacySizes[i]);
      File legOut = new File(d, "ic_launcher.png");
      ImageIO.write(leg, "png", legOut);
      System.out.println(legOut + " " + legacySizes[i] + "x" + legacySizes[i]);

      BufferedImage fg = downscaleProgressive(fgMaster, fgSizes[i]);
      File fgOut = new File(d, "ic_launcher_fg.png");
      ImageIO.write(fg, "png", fgOut);
      System.out.println(fgOut + " " + fgSizes[i] + "x" + fgSizes[i]);
    }

    if (a.length >= 3) {
      File docsOut = new File(a[2]);
      if (docsOut.getParentFile() != null) docsOut.getParentFile().mkdirs();
      BufferedImage docsImg = downscaleProgressive(legacyMaster, 512);
      ImageIO.write(docsImg, "png", docsOut);
      System.out.println(docsOut + " 512x512 (" + docsOut.length() + " B)");
    }
  }
}
