package ch.so.agi.raster;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.ByteBuffer;
import java.nio.channels.ClosedChannelException;
import java.time.Duration;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.regex.Pattern;

/** HTTP byte ranges and per-source pages, based on the MIT-licensed Hop StrictHttpRangeReader. */
final class HttpRangeSource implements TiffSource {
    private static final int PAGE_BYTES = 4096;
    private static final int MAX_PAGES = 128;
    private static final int MAX_REQUEST = 64 * 1024;
    private static final Pattern CONTENT_RANGE = Pattern.compile("bytes (\\d+)-(\\d+)/(\\d+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern UNSATISFIED_RANGE = Pattern.compile("bytes \\*/(\\d+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern STRONG_ETAG = Pattern.compile("\"[\\x21\\x23-\\x7E\\x80-\\xFF]*\"");
    private final URI uri;
    private final Duration timeout;
    private final HttpClient client;
    private final Snapshot snapshot;
    private final LinkedHashMap<Long, byte[]> pages = new LinkedHashMap<>(16, .75f, true);
    private volatile boolean closed;
    private volatile boolean changed;

    private record Snapshot(long size, String etag, String lastModified) {
        boolean hasStrongEtag() {
            return etag != null && STRONG_ETAG.matcher(etag).matches();
        }
    }
    private record Range(Snapshot snapshot, byte[] bytes) {}

    private HttpRangeSource(URI uri, Duration timeout) throws IOException {
        this.uri = uri;
        this.timeout = timeout;
        client = HttpClient.newBuilder().connectTimeout(timeout).followRedirects(HttpClient.Redirect.NEVER).build();
        try {
            Range initial = fetch(0, PAGE_BYTES - 1, null);
            snapshot = initial.snapshot;
            pages.put(0L, initial.bytes);
        } catch (IOException | RuntimeException | Error failure) {
            client.shutdownNow();
            throw failure;
        }
    }

    static HttpRangeSource open(URI uri, Duration timeout) throws IOException {
        String scheme = uri.getScheme();
        if (scheme == null || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))
                || uri.getHost() == null || uri.getRawUserInfo() != null || uri.getRawFragment() != null) {
            throw new IllegalArgumentException("Expected a public HTTP(S) URL without credentials or fragment");
        }
        if (timeout.isZero() || timeout.isNegative() || timeout.compareTo(Duration.ofDays(1)) > 0) {
            throw new IllegalArgumentException("HTTP range timeout must be positive and at most one day");
        }
        return new HttpRangeSource(uri, timeout);
    }

    @Override
    public long size() throws IOException {
        if (closed) throw new ClosedChannelException();
        if (changed) throw new IOException("Remote TIFF changed while reading");
        return snapshot.size;
    }

    @Override
    public void readFully(long offset, ByteBuffer target) throws IOException {
        long length = size();
        if (offset < 0 || offset > length || target.remaining() > length - offset) {
            throw new IOException("HTTP TIFF read lies outside the remote file");
        }
        while (target.hasRemaining()) {
            long page = offset - offset % PAGE_BYTES;
            long last = offset + target.remaining() - 1;
            long lastPage = last - last % PAGE_BYTES;
            int requested = (int) Math.min(length - page, Math.min(MAX_REQUEST, lastPage - page + PAGE_BYTES));
            byte[] bytes;
            synchronized (pages) {
                bytes = pages.get(page);
                if (bytes == null) {
                    for (int delta = PAGE_BYTES; delta < requested; delta += PAGE_BYTES) {
                        if (pages.containsKey(page + delta)) {
                            requested = delta;
                            break;
                        }
                    }
                }
            }
            if (bytes == null) {
                size();
                bytes = fetch(page, page + requested - 1, snapshot).bytes;
                cache(page, bytes);
            }
            int start = (int) (offset - page);
            int count = Math.min(target.remaining(), bytes.length - start);
            target.put(bytes, start, count);
            offset += count;
        }
        size();
        target.flip();
    }

    private void cache(long start, byte[] bytes) {
        synchronized (pages) {
            if (closed || changed) return;
            for (int index = 0; index < bytes.length; index += PAGE_BYTES) {
                long page = start + index;
                pages.put(page, Arrays.copyOfRange(bytes, index, Math.min(index + PAGE_BYTES, bytes.length)));
                if (pages.size() > MAX_PAGES) pages.pollFirstEntry();
            }
        }
    }

    private Range fetch(long start, long end, Snapshot expected) throws IOException {
        try {
            return request(start, end, expected);
        } catch (RetryableStatus | HttpTimeoutException retryable) {
            if (expected != null) size();
            return request(start, end, expected);
        }
    }

    private Range request(long start, long end, Snapshot expected) throws IOException {
        var builder = HttpRequest.newBuilder(uri).timeout(timeout)
                .header("Range", "bytes=" + start + "-" + end)
                .header("Accept-Encoding", "identity");
        if (expected != null && expected.hasStrongEtag()) {
            builder.header("If-Range", expected.etag);
        }
        var response = client.sendAsync(builder.GET().build(), info -> {
            try {
                return new RangeBody(range(start, end, expected, info));
            } catch (IOException failure) {
                return new RangeBody(failure);
            }
        });
        try {
            return response.get(timeout.toNanos(), TimeUnit.NANOSECONDS).body();
        } catch (TimeoutException e) {
            response.cancel(true);
            var failure = new HttpTimeoutException("HTTP TIFF range deadline exceeded");
            failure.initCause(e);
            throw failure;
        } catch (InterruptedException e) {
            response.cancel(true);
            Thread.currentThread().interrupt();
            var failure = new InterruptedIOException("HTTP TIFF range read interrupted");
            failure.initCause(e);
            throw failure;
        } catch (ExecutionException e) {
            if (e.getCause() instanceof IOException io) throw io;
            throw new IOException("HTTP TIFF range failed", e.getCause());
        }
    }

    private Range range(long start, long end, Snapshot expected, HttpResponse.ResponseInfo info) throws IOException {
        int status = info.statusCode();
        if (status == 502 || status == 503 || status == 504) {
            throw new RetryableStatus(status);
        }
        if (status != 206) {
            if (status == 200 && expected != null && expected.hasStrongEtag()) {
                changed = true;
            }
            if (status == 416 && expected != null) {
                String contentRange = one(info.headers(), "Content-Range");
                var match = UNSATISFIED_RANGE.matcher(contentRange == null ? "" : contentRange);
                if (match.matches()) {
                    try {
                        if (Long.parseLong(match.group(1)) != expected.size) changed = true;
                    } catch (NumberFormatException e) {
                        throw new IOException("Invalid HTTP TIFF range length", e);
                    }
                }
            }
            throw new IOException("HTTP TIFF requires a 206 range response, received " + status);
        }
        HttpHeaders headers = info.headers();
        String contentType = one(headers, "Content-Type");
        if (contentType != null && contentType.split(";", 2)[0].strip().equalsIgnoreCase("multipart/byteranges")) {
            throw new IOException("Unexpected multipart HTTP TIFF range response");
        }
        String encoding = one(headers, "Content-Encoding");
        if (encoding != null && !encoding.equalsIgnoreCase("identity")) {
            throw new IOException("HTTP TIFF response uses Content-Encoding " + encoding);
        }
        String contentRange = one(headers, "Content-Range");
        var match = CONTENT_RANGE.matcher(contentRange == null ? "" : contentRange);
        if (!match.matches()) throw new IOException("Missing or invalid HTTP TIFF Content-Range");
        try {
            long first = Long.parseLong(match.group(1));
            long last = Long.parseLong(match.group(2));
            long total = Long.parseLong(match.group(3));
            String etag = one(headers, "ETag");
            // RFC 9110 section 13.1.5: compare weaker validators without using them as If-Range.
            String lastModified = etag != null && STRONG_ETAG.matcher(etag).matches()
                    ? null : one(headers, "Last-Modified");
            var received = new Snapshot(total, etag, lastModified);
            if (expected != null && !expected.equals(received)) {
                changed = true;
                throw new IOException("Remote TIFF changed while reading");
            }
            if (first != start || last < first || last >= total || last != Math.min(end, total - 1)) {
                throw new IOException("Unexpected HTTP TIFF Content-Range");
            }
            int count = Math.toIntExact(last - first + 1);
            String contentLength = one(headers, "Content-Length");
            if (contentLength != null && Long.parseLong(contentLength) != count) {
                throw new IOException("Unexpected HTTP TIFF Content-Length");
            }
            return new Range(received, new byte[count]);
        } catch (NumberFormatException e) {
            throw new IOException("Invalid HTTP TIFF range length", e);
        }
    }

    private static String one(HttpHeaders headers, String name) throws IOException {
        List<String> values = headers.allValues(name);
        if (values.size() > 1) throw new IOException("Duplicate HTTP TIFF header " + name);
        return values.isEmpty() ? null : values.getFirst();
    }

    @Override
    public void close() {
        closed = true;
        client.shutdownNow();
        synchronized (pages) {
            pages.clear();
        }
    }

    private static final class RetryableStatus extends IOException {
        RetryableStatus(int status) {
            super("Temporary HTTP TIFF response " + status);
        }
    }

    /** Rejects a bad response before requesting its body and buffers at most the requested range. */
    private static final class RangeBody implements HttpResponse.BodySubscriber<Range> {
        private final CompletableFuture<Range> body = new CompletableFuture<>();
        private final Range range;
        private Flow.Subscription subscription;
        private int position;

        RangeBody(Range range) {
            this.range = range;
        }

        RangeBody(IOException failure) {
            range = null;
            body.completeExceptionally(failure);
        }

        @Override
        public CompletionStage<Range> getBody() {
            return body;
        }

        @Override
        public void onSubscribe(Flow.Subscription subscription) {
            this.subscription = subscription;
            if (body.isDone()) subscription.cancel();
            else subscription.request(1);
        }

        @Override
        public void onNext(List<ByteBuffer> buffers) {
            if (body.isDone()) return;
            for (ByteBuffer buffer : buffers) {
                int count = buffer.remaining();
                if (count > range.bytes.length - position) {
                    body.completeExceptionally(new IOException("Overlong HTTP TIFF range body"));
                    subscription.cancel();
                    return;
                }
                buffer.get(range.bytes, position, count);
                position += count;
            }
            subscription.request(1);
        }

        @Override
        public void onError(Throwable failure) {
            body.completeExceptionally(failure);
        }

        @Override
        public void onComplete() {
            if (body.isDone()) return;
            if (position != range.bytes.length) {
                body.completeExceptionally(new IOException("Truncated HTTP TIFF range body"));
            } else {
                body.complete(range);
            }
        }
    }
}
