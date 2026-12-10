package fr.spookiss.nimbus.photos;

import android.content.ContentResolver;
import android.graphics.Bitmap;
import android.graphics.ImageDecoder;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.util.LruCache;
import android.util.Size;
import android.webkit.WebResourceResponse;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Semaphore;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The page's pictures and videos, at https://photos.invalid/ (a name that can never reach a network: every request
 * to it is answered here, from the phone's own storage, read-only).
 *
 *   /thumb/i123?s=384   a thumbnail, from Android's own thumbnail cache, at about s pixels
 *   /full/i123?w=2560&h=1440  a photo decoded no bigger than the screen (HEIC included), as JPEG; a GIF as it is
 *   /video/v456         a video's bytes (the WebView serves the player's ranges from them)
 */
final class Media {
    static final String HOST = "photos.invalid";
    private static final Pattern RANGE = Pattern.compile("bytes=(\\d*)-(\\d*)");

    private final ContentResolver resolver;
    // Recent thumbnails: scrolling back up a grid needs no decoding again.
    private final LruCache<String, byte[]> thumbs = new LruCache<String, byte[]>(48 * 1024 * 1024) {
        @Override protected int sizeOf(String key, byte[] value) { return value.length; }
    };
    // A 12 MP photo takes ~50 MB to decode: two at a time at most.
    private final Semaphore decoding = new Semaphore(2);

    Media(ContentResolver resolver) {
        this.resolver = resolver;
    }

    WebResourceResponse serve(Uri url, Map<String, String> headers) {
        try {
            String path = url.getPath() == null ? "" : url.getPath();
            String[] parts = path.split("/");
            if (parts.length != 3) return missing();
            String key = parts[2];
            if (!key.matches("[iv]\\d+")) return missing();
            boolean video = key.charAt(0) == 'v';
            long id = Long.parseLong(key.substring(1));
            Uri uri = Library.uri(video, id);
            switch (parts[1]) {
                case "thumb": return thumb(key, uri, number(url.getQueryParameter("s"), 384));
                case "full": return video ? missing() : full(uri, number(url.getQueryParameter("w"), 2560),
                        number(url.getQueryParameter("h"), 1440));
                case "video": return video ? video(uri, headers) : missing();
                default: return missing();
            }
        } catch (Exception e) {
            return missing();
        }
    }

    private static int number(String s, int fallback) {
        try {
            return s == null ? fallback : Math.max(32, Math.min(4096, Integer.parseInt(s)));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private WebResourceResponse thumb(String key, Uri uri, int size) throws IOException {
        String k = key + "@" + size;
        byte[] jpeg = thumbs.get(k);
        if (jpeg == null) {
            Bitmap b = resolver.loadThumbnail(uri, new Size(size, size), null);
            jpeg = jpeg(b, 82);
            thumbs.put(k, jpeg);
        }
        return image(jpeg);
    }

    /** Fitted to the screen whichever way the photo stands: its long side to the screen's, its short side to the other. */
    private WebResourceResponse full(Uri uri, int screenLong, int screenShort) throws Exception {
        String mime = resolver.getType(uri);
        if ("image/gif".equals(mime)) { // the WebView plays it, frames and all
            return ok(mime, resolver.openInputStream(uri));
        }
        decoding.acquire();
        try {
            Bitmap b = ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri), (decoder, info, source) -> {
                Size s = info.getSize();
                int longSide = Math.max(s.getWidth(), s.getHeight()), shortSide = Math.min(s.getWidth(), s.getHeight());
                float scale = Math.min(1f, Math.min((float) Math.max(screenLong, screenShort) / longSide,
                        (float) Math.min(screenLong, screenShort) / Math.max(1, shortSide)));
                if (scale < 1f) decoder.setTargetSize(Math.max(1, Math.round(s.getWidth() * scale)),
                        Math.max(1, Math.round(s.getHeight() * scale)));
                decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE); // to be encoded again
            });
            return image(jpeg(b, 90));
        } finally {
            decoding.release();
        }
    }

    private static byte[] jpeg(Bitmap b, int quality) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        b.compress(Bitmap.CompressFormat.JPEG, quality, out);
        b.recycle();
        return out.toByteArray();
    }

    /**
     * A video for the page's player, which seeks by asking for byte ranges. The WebView itself skips the stream it is
     * given to the range's first byte, so the stream always starts at the file's beginning; the answer only has to
     * say which range it holds (206, Content-Range), or the player takes it for the file's start and fails to read it.
     */
    private WebResourceResponse video(Uri uri, Map<String, String> headers) throws IOException {
        ParcelFileDescriptor fd = resolver.openFileDescriptor(uri, "r");
        if (fd == null) return missing();
        long total = fd.getStatSize();
        String mime = resolver.getType(uri);
        if (mime == null) mime = "video/mp4";
        String range = null;
        if (headers != null) for (Map.Entry<String, String> e : headers.entrySet()) {
            if ("range".equalsIgnoreCase(e.getKey())) range = e.getValue();
        }
        Map<String, String> h = new HashMap<>();
        h.put("Accept-Ranges", "bytes");
        h.put("Cache-Control", "no-store");
        Matcher m = range == null ? null : RANGE.matcher(range.trim());
        if (m == null || !m.matches() || total <= 0) {
            if (total > 0) h.put("Content-Length", String.valueOf(total));
            return new WebResourceResponse(mime, null, 200, "OK", h, new ParcelFileDescriptor.AutoCloseInputStream(fd));
        }
        long start, end = total - 1;
        if (!m.group(1).isEmpty()) {
            start = Long.parseLong(m.group(1));
            if (!m.group(2).isEmpty()) end = Math.min(end, Long.parseLong(m.group(2)));
        } else { // "bytes=-n": the last n bytes
            start = Math.max(0, total - Long.parseLong(m.group(2).isEmpty() ? "0" : m.group(2)));
        }
        if (start > end) {
            fd.close();
            h.put("Content-Range", "bytes */" + total);
            return new WebResourceResponse(mime, null, 416, "Range Not Satisfiable", h, new ByteArrayInputStream(new byte[0]));
        }
        h.put("Content-Range", "bytes " + start + "-" + end + "/" + total);
        h.put("Content-Length", String.valueOf(end - start + 1));
        return new WebResourceResponse(mime, null, 206, "Partial Content", h, new ParcelFileDescriptor.AutoCloseInputStream(fd));
    }

    private static WebResourceResponse image(byte[] jpeg) {
        return ok("image/jpeg", new ByteArrayInputStream(jpeg));
    }

    private static WebResourceResponse ok(String mime, InputStream in) {
        Map<String, String> h = new HashMap<>();
        h.put("Cache-Control", "max-age=86400"); // the same key always shows the same picture
        h.put("Access-Control-Allow-Origin", "*");
        return new WebResourceResponse(mime, null, 200, "OK", h, in);
    }

    static WebResourceResponse missing() {
        return new WebResourceResponse("text/plain", "utf-8", 404, "Not Found", new HashMap<>(),
                new ByteArrayInputStream("introuvable".getBytes(StandardCharsets.UTF_8)));
    }
}
