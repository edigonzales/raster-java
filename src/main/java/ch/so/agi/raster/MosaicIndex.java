package ch.so.agi.raster;

import ch.so.agi.crs.GeoKeys;
import ch.so.agi.raster.RasterGrid.Window;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.zip.CRC32;
import java.util.zip.CheckedInputStream;
import java.util.zip.CheckedOutputStream;
import java.util.stream.IntStream;

/** Sort-tile-recursive packing. Persist only the leaf permutation, derive parent bounds on open. */
final class MosaicIndex {
    private static final int FANOUT = 16;
    private static final long MAGIC = 0x5249445800000002L;
    private final int[] order;
    private final List<Window> windows;
    private final List<int[]> levels = new ArrayList<>();

    MosaicIndex(List<Window> windows, int[] permutation) {
        this.windows = windows;
        int n = windows.size();
        if (permutation == null) {
            Integer[] ids = IntStream.range(0, n).boxed().toArray(Integer[]::new);
            Arrays.sort(ids, Comparator.comparingInt(i -> windows.get(i).column()));
            int slice = FANOUT * (int) Math.ceil(Math.sqrt((double) n / FANOUT));
            for (int i = 0; i < n; i += slice) {
                Arrays.sort(ids, i, Math.min(n, i + slice), Comparator.comparingInt(j -> windows.get(j).row()));
            }
            permutation = Arrays.stream(ids).mapToInt(Integer::intValue).toArray();
        }
        order = permutation;
        int[] children = null;
        while (n > 1) {
            int[] boxes = new int[Math.ceilDiv(n, FANOUT) * 4];
            for (int i = 0; i < n; i++) {
                int p = i / FANOUT * 4;
                Window w = children == null ? windows.get(order[i]) : null;
                int left = w == null ? children[4*i] : w.column();
                int top = w == null ? children[4*i+1] : w.row();
                boxes[p] = i % FANOUT == 0 ? left : Math.min(left, boxes[p]);
                boxes[p+1] = i % FANOUT == 0 ? top : Math.min(top, boxes[p+1]);
                boxes[p+2] = Math.max(boxes[p+2], w == null ? children[4*i+2] : w.right());
                boxes[p+3] = Math.max(boxes[p+3], w == null ? children[4*i+3] : w.bottom());
            }
            levels.add(boxes);
            children = boxes;
            n = boxes.length / 4;
        }
    }

    int[] query(Window tile) {
        var hits = IntStream.builder();
        query(tile, levels.size(), 0, hits);
        return hits.build().sorted().toArray();
    }

    private void query(Window tile, int level, int node, IntStream.Builder hits) {
        if (level == 0) {
            var w = windows.get(order[node]);
            if (w.column() < tile.right() && w.right() > tile.column()
                    && w.row() < tile.bottom() && w.bottom() > tile.row()) hits.add(order[node]);
            return;
        }
        int[] bounds = levels.get(level - 1);
        int p = node * 4;
        if (bounds[p] >= tile.right() || bounds[p+2] <= tile.column()
                || bounds[p+1] >= tile.bottom() || bounds[p+3] <= tile.row()) return;
        int n = level == 1 ? order.length : levels.get(level - 2).length / 4;
        for (int i = node * FANOUT; i < Math.min(n, (node + 1) * FANOUT); i++) query(tile, level - 1, i, hits);
    }

    static void write(RasterMosaic mosaic, Path target, boolean replace) throws IOException {
        Path base = target.getParent().toRealPath();
        Path temp = Files.createTempFile(target.getParent(), ".raster-", ".tmp");
        try {
            var crc = new CRC32();
            try (var out = new DataOutputStream(new CheckedOutputStream(
                    new BufferedOutputStream(Files.newOutputStream(temp)), crc))) {
                out.writeLong(MAGIC);
                writeMetadata(out, mosaic.metadata());
                out.writeBoolean(mosaic.hasMask());
                out.writeInt(mosaic.files.size());
                for (int i = 0; i < mosaic.files.size(); i++) {
                    RasterWriter.checkInterrupted();
                    var entry = mosaic.files.get(i);
                    entry.verify();
                    var path = base.relativize(entry.file().path().toRealPath());
                    out.writeUTF(path.toString());
                    out.writeLong(entry.size());
                    out.writeLong(entry.modified());
                    var w = mosaic.windows.get(i);
                    out.writeInt(w.column());
                    out.writeInt(w.row());
                    out.writeInt(w.width());
                    out.writeInt(w.height());
                    out.writeInt(mosaic.tree.order[i]);
                }
                out.writeLong(crc.getValue());
            }
            for (var input : mosaic.inputs()) RasterWriter.checkAlias(target, input);
            RasterWriter.checkInterrupted();
            if (replace) Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            else Files.createLink(target, temp);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    static RasterMosaic open(Path index) throws IOException {
        index = index.toRealPath();
        var attrs = Files.readAttributes(index, BasicFileAttributes.class);
        if (!attrs.isRegularFile()) throw new IOException("Not a regular raster index: " + index);
        var crc = new CRC32();
        try (var in = new DataInputStream(new CheckedInputStream(
                new BufferedInputStream(Files.newInputStream(index)), crc))) {
            if (in.readLong() != MAGIC) throw new IOException("Unknown raster index version");
            var metadata = readMetadata(in);
            boolean masked = in.readBoolean();
            int n = in.readInt();
            if (n <= 0 || n > attrs.size() / 39) throw new IOException("Invalid mosaic source count");
            var files = new ArrayList<RasterMosaic.Entry>();
            var windows = new ArrayList<Window>();
            int[] order = new int[n];
            var seen = new BitSet();
            for (int i = 0; i < n; i++) {
                RasterWriter.checkInterrupted();
                var path = Path.of(in.readUTF());
                long size = in.readLong(), modified = in.readLong();
                if (path.isAbsolute() || path.toString().isEmpty() || size <= 0) throw new IOException("Invalid entry");
                var file = new LocalTiffSource.Identity(index.resolveSibling(path), null);
                files.add(new RasterMosaic.Entry(file, size, modified));
                var w = new Window(in.readInt(), in.readInt(), in.readInt(), in.readInt());
                w.checkInside(metadata.width(), metadata.height());
                windows.add(w);
                int id = in.readInt();
                if (id < 0 || id >= n || seen.get(id)) throw new IOException("Invalid mosaic tree");
                seen.set(id);
                order[i] = id;
            }
            if (crc.getValue() != in.readLong() || in.read() != -1) throw new IOException("Damaged raster index");
            return new RasterMosaic(files, windows, metadata, new LocalTiffSource.Identity(index, attrs.fileKey()), order, masked);
        } catch (IllegalArgumentException | java.io.EOFException e) {
            throw new IOException("Invalid raster index: " + index, e);
        }
    }

    private static void writeMetadata(DataOutputStream out, RasterMetadata m) throws IOException {
        out.writeInt(m.width());
        out.writeInt(m.height());
        out.writeUTF(m.sampleType().name());
        out.writeInt(m.photometricInterpretation());
        out.writeUTF(m.alpha().name());
        out.writeUTF(m.rasterType().name());
        var g = m.geoReference().orElseThrow();
        for (double v : new double[]{g.west(), g.north(), g.east(), g.south(),
                g.stepX(), g.stepY(), g.scaleZ(), g.offsetZ()}) out.writeDouble(v);
        var keys = m.geoKeys();
        short[] dir = keys.sortedDirectoryValues();
        out.writeInt(dir.length);
        for (short s : dir) out.writeShort(s);
        double[] doubles = keys.parameterValues();
        out.writeInt(doubles.length);
        for (double v : doubles) out.writeDouble(v);
        out.writeUTF(keys.asciiValues());
        number(out, m.noData());
        out.writeInt(m.bandCount());
        for (var band : m.bands()) {
            text(out, band.description());
            number(out, band.scale());
            number(out, band.offset());
            text(out, band.unit());
            text(out, band.colorInterpretation());
        }
    }

    private static RasterMetadata readMetadata(DataInputStream in) throws IOException {
        int w = in.readInt(), h = in.readInt();
        var type = SampleType.valueOf(in.readUTF());
        int photo = in.readInt();
        var alpha = RasterMetadata.Alpha.valueOf(in.readUTF());
        var convention = RasterMetadata.RasterType.valueOf(in.readUTF());
        var g = new RasterMetadata.GeoReference(in.readDouble(), in.readDouble(), in.readDouble(), in.readDouble(),
                in.readDouble(), in.readDouble(), in.readDouble(), in.readDouble());
        int count = in.readInt();
        if (count < 0 || count > in.available() / 2) throw new IOException("Invalid GeoKey count");
        short[] dir = new short[count];
        for (int i = 0; i < count; i++) dir[i] = in.readShort();
        count = in.readInt();
        if (count < 0 || count > in.available() / 8) throw new IOException("Invalid GeoKey parameters");
        double[] doubles = new double[count];
        for (int i = 0; i < count; i++) doubles[i] = in.readDouble();
        var keys = GeoKeys.of(dir, doubles, in.readUTF());
        var noData = number(in);
        int n = in.readInt();
        if (n < 1 || n > 65535) throw new IOException("Invalid band count");
        var bands = new ArrayList<RasterMetadata.BandMetadata>();
        for (int i = 0; i < n; i++) {
            bands.add(new RasterMetadata.BandMetadata(text(in), number(in), number(in), text(in), text(in)));
        }
        var m = new RasterMetadata(w, h, type, photo, alpha, keys, convention, Optional.of(g), noData, bands);
        RasterGrid.from(m);
        return m;
    }

    private static void number(DataOutputStream out, OptionalDouble value) throws IOException {
        out.writeBoolean(value.isPresent());
        if (value.isPresent()) out.writeDouble(value.getAsDouble());
    }

    private static OptionalDouble number(DataInputStream in) throws IOException {
        return in.readBoolean() ? OptionalDouble.of(in.readDouble()) : OptionalDouble.empty();
    }

    private static void text(DataOutputStream out, Optional<String> value) throws IOException {
        out.writeBoolean(value.isPresent());
        if (value.isPresent()) out.writeUTF(value.get());
    }

    private static Optional<String> text(DataInputStream in) throws IOException {
        return in.readBoolean() ? Optional.of(in.readUTF()) : Optional.empty();
    }
}
