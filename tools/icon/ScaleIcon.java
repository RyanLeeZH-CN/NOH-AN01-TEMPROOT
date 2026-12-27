import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;

public class ScaleIcon {
  public static void main(String[] a) throws Exception {
    BufferedImage src = ImageIO.read(new File(a[0]));
    String resDir = a[1];
    String[] dirs = {"mipmap-mdpi","mipmap-hdpi","mipmap-xhdpi","mipmap-xxhdpi","mipmap-xxxhdpi"};
    int[] sizes = {48, 72, 96, 144, 192};
    for (int i = 0; i < sizes.length; i++) {
      int s = sizes[i];
      BufferedImage out = new BufferedImage(s, s, BufferedImage.TYPE_INT_ARGB);
      Graphics2D g = out.createGraphics();
      g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
      g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
      g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
      g.drawImage(src, 0, 0, s, s, null);
      g.dispose();
      File d = new File(resDir, dirs[i]);
      d.mkdirs();
      ImageIO.write(out, "png", new File(d, "ic_launcher.png"));
      System.out.println(d + "/ic_launcher.png " + s + "x" + s);
    }
  }
}
