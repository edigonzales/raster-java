// Adapted from terrain-java 595a79c, examples/DocImages.java.
// Copyright (c) 2026 Stefan Ziegler. MIT licence, see LICENSE.
import ch.so.agi.raster.RasterReader;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import javax.imageio.ImageIO;

/** Handbook figures only. Run with ./gradlew docImages. */
public final class DocImages {
    private static final Path IMAGES = Path.of("docs/images");
    private static final Color INK = new Color(0x142d43);
    private static final Color NODATA = new Color(0xbac2c8);
    private static final int[] COLORS = {0x133557, 0x135878, 0x158385, 0x59ac89, 0xb7d68b, 0xffe792};
    private static final int WIDTH = 580, HEIGHT = 484, TOP = 70;
    private static final Set<String> generated = new HashSet<>();

    private static final int[] SIGNED = {0x135878, 0x54a7bc, 0xf5f3e9, 0xe49253, 0x892d40};

    public static void main(String[] args) throws IOException {
        Path dir = Files.createTempDirectory(Path.of("build"), "doc-images-");
        try {
            HeightRaster.run(dir);
            Windows.run(dir);
            Coordinates.run();
            Export.run(dir);
            Join.run(dir);
            LocalRaster.run(dir);
            var height = new Panel("heights", "Elevation (m)", 600, 750);
            var terrain = new Panel("solothurn", "Elevation (m)", 439, 455);
            figure(dir, "writing/create", false, height, new Panel("heights", "Count", 0, 4, 1));
            figure(dir, "reading/windows", false, height, new Panel("heights", "First overview (m)", 600, 750, -1));
            figure(dir, "georeferencing/location", true, terrain, new Panel("low", "Below 450 m", 0, 1));
            figure(dir, "writing/mask", false, new Panel("validity", "Validity", 0, 1),
                    new Panel("masked", "Masked height (m)", 600, 750));
            figure(dir, "writing/compression", false,
                    new Panel("size", "Size · " + Files.size(dir.resolve("size.tif")) + " bytes", 600, 750),
                    new Panel("fast", "Fast · " + Files.size(dir.resolve("fast.tif")) + " bytes", 600, 750));
            figure(dir, "writing/photo", false, new Panel("rgb", "Original red", 0, 220),
                    new Panel("photo", "JPEG red", 0, 220));
            figure(dir, "operations/clip", false, height, new Panel("clip", "Inside window (m)", 600, 750));
            figure(dir, "operations/align", false, new Panel("nearest", "Nearest (m)", 600, 750),
                    new Panel("bilinear", "Bilinear (m)", 600, 750));
            figure(dir, "operations/max", false, new Panel("clip", "1 m cells (m)", 600, 750),
                    new Panel("maxima", "2 m maximum (m)", 600, 750));
            figure(dir, "operations/join", false, new Panel("joined", "Merged tiles (m)", 600, 750),
                    new Panel("seam", "Virtual window (m)", 600, 750));
            figure(dir, "operations/fill", true, new Panel("gaps", "Keep ≥ 450 m", 439, 455),
                    new Panel("filled", "Fill within 4 pixels (m)", 439, 455));
            figure(dir, "operations/change", true, terrain, new Panel("change", "Filled − original (m)", -2, 2));
            figure(dir, "operations/extremes", true, new Panel("focalMin", "Minimum (m)", 439, 455),
                    new Panel("focalMax", "Maximum (m)", 439, 455));
            figure(dir, "operations/spread", true, new Panel("focalRange", "Range (m)", 0, 4),
                    new Panel("focalStdDev", "Standard deviation (m)", 0, 4));
            figure(dir, "operations/total", true, new Panel("focalSum", "Sum (m)", 0, 37000),
                    new Panel("focalCount", "Valid cells", 0, 84));
            figure(dir, "operations/centre", true, new Panel("focalMean", "Mean (m)", 439, 455),
                    new Panel("focalMedian", "Median (m)", 439, 455));
            figure(dir, "operations/morphology", true, new Panel("erode", "Erosion (m)", 439, 455),
                    new Panel("dilate", "Dilation (m)", 439, 455));
            figure(dir, "operations/smooth", true, new Panel("smooth", "Gaussian (m)", 439, 455),
                    new Panel("dx", "Eastward change (m/pixel)", -1, 1));
        } finally {
            try (var paths = Files.walk(dir)) {
                for (Path path : paths.sorted(java.util.Comparator.reverseOrder()).toList()) Files.delete(path);
            }
        }
        var expected = new HashSet<String>();
        var image = Pattern.compile("image::?([^\\[]+)\\[");
        try (var files = Files.walk(Path.of("docs"))) {
            for (Path file : files.filter(p -> p.toString().endsWith(".adoc")).toList()) {
                var match = image.matcher(Files.readString(file));
                while (match.find()) expected.add(match.group(1));
            }
        }
        if (!generated.equals(expected)) {
            throw new IOException("Handbook references " + expected + " but generated " + generated);
        }
    }

    private record Panel(String file, String title, double min, double max, int band) {
        Panel(String file, String title, double min, double max) {
            this(file, title, min, max, 0);
        }
    }

    private static void figure(Path dir, String name, boolean swisstopo, Panel left, Panel right) throws IOException {
        var image = new BufferedImage(1256, 684, BufferedImage.TYPE_INT_RGB);
        var g = image.createGraphics();
        try {
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, image.getWidth(), image.getHeight());
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            panel(dir, g, 32, left);
            panel(dir, g, 644, right);
            if (swisstopo) label(g, "©swisstopo", 1120, 673, 18, false);
        } finally {
            g.dispose();
        }
        String relative = name + ".png";
        Path file = IMAGES.resolve(relative);
        Files.createDirectories(file.getParent());
        if (!generated.add(relative) || !ImageIO.write(image, "png", file.toFile())) {
            throw new IOException("Could not generate " + file);
        }
        System.out.println(file);
    }

    private static void panel(Path dir, Graphics2D g, int left, Panel panel) throws IOException {
        Path file = panel.file.equals("solothurn") ? Path.of("examples/fixtures/solothurn.tif")
                : dir.resolve(panel.file + ".tif");
        label(g, panel.title, left, 45, 32, true);
        double range = panel.max - panel.min;
        int[] palette = panel.min < 0 ? SIGNED : COLORS;
        try (var reader = RasterReader.open(file)) {
            boolean overview = panel.band == -1;
            var data = overview ? reader.overviewMetadata(0) : reader.metadata();
            int w = data.width(), h = data.height();
            var values = overview ? reader.readOverviewBand(0, 0, 0, 0, w, h)
                    : reader.readBand(panel.band, 0, 0, w, h);
            byte[] mask = overview ? reader.readOverviewMask(0, 0, 0, w, h) : reader.readMask(0, 0, w, h);
            int scale = Math.min(WIDTH / w, HEIGHT / h);
            int x = left + (WIDTH - w * scale) / 2, y = TOP + (HEIGHT - h * scale) / 2;
            for (int i = 0; i < values.size(); i++) {
                double value = values.value(i);
                g.setColor(mask[i] == 0 || !data.isValidSample(value) ? NODATA
                        : color((value - panel.min) / range, palette));
                g.fillRect(x + scale * (i % w), y + scale * (i / w), scale, scale);
            }
            if (panel.file.equals("solothurn")) {
                mark(g, x + 145 * scale, y + 121 * scale,
                        String.format(Locale.ROOT, "%.2f m", values.value(121 * w + 145)));
            }
        }
        for (int i = 0; i < WIDTH; i++) {
            g.setColor(color((double) i / (WIDTH - 1), palette));
            g.fillRect(left + i, 580, 1, 24);
        }
        for (int i = 0; i <= 4; i++) {
            double value = panel.min + i * range / 4;
            String tick = value == (int) value ? Integer.toString((int) value) : Double.toString(value);
            g.setFont(new Font("SansSerif", Font.PLAIN, 24));
            int width = g.getFontMetrics().stringWidth(tick);
            int x = Math.clamp(i * WIDTH / 4 - width / 2, 0, WIDTH - width);
            label(g, tick, left + x, 639, 24, false);
        }
    }

    private static Color color(double t, int[] palette) {
        double h = Math.clamp(t, 0, 1) * (palette.length - 1);
        int i = Math.min(palette.length - 2, (int) h);
        var a = new Color(palette[i]);
        var b = new Color(palette[i + 1]);
        return new Color((int) (a.getRed() * (1 - h + i) + b.getRed() * (h - i)),
                (int) (a.getGreen() * (1 - h + i) + b.getGreen() * (h - i)),
                (int) (a.getBlue() * (1 - h + i) + b.getBlue() * (h - i)));
    }

    private static void mark(Graphics2D g, int x, int y, String text) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        int tx = x + 45;
        int ty = y + 77;
        int start = tx - 7;
        g.setColor(Color.WHITE);
        g.fillOval(x - 9, y - 9, 18, 18);
        g.setStroke(new BasicStroke(4));
        g.drawLine(x, y, tx, ty);
        g.setColor(INK);
        g.fillOval(x - 6, y - 6, 12, 12);
        g.setStroke(new BasicStroke(2));
        g.drawLine(x, y, tx, ty);
        g.setColor(Color.WHITE);
        g.fillRoundRect(start, ty - 22, 143, 43, 9, 9);
        label(g, text, start + 10, ty + 8, 23, true);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
    }

    private static void label(Graphics2D g, String text, int x, int y, int size, boolean bold) {
        g.setFont(new Font("SansSerif", bold ? Font.BOLD : Font.PLAIN, size));
        g.setColor(INK);
        g.drawString(text, x, y);
    }
}
