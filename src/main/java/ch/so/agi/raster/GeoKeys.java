package ch.so.agi.raster;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;

/** The original GeoTIFF keys, independent of the optional CRS catalogue. */
public final class GeoKeys {
    /** No GeoTIFF keys or parameters. */
    public static final GeoKeys EMPTY = new GeoKeys();
    static final int DIRECTORY = 34735;
    static final int DOUBLES = 34736;
    static final int ASCII = 34737;
    static final int MODEL = 1024;
    static final int RASTER = 1025;
    static final int GEODETIC = 2048;
    static final int PROJECTED = 3072;
    static final int VERTICAL = 4096;

    /** Storage type of a GeoKey parameter. */
    public enum Type {
        /** Unsigned 16-bit integers. */
        SHORT,
        /** Double precision values. */
        DOUBLE,
        /** ASCII text delimited by a pipe. */
        ASCII
    }

    /**
     * Location and shape of a parameter in the GeoKey directory.
     * @param type parameter representation
     * @param count number of elements, including the delimiter for text
     * @param offset zero-based element offset, or the unsigned value for an inline entry
     * @param inline whether the value is held in the directory entry itself
     */
    public record Entry(Type type, int count, int offset, boolean inline) {}

    private final short[] directory;
    private final double[] doubles;
    private final String ascii;
    private final Map<Integer, Entry> entries;

    private GeoKeys() {
        directory = new short[0];
        doubles = new double[0];
        ascii = "";
        entries = Map.of();
    }

    /**
     * Creates PixelIsArea keys for a projected horizontal CRS and optional height CRS.
     * The caller supplies the CRS kinds. Only the GeoTIFF EPSG range is checked.
     * @param horizontal projected EPSG code
     * @param vertical optional vertical EPSG code
     * @return keys for a north-up area grid
     * @throws IllegalArgumentException for codes outside 1024 to 32766
     * @throws IOException if the GeoTIFF directory cannot be decoded
     */
    public static GeoKeys projected(int horizontal, OptionalInt vertical) throws IOException {
        if (!isEpsg(horizontal) || (vertical.isPresent() && !isEpsg(vertical.getAsInt()))) {
            throw new IllegalArgumentException("EPSG code outside the GeoTIFF range");
        }
        short[] keys = {1, 1, 1, 4,
                MODEL, 0, 1, 1,
                RASTER, 0, 1, 1,
                PROJECTED, 0, 1, (short) horizontal,
                VERTICAL, 0, 1, (short) vertical.orElse(0)};
        if (vertical.isEmpty()) {
            keys = java.util.Arrays.copyOf(keys, keys.length - 4);
            keys[3]--;
        }
        return new GeoKeys(keys, new double[0], "");
    }

    /**
     * Constructs and validates GeoTIFF parameters, copying both arrays.
     * @param directory raw unsigned GeoKeyDirectoryTag words
     * @param doubles GeoDoubleParamsTag values
     * @param ascii GeoAsciiParamsTag without its terminating NUL
     * @return immutable keys
     * @throws IOException for malformed entries or invalid parameter references
     */
    public static GeoKeys of(short[] directory, double[] doubles, String ascii) throws IOException {
        if ((directory.length == 0 && (doubles.length != 0 || !ascii.isEmpty()))
                || !ascii.chars().allMatch(value -> value > 0 && value < 128)) {
            throw new IOException("Invalid GeoTIFF parameter tags");
        }
        return new GeoKeys(directory.clone(), doubles.clone(), ascii);
    }

    short[] sortedDirectoryValues() {
        short[] sorted = directory.clone();
        int position = 4;
        for (int key : entries.keySet().stream().sorted().toList()) {
            Entry entry = entries.get(key);
            int location = switch (entry.type) {
                case SHORT -> entry.inline ? 0 : DIRECTORY;
                case DOUBLE -> DOUBLES;
                case ASCII -> ASCII;
            };
            sorted[position++] = (short) key;
            sorted[position++] = (short) location;
            sorted[position++] = (short) entry.count;
            sorted[position++] = (short) entry.offset;
        }
        return sorted;
    }

    double[] parameterValues() {
        return doubles.clone();
    }

    String asciiValues() {
        return ascii;
    }

    GeoKeys(short[] directory, double[] doubles, String ascii) throws IOException {
        this.directory = directory;
        this.doubles = doubles;
        this.ascii = ascii;
        if (directory.length == 0) {
            entries = Map.of();
            return;
        }
        if (directory.length < 4 || directory[0] != 1 || directory[1] != 1
                || Short.toUnsignedInt(directory[2]) > 1) {
            throw new IOException("Invalid GeoTIFF GeoKey directory header");
        }
        int end = 4 + Short.toUnsignedInt(directory[3]) * 4;
        if (end > directory.length) {
            throw new IOException("Truncated GeoTIFF GeoKey entries");
        }
        var keys = new HashMap<Integer, Entry>();
        for (int pos = 4; pos < end; pos += 4) {
            int key = Short.toUnsignedInt(directory[pos]);
            int location = Short.toUnsignedInt(directory[pos + 1]);
            int count = Short.toUnsignedInt(directory[pos + 2]);
            int offset = Short.toUnsignedInt(directory[pos + 3]);
            if (key == 0 || count == 0 || keys.containsKey(key)) {
                throw new IOException("Invalid or duplicate GeoTIFF key " + key);
            }
            Entry entry = switch (location) {
                case 0 -> {
                    if (count != 1) throw new IOException("Invalid inline GeoTIFF key " + key);
                    yield new Entry(Type.SHORT, 1, offset, true);
                }
                case DIRECTORY -> {
                    checkReference(offset, count, end, directory.length, key);
                    yield new Entry(Type.SHORT, count, offset, false);
                }
                case DOUBLES -> {
                    checkReference(offset, count, 0, doubles.length, key);
                    yield new Entry(Type.DOUBLE, count, offset, false);
                }
                case ASCII -> {
                    checkReference(offset, count, 0, ascii.length(), key);
                    if (ascii.charAt(offset + count - 1) != '|') {
                        throw new IOException("Unterminated GeoTIFF ASCII key " + key);
                    }
                    yield new Entry(Type.ASCII, count, offset, false);
                }
                default -> throw new IOException("Unknown GeoTIFF parameter tag " + location + " for key " + key);
            };
            validateType(key, entry);
            keys.put(key, entry);
        }
        entries = Map.copyOf(keys);
        int model = shortValue(MODEL).orElse(0);
        if (model != 0 && model != 1 && model != 2 && model != 32767) {
            throw new IOException("Unsupported GeoTIFF model type: " + model);
        }
        if (model == 2 && shortValue(PROJECTED).orElse(0) != 0) {
            throw new IOException("Conflicting geographic model and projected GeoTIFF CRS");
        }
    }

    private static void validateType(int key, Entry entry) throws IOException {
        Type type = switch (key) {
            case MODEL, RASTER, GEODETIC, 2050, 2051, 2052, 2054, 2056, 2060,
                    PROJECTED, 3074, 3075, 3076, VERTICAL, 4098, 4099 -> Type.SHORT;
            case 1026, 2049, 3073, 4097 -> Type.ASCII;
            case 2053, 2055, 2057, 2058, 2059, 2061, 2062,
                    3077, 3078, 3079, 3080, 3081, 3082, 3083, 3084, 3085, 3086, 3087, 3088,
                    3089, 3090, 3091, 3092, 3093, 3094, 3095, 3096 -> Type.DOUBLE;
            default -> null;
        };
        boolean countValid = key == 2062 ? entry.count == 3 || entry.count == 7
                : type == Type.ASCII || entry.count == 1;
        if (type != null && (entry.type != type || !countValid)) {
            throw new IOException("Invalid type or parameter count for GeoTIFF key " + key);
        }
    }

    private static void checkReference(int offset, int count, int min, int length, int key) throws IOException {
        if (offset < min || offset + count > length) {
            throw new IOException("Invalid GeoTIFF parameter reference for key " + key);
        }
    }

    /** {@return GeoTIFF minor revision, zero if the directory is absent} */
    public int minorRevision() {
        return directory.length == 0 ? 0 : directory[2];
    }

    /** {@return immutable directory indexed by GeoKey ID} */
    public Map<Integer, Entry> entries() {
        return entries;
    }

    /**
     * {@return single unsigned value, empty for missing keys or other types or counts}
     * @param key GeoKey ID
     */
    public OptionalInt shortValue(int key) {
        Entry entry = entries.get(key);
        if (entry == null || entry.type != Type.SHORT || entry.count != 1) return OptionalInt.empty();
        return OptionalInt.of(entry.inline ? entry.offset : Short.toUnsignedInt(directory[entry.offset]));
    }

    /**
     * {@return a new array of unsigned values}
     * @param key GeoKey ID
     * @throws IllegalArgumentException if the key is absent or has another type
     */
    public int[] shorts(int key) {
        Entry entry = requireEntry(key, Type.SHORT);
        if (entry.inline) return new int[]{entry.offset};
        int[] result = new int[entry.count];
        for (int i = 0; i < result.length; i++) {
            result[i] = Short.toUnsignedInt(directory[entry.offset + i]);
        }
        return result;
    }

    /**
     * {@return a new array of double values}
     * @param key GeoKey ID
     * @throws IllegalArgumentException if the key is absent or has another type
     */
    public double[] doubles(int key) {
        Entry entry = requireEntry(key, Type.DOUBLE);
        return java.util.Arrays.copyOfRange(doubles, entry.offset, entry.offset + entry.count);
    }

    /**
     * {@return text without the final pipe, empty for missing or non-text keys}
     * @param key GeoKey ID
     */
    public Optional<String> text(int key) {
        Entry entry = entries.get(key);
        return entry == null || entry.type != Type.ASCII ? Optional.empty()
                : Optional.of(ascii.substring(entry.offset, entry.offset + entry.count - 1));
    }

    private Entry requireEntry(int key, Type type) {
        Entry entry = entries.get(key);
        if (entry == null || entry.type != type) {
            throw new IllegalArgumentException("GeoTIFF key " + key + " is absent or has another type");
        }
        return entry;
    }

    /** {@return declared projected or geographic EPSG code, if present and in range} */
    public OptionalInt horizontalEpsg() {
        return switch (shortValue(MODEL).orElse(0)) {
            case 0, 1 -> epsg(PROJECTED);
            case 2 -> epsg(GEODETIC);
            default -> OptionalInt.empty();
        };
    }

    /** {@return explicit geodetic EPSG code of a projected model, if present and in range} */
    public OptionalInt baseEpsg() {
        return shortValue(MODEL).orElse(0) == 1 ? epsg(GEODETIC) : OptionalInt.empty();
    }

    /** {@return declared vertical EPSG code, if present and in range} */
    public OptionalInt verticalEpsg() {
        return epsg(VERTICAL);
    }

    private OptionalInt epsg(int key) {
        int code = shortValue(key).orElse(0);
        return isEpsg(code) ? OptionalInt.of(code) : OptionalInt.empty();
    }

    private static boolean isEpsg(int code) {
        return code >= 1024 && code <= 32766;
    }
}
