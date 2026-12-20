package ch.so.agi.raster;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.nio.ByteOrder;

/** Low 32 bits of XXH64, seed zero, over the bytes before predictor reversal. */
final class ZstdChecksum {
    private static final long P1 = 0x9E3779B185EBCA87L;
    private static final long P2 = 0xC2B2AE3D27D4EB4FL;
    private static final long P3 = 0x165667B19E3779F9L;
    private static final long P4 = 0x85EBCA77C2B2AE63L;
    private static final long P5 = 0x27D4EB2F165667C5L;
    private static final VarHandle WORD = MethodHandles.byteArrayViewVarHandle(long[].class, ByteOrder.LITTLE_ENDIAN);
    private static final VarHandle INT = MethodHandles.byteArrayViewVarHandle(int[].class, ByteOrder.LITTLE_ENDIAN);

    private static long round(long h, long value) {
        return Long.rotateLeft(h + value * P2, 31) * P1;
    }

    private static long merge(long h, long value) {
        return (h ^ round(0, value)) * P1 + P4;
    }

    private long a = P1 + P2, b = P2, c, d = -P1;
    private long total;

    // Reader chunks end on 32-byte boundaries except at the end of the frame.
    int update(byte[] data, int length, boolean last) {
        total += length;
        int p = 0;
        long h = P5;
        if (length >= 32) {
            do {
                a = round(a, (long) WORD.get(data, p));
                b = round(b, (long) WORD.get(data, p + 8));
                c = round(c, (long) WORD.get(data, p + 16));
                d = round(d, (long) WORD.get(data, p + 24));
                p += 32;
            } while (p <= length - 32);
        }
        if (!last) return 0;
        if (total >= 32) {
            h = Long.rotateLeft(a, 1) + Long.rotateLeft(b, 7) + Long.rotateLeft(c, 12) + Long.rotateLeft(d, 18);
            h = merge(merge(merge(merge(h, a), b), c), d);
        }
        h += total;
        while (p <= length - 8) {
            h = Long.rotateLeft(h ^ round(0, (long) WORD.get(data, p)), 27) * P1 + P4;
            p += 8;
        }
        if (p <= length - 4) {
            h = Long.rotateLeft(h ^ Integer.toUnsignedLong((int) INT.get(data, p)) * P1, 23) * P2 + P3;
            p += 4;
        }
        while (p < length) h = Long.rotateLeft(h ^ (data[p++] & 255L) * P5, 11) * P1;
        h = (h ^ (h >>> 33)) * P2;
        h = (h ^ (h >>> 29)) * P3;
        return (int) (h ^ (h >>> 32));
    }
}
