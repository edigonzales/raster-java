package ch.so.agi.raster;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpTimeoutException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.ClosedChannelException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class HttpRangeSourceTest {
    @TempDir Path dir;

    private enum Reply { NORMAL, FULL, UNSATISFIABLE, NO_RANGE, WRONG_RANGE, ENCODED, MULTIPART, UPPERCASE_RANGE,
        SHORT_BODY, LONG_BODY, TEMPORARY, CHANGED_LENGTH, SHRUNK, CHANGED_TAG, STALLED }

    @ParameterizedTest
    @EnumSource(value = Reply.class, names = {"FULL", "UNSATISFIABLE", "NO_RANGE", "WRONG_RANGE",
            "ENCODED", "MULTIPART", "SHORT_BODY", "LONG_BODY"})
    void rejectsInvalidResponsesWithoutRetry(Reply reply) throws IOException {
        try (var server = new RangeServer(new byte[8192])) {
            server.reply = reply;
            assertThrows(IOException.class, () -> HttpRangeSource.open(server.uri(), Duration.ofSeconds(3)));
            assertEquals(1, server.requests.get());
        }
    }

    @Test
    void acceptsCaseInsensitiveRangeUnit() throws IOException {
        try (var server = new RangeServer(data())) {
            server.reply = Reply.UPPERCASE_RANGE;
            try (var source = HttpRangeSource.open(server.uri(), Duration.ofSeconds(3))) {
                assertEquals(7, byteAt(source, 7));
                assertEquals(23, byteAt(source, 8192 + 23));
            }
        }
    }

    @Test
    void retriesOnlyOnceAndUsesAValidatorOnFollowUpRanges() throws IOException {
        try (var server = new RangeServer(data())) {
            server.reply = Reply.TEMPORARY;
            try (var source = HttpRangeSource.open(server.uri(), Duration.ofSeconds(3))) {
                assertEquals(2, server.requests.get());
                assertEquals(23, byteAt(source, 8192 + 23));
                assertEquals("\"first\"", server.ifRange);
            }
        }
    }

    @Test
    void observesLastModifiedAndWeakEtagsWithoutSendingIfRange() throws IOException {
        for (String etag : new String[]{null, "W/\"first\""}) {
            try (var server = new RangeServer(data())) {
                server.etag = etag;
                server.lastModified = "Sat, 28 Nov 2026 09:00:00 GMT";
                try (var source = HttpRangeSource.open(server.uri(), Duration.ofSeconds(3))) {
                    assertEquals(23, byteAt(source, 8192 + 23));
                    assertNull(server.ifRange);
                    if (etag == null) server.lastModified = "Sat, 28 Nov 2026 09:01:00 GMT";
                    else server.etag = "W/\"second\"";
                    assertThrows(IOException.class, () -> byteAt(source, 16384));
                    assertThrows(IOException.class, () -> byteAt(source, 7));
                }
            }
        }
    }

    @ParameterizedTest
    @EnumSource(value = Reply.class, names = {"CHANGED_LENGTH", "SHRUNK", "CHANGED_TAG", "FULL"})
    void invalidatesAlreadyCachedPagesAfterChanges(Reply reply) throws IOException {
        try (var server = new RangeServer(data());
                var source = HttpRangeSource.open(server.uri(), Duration.ofSeconds(3))) {
            assertEquals(7, byteAt(source, 7));
            server.reply = reply;
            assertThrows(IOException.class, () -> byteAt(source, 8192));
            assertThrows(IOException.class, () -> byteAt(source, 7));
            assertEquals(2, server.requests.get());
        }
    }

    @Test
    void coalescesNearbyPagesAndEvictsOldPages() throws IOException {
        try (var server = new RangeServer(data()); var source = HttpRangeSource.open(server.uri(), Duration.ofSeconds(3))) {
            ByteBuffer target = ByteBuffer.allocate(3 * 4096);
            source.readFully(4096, target);
            for (int index = 0; index < target.remaining(); index++) {
                assertEquals((byte) index, target.get(index));
            }
            assertEquals(2, server.requests.get());
            assertEquals(13, byteAt(source, 2 * 4096 + 13));
            assertEquals(2, server.requests.get());
            for (int page = 4; page < 130; page++) byteAt(source, page * 4096L);
            int before = server.requests.get();
            assertEquals(7, byteAt(source, 7));
            assertEquals(before + 1, server.requests.get());
            assertTrue(server.bytes.get() < server.data.length);
        }
    }

    @Test
    void readsDisjointAndOverlappingWindowsConcurrently() throws Exception {
        var fixture = new ClassicTiffFixture(ByteOrder.BIG_ENDIAN, 64, 64);
        float[] values = new float[64 * 64];
        for (int i = 0; i < values.length; i++) values[i] = i - 1000;
        Path path = fixture.strips(64, fixture.floats(values)).write(dir.resolve("parallel.tif"));
        try (var server = new RangeServer(Files.readAllBytes(path))) {
            var reader = RasterReader.open(server.uri());
            try (reader; var workers = Executors.newFixedThreadPool(4)) {
                var reads = new ArrayList<java.util.concurrent.Future<float[]>>();
                for (int i = 0; i < 16; i++) {
                    int start = i * 3;
                    reads.add(workers.submit(() -> reader.readFloat(start, start, 8, 9)));
                }
                for (int i = 0; i < reads.size(); i++) {
                    int start = i * 3;
                    float[] expected = new float[72];
                    for (int row = 0; row < 9; row++) {
                        System.arraycopy(values, (start + row) * 64 + start, expected, row * 8, 8);
                    }
                    assertArrayEquals(expected, reads.get(i).get(5, TimeUnit.SECONDS));
                }
            }
            assertThrows(ClosedChannelException.class, () -> reader.readFloat(0, 0, 1, 1));
        }
    }

    @Test
    void deadlinesCoverTheResponseBodyAndInterruptsPropagate() throws Exception {
        try (var server = new RangeServer(data());
                var source = HttpRangeSource.open(server.uri(), Duration.ofMillis(500))) {
            server.reply = Reply.STALLED;
            assertThrows(HttpTimeoutException.class, () -> byteAt(source, 8192));
            assertEquals(3, server.requests.get());
        }
        try (var server = new RangeServer(data());
                var source = HttpRangeSource.open(server.uri(), Duration.ofSeconds(5))) {
            server.reply = Reply.STALLED;
            var pending = new FutureTask<Throwable>(() -> {
                try {
                    byteAt(source, 8192);
                    return new AssertionError("Expected interruption");
                } catch (InterruptedIOException interrupted) {
                    assertTrue(Thread.currentThread().isInterrupted());
                    return interrupted;
                }
            });
            Thread thread = Thread.ofPlatform().start(pending);
            assertTrue(server.arrived.await(4, TimeUnit.SECONDS));
            thread.interrupt();
            assertInstanceOf(InterruptedIOException.class, pending.get(4, TimeUnit.SECONDS));
        }
    }

    @Test
    void reportsAnUnavailableEndpointAndRejectsUserInfo() throws IOException {
        URI uri;
        try (var server = new RangeServer(data())) {
            uri = server.uri();
        }
        assertThrows(IOException.class, () -> RasterReader.open(uri, Duration.ofSeconds(1)));
        assertThrows(IllegalArgumentException.class,
                () -> RasterReader.open(URI.create("http://user@127.0.0.1/file")));
    }

    private static int byteAt(HttpRangeSource source, long offset) throws IOException {
        ByteBuffer data = ByteBuffer.allocate(1);
        source.readFully(offset, data);
        return Byte.toUnsignedInt(data.get());
    }

    private static byte[] data() {
        byte[] values = new byte[800 * 1024];
        for (int i = 0; i < values.length; i++) values[i] = (byte) i;
        return values;
    }

    private static final class RangeServer implements AutoCloseable {
        final byte[] data;
        final AtomicInteger requests = new AtomicInteger();
        final AtomicInteger bytes = new AtomicInteger();
        final CountDownLatch arrived = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        private final java.util.concurrent.ExecutorService executor = Executors.newCachedThreadPool();
        private final HttpServer server;
        volatile Reply reply = Reply.NORMAL;
        volatile String ifRange;
        volatile String etag = "\"first\"";
        volatile String lastModified;

        RangeServer(byte[] data) throws IOException {
            this.data = data;
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/raster.tif", this::serve);
            server.setExecutor(executor);
            server.start();
        }

        URI uri() {
            return URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/raster.tif");
        }

        private void serve(HttpExchange exchange) throws IOException {
            try (exchange) {
                int attempt = requests.incrementAndGet();
                Reply mode = reply;
                ifRange = exchange.getRequestHeaders().getFirst("If-Range");
                if (mode == Reply.TEMPORARY && attempt == 1) {
                    exchange.sendResponseHeaders(503, -1);
                    return;
                }
                if (mode == Reply.FULL || mode == Reply.UNSATISFIABLE || mode == Reply.SHRUNK) {
                    if (mode == Reply.SHRUNK) exchange.getResponseHeaders().add("Content-Range", "Bytes */4096");
                    exchange.sendResponseHeaders(mode == Reply.FULL ? 200 : 416, -1);
                    return;
                }
                String[] range = exchange.getRequestHeaders().getFirst("Range").substring(6).split("-");
                int from = Integer.parseInt(range[0]);
                int to = Math.min(data.length - 1, Integer.parseInt(range[1]));
                int total = data.length + (mode == Reply.CHANGED_LENGTH ? 1 : 0);
                if (mode != Reply.NO_RANGE) {
                    String unit = mode == Reply.UPPERCASE_RANGE ? "BYTES" : "bytes";
                    exchange.getResponseHeaders().add("Content-Range",
                            unit + " " + (mode == Reply.WRONG_RANGE ? from + 1 : from) + "-" + to + "/" + total);
                }
                String responseTag = mode == Reply.CHANGED_TAG ? "\"second\"" : etag;
                if (responseTag != null) exchange.getResponseHeaders().add("ETag", responseTag);
                if (lastModified != null) exchange.getResponseHeaders().add("Last-Modified", lastModified);
                if (mode == Reply.ENCODED) exchange.getResponseHeaders().add("Content-Encoding", "gzip");
                if (mode == Reply.MULTIPART) {
                    exchange.getResponseHeaders().add("Content-Type", "Multipart/ByteRanges; boundary=test");
                }
                int count = to - from + 1;
                boolean chunked = mode == Reply.SHORT_BODY || mode == Reply.LONG_BODY || mode == Reply.STALLED;
                exchange.sendResponseHeaders(206, chunked ? 0 : count);
                if (mode == Reply.STALLED) {
                    arrived.countDown();
                    try {
                        release.await(8, TimeUnit.SECONDS);
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                    }
                    return;
                }
                int emitted = mode == Reply.SHORT_BODY ? count - 1 : count;
                exchange.getResponseBody().write(data, from, emitted);
                if (mode == Reply.LONG_BODY) exchange.getResponseBody().write(0);
                bytes.addAndGet(emitted);
            }
        }

        @Override
        public void close() {
            release.countDown();
            server.stop(0);
            executor.shutdownNow();
        }
    }
}
