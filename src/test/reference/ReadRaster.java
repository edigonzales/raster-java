import ch.so.agi.raster.RasterReader;
import java.io.DataOutputStream;
import java.nio.file.Path;

/** Standalone consumer of the distributable JAR, run with Java 21. */
class ReadRaster {
    public static void main(String[] args) throws Exception {
        if (Runtime.version().feature() != 21) {
            throw new IllegalStateException("Java 21 required, got " + Runtime.version());
        }
        try (var reader = RasterReader.open(Path.of(args[0]));
                var output = new DataOutputStream(System.out)) {
            float[] samples = reader.readFloat(Integer.parseInt(args[1]), Integer.parseInt(args[2]),
                    Integer.parseInt(args[3]), Integer.parseInt(args[4]));
            for (float sample : samples) {
                output.writeInt(Float.floatToRawIntBits(sample));
            }
        }
    }
}
