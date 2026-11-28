package ch.so.agi.raster;

import java.io.IOException;
import java.nio.ByteBuffer;

/** Position-based reads. A successful read fills and flips the supplied buffer. */
interface TiffSource extends AutoCloseable {
    long size() throws IOException;

    void readFully(long offset, ByteBuffer buffer) throws IOException;

    @Override
    void close() throws IOException;
}
