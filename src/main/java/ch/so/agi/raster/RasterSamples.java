package ch.so.agi.raster;

import java.nio.ByteBuffer;

/**
 * Caller-owned raw samples in row-major, pixel-interleaved order. Use the
 * matching primitive-array accessor, or {@link #value(int)} for numeric access.
 * Unsigned arrays retain their bits in the same primitives as signed arrays.
 * Array accessors expose mutable storage. Coordinate concurrent mutations
 * externally and keep the values stable while another thread reads them.
 */
public final class RasterSamples {
    private final SampleType type;
    private final int size;
    private final Object array;
    // Optional explicit, shared per-pixel validity. Independent of the raw band values.
    byte[] mask;

    RasterSamples(RasterSamples values, byte[] mask) {
        type = values.type;
        size = values.size;
        array = values.array;
        this.mask = mask;
    }

    boolean validPixel(int pixel) {
        return mask == null || mask[pixel] != 0;
    }

    /**
     * Allocates zero-initialised storage.
     * @param type raw sample type
     * @param size total sample count across all pixels and bands
     * @throws IllegalArgumentException for a negative size
     */
    public RasterSamples(SampleType type, int size) {
        if (size < 0) throw new IllegalArgumentException("Negative sample count");
        this.type = type;
        this.size = size;
        array = switch (type) {
            case Int8, UInt8 -> new byte[size];
            case Int16, UInt16 -> new short[size];
            case Int32, UInt32 -> new int[size];
            case Float32 -> new float[size];
            case Float64 -> new double[size];
        };
    }

    /** {@return raw type of all samples in this buffer} */
    public SampleType type() {
        return type;
    }

    /** {@return number of individual samples across all bands} */
    public int size() {
        return size;
    }

    /**
     * {@return the mutable backing array for Int8 or UInt8}
     * @throws IllegalStateException for another sample type
     */
    public byte[] bytes() {
        if (array instanceof byte[] values) return values;
        throw wrongType();
    }

    /**
     * {@return the mutable backing array for Int16 or UInt16}
     * @throws IllegalStateException for another sample type
     */
    public short[] shorts() {
        if (array instanceof short[] values) return values;
        throw wrongType();
    }

    /**
     * {@return the mutable backing array for Int32 or UInt32}
     * @throws IllegalStateException for another sample type
     */
    public int[] ints() {
        if (array instanceof int[] values) return values;
        throw wrongType();
    }

    /**
     * {@return the mutable backing array for Float32}
     * @throws IllegalStateException for another sample type
     */
    public float[] floats() {
        if (array instanceof float[] values) return values;
        throw wrongType();
    }

    /**
     * {@return the mutable backing array for Float64}
     * @throws IllegalStateException for another sample type
     */
    public double[] doubles() {
        if (array instanceof double[] values) return values;
        throw wrongType();
    }

    /**
     * Every supported integer is represented exactly in a double.
     * @param index zero-based sample index, counting all bands
     * @return raw numeric value without applying scale, offset or NoData filtering
     * @throws IndexOutOfBoundsException if the index is outside the array
     */
    public double value(int index) {
        return switch (type) {
            case UInt8 -> Byte.toUnsignedInt(bytes()[index]);
            case Int8 -> bytes()[index];
            case UInt16 -> Short.toUnsignedInt(shorts()[index]);
            case Int16 -> shorts()[index];
            case UInt32 -> Integer.toUnsignedLong(ints()[index]);
            case Int32 -> ints()[index];
            case Float32 -> floats()[index];
            case Float64 -> doubles()[index];
        };
    }

    private IllegalStateException wrongType() {
        return new IllegalStateException("Array accessor does not match sample type " + type);
    }

    void copyFrom(ByteBuffer source, int byteIndex, int destination, int count) {
        source.position(byteIndex);
        switch (type) {
            case Int8, UInt8 -> source.get((byte[]) array, destination, count);
            case Int16, UInt16 -> source.asShortBuffer().get((short[]) array, destination, count);
            case Int32, UInt32 -> source.asIntBuffer().get((int[]) array, destination, count);
            case Float32 -> source.asFloatBuffer().get((float[]) array, destination, count);
            case Float64 -> source.asDoubleBuffer().get((double[]) array, destination, count);
        }
    }

    void copyTo(ByteBuffer destination, int index, int count) {
        switch (type) {
            case Int8, UInt8 -> destination.put((byte[]) array, index, count);
            case Int16, UInt16 -> destination.asShortBuffer().put((short[]) array, index, count);
            case Int32, UInt32 -> destination.asIntBuffer().put((int[]) array, index, count);
            case Float32 -> destination.asFloatBuffer().put((float[]) array, index, count);
            case Float64 -> destination.asDoubleBuffer().put((double[]) array, index, count);
        }
    }

    void copy(int index, RasterSamples target, int destination, int count) {
        System.arraycopy(array, index, target.array, destination, count);
    }

    void putValue(int index, double value) {
        switch (type) {
            case Float32 -> ((float[]) array)[index] = (float) value;
            case Float64 -> ((double[]) array)[index] = value;
            default -> putBits(index, (long) value);
        }
    }

    void putBits(int index, long bits) {
        switch (type) {
            case Int8, UInt8 -> ((byte[]) array)[index] = (byte) bits;
            case Int16, UInt16 -> ((short[]) array)[index] = (short) bits;
            case Int32, UInt32 -> ((int[]) array)[index] = (int) bits;
            case Float32 -> ((float[]) array)[index] = Float.intBitsToFloat((int) bits);
            case Float64 -> ((double[]) array)[index] = Double.longBitsToDouble(bits);
        }
    }

    long floatingBits(int index) {
        return switch (type) {
            case Float32 -> Integer.toUnsignedLong(Float.floatToRawIntBits(((float[]) array)[index]));
            case Float64 -> Double.doubleToRawLongBits(((double[]) array)[index]);
            default -> throw new AssertionError(type);
        };
    }
}
