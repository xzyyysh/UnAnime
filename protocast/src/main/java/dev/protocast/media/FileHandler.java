package dev.protocast.media;

import dev.protocast.http.Handler;
import dev.protocast.http.Req;
import dev.protocast.http.Res;
import dev.protocast.tok.MediaToken;
import dev.protocast.tok.TokenStore;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Locale;

public final class FileHandler implements Handler {

    private final TokenStore tokens;

    public FileHandler(TokenStore tokens) {
        this.tokens = tokens;
    }

    @Override
    public void handle(Req req, Res res) throws Exception {
        String id = ProxyHandler.segment(req.path, 2);
        MediaToken token = tokens.get(id);
        if (token == null) {
            res.status(503).text("no token");
            return;
        }
        if ("OPTIONS".equalsIgnoreCase(req.method)) {
            res.status(204);
            return;
        }
        boolean head = "HEAD".equalsIgnoreCase(req.method);
        if (!head && !"GET".equalsIgnoreCase(req.method)) {
            res.status(405).text("method not allowed");
            return;
        }

        Path file = toPath(token);
        if (file == null) {
            res.status(404).text("not a file token");
            return;
        }
        long length;
        try {
            length = java.nio.file.Files.size(file);
        } catch (IOException e) {
            res.status(404).text("missing file");
            return;
        }

        long[] span = range(req.header("Range"), length);
        long start = span[0];
        long end = span[1];
        int count = (int) Math.max(0, end - start + 1);

        res.header("Content-Type", Mime.forName(file.getFileName().toString()));
        res.header("Accept-Ranges", "bytes");
        if (span[2] == 1) {
            res.status(206).header("Content-Range", "bytes " + start + "-" + end + "/" + length);
        } else {
            res.status(200);
        }
        if (head) {
            return;
        }
        res.body(read(file, start, count));
    }

    private static Path toPath(MediaToken token) {
        String scheme = token.target.getScheme();
        if (scheme == null) {
            return null;
        }
        if (scheme.equalsIgnoreCase("file")) {
            return Paths.get(token.target);
        }
        if (scheme.isEmpty() || token.target.isOpaque()) {
            return Paths.get(token.target.getSchemeSpecificPart());
        }
        return null;
    }

    static long[] range(String header, long length) {
        if (header == null || !header.toLowerCase(Locale.ROOT).startsWith("bytes=")) {
            return new long[] {0, Math.max(0, length - 1), 0};
        }
        String spec = header.substring(6).split(",")[0].trim();
        String[] parts = spec.split("-", -1);
        long start;
        long end;
        try {
            start = parts[0].isEmpty() ? Math.max(0, length - Long.parseLong(parts[1])) : Long.parseLong(parts[0]);
            end = parts.length > 1 && !parts[1].isEmpty() ? Long.parseLong(parts[1]) : length - 1;
        } catch (NumberFormatException e) {
            return new long[] {0, Math.max(0, length - 1), 0};
        }
        if (start < 0) {
            start = 0;
        }
        if (end >= length) {
            end = length - 1;
        }
        if (start > end) {
            return new long[] {0, Math.max(0, length - 1), 0};
        }
        return new long[] {start, end, 1};
    }

    private static byte[] read(Path file, long start, int count) throws IOException {
        byte[] buf = new byte[count];
        try (RandomAccessFile raf = new RandomAccessFile(file.toFile(), "r")) {
            raf.seek(start);
            raf.readFully(buf);
        }
        return buf;
    }
}
