package com.joyread.server;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 悦读云独立可运行 HTTP + SSE 服务器（将所有请求委托至 JoyReadApiDispatcher）
 */
public class JoyReadEmbeddedServer {
    private static final int DEFAULT_MAX_BODY_BYTES = 16 * 1024 * 1024;   // 16 MB
    private static final int UPLOAD_MAX_BODY_BYTES = 140 * 1024 * 1024;   // ~100MB Base64 编码上限

    private final JoyReadContext ctx;
    private final JoyReadApiDispatcher dispatcher;
    private HttpServer server;
    private ExecutorService executor;
    private final Set<String> allowedOrigins = resolveAllowedOrigins();

    public JoyReadEmbeddedServer(JoyReadContext ctx) {
        this.ctx = ctx;
        this.dispatcher = new JoyReadApiDispatcher(ctx);
    }

    public int start(int port) throws IOException {
        String host = System.getenv("JOYREAD_HOST");
        if (host == null || host.isBlank()) host = "0.0.0.0";
        return start(host, port);
    }

    public int start(String host, int port) throws IOException {
        this.server = HttpServer.create(new InetSocketAddress(host, port), 256);
        this.executor = Executors.newFixedThreadPool(16);
        this.server.setExecutor(this.executor);
        this.server.createContext("/", this::handleExchange);
        this.server.start();
        return this.server.getAddress().getPort();
    }

    public void stop() {
        if (this.server != null) this.server.stop(0);
        if (this.executor != null) this.executor.shutdownNow();
    }

    public JoyReadContext getContext() { return ctx; }
    public JoyReadApiDispatcher getDispatcher() { return dispatcher; }

    private void handleExchange(HttpExchange ex) throws IOException {
        try {
            String reqId = ex.getRequestHeaders().getFirst("X-Request-Id");
            if (reqId == null || !reqId.matches("^[A-Za-z0-9._-]{1,64}$")) {
                reqId = "jr-" + Long.toHexString(System.nanoTime());
            }
            ex.getResponseHeaders().set("X-Request-Id", reqId);
            ex.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
            // CORS 白名单：只对 JOYREAD_CORS_ORIGINS 中的来源回写 Allow-Origin；
            // 不带 Origin 头的原生客户端（Android）和经 Nginx 的同源请求不受影响
            String origin = ex.getRequestHeaders().getFirst("Origin");
            boolean originAllowed = origin != null && allowedOrigins.contains(origin);
            ex.getResponseHeaders().add("Vary", "Origin");
            if (originAllowed) {
                ex.getResponseHeaders().set("Access-Control-Allow-Origin", origin);
                ex.getResponseHeaders().set("Access-Control-Allow-Methods", "GET,POST,PUT,DELETE,OPTIONS");
                ex.getResponseHeaders().set("Access-Control-Allow-Headers", "Authorization,Content-Type,X-Request-Id");
                ex.getResponseHeaders().set("Access-Control-Expose-Headers", "X-Request-Id");
                ex.getResponseHeaders().set("Access-Control-Max-Age", "600");
            }
            if ("OPTIONS".equalsIgnoreCase(ex.getRequestMethod())) {
                ex.sendResponseHeaders(originAllowed ? 204 : 403, -1);
                return;
            }
            Map<String, String> headers = new LinkedHashMap<>();
            ex.getRequestHeaders().forEach((k, v) -> { if (v != null && !v.isEmpty()) headers.put(k, v.get(0)); });

            String rawPath = ex.getRequestURI().getRawPath();
            int maxBodyBytes = (rawPath != null && rawPath.matches("^/api/v1/books/\\d+/complete$"))
                    ? UPLOAD_MAX_BODY_BYTES : DEFAULT_MAX_BODY_BYTES;
            String rawBody;
            try {
                rawBody = readBoundedBody(ex.getRequestBody(), maxBodyBytes);
            } catch (BodyTooLargeException tooLarge) {
                byte[] err = "{\"code\":40001,\"message\":\"请求体超过允许大小限制\"}".getBytes(StandardCharsets.UTF_8);
                ex.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
                ex.sendResponseHeaders(413, err.length);
                try (OutputStream os = ex.getResponseBody()) { os.write(err); }
                return;
            }

            String fullPath = rawPath == null ? "/" : rawPath;
            if (ex.getRequestURI().getRawQuery() != null) fullPath += "?" + ex.getRequestURI().getRawQuery();

            JoyReadApiDispatcher.HttpResult res = dispatcher.dispatch(ex.getRequestMethod(), fullPath, headers, rawBody);
            byte[] bytes = res.body().getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().set("Content-Type", res.contentType());
            ex.sendResponseHeaders(res.statusCode(), bytes.length);
            try (OutputStream os = ex.getResponseBody()) { os.write(bytes); }
        } finally {
            ex.close();
        }
    }

    /**
     * 解析 CORS 白名单：JOYREAD_CORS_ORIGINS 为逗号分隔的完整来源（如 https://cloud.joyread.app），禁止使用 *。
     * 未设置时：非生产环境放行本地 Vite 开发/预览端口；生产环境不放行任何跨域来源（经 Nginx 同源访问无需 CORS）。
     */
    static Set<String> resolveAllowedOrigins() {
        Set<String> origins = new LinkedHashSet<>();
        String raw = System.getenv("JOYREAD_CORS_ORIGINS");
        if (raw == null || raw.isBlank()) {
            if (!"prod".equalsIgnoreCase(System.getenv("SPRING_PROFILES_ACTIVE"))) {
                origins.add("http://localhost:5173");
                origins.add("http://127.0.0.1:5173");
                origins.add("http://localhost:4173");
                origins.add("http://127.0.0.1:4173");
            }
            return origins;
        }
        for (String item : raw.split(",")) {
            String o = item.trim();
            while (o.endsWith("/")) {
                o = o.substring(0, o.length() - 1);
            }
            if (o.isEmpty()) continue;
            if ("*".equals(o)) {
                throw new IllegalStateException("JOYREAD_CORS_ORIGINS must list explicit origins, '*' is not allowed");
            }
            origins.add(o);
        }
        return origins;
    }

    private static String readBoundedBody(InputStream in, int maxBytes) throws IOException {
        try (InputStream stream = in; ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int total = 0;
            int read;
            while ((read = stream.read(buf)) != -1) {
                total += read;
                if (total > maxBytes) {
                    throw new BodyTooLargeException();
                }
                baos.write(buf, 0, read);
            }
            return baos.toString(StandardCharsets.UTF_8);
        }
    }

    private static final class BodyTooLargeException extends RuntimeException {}

    public static void main(String[] args) throws Exception {
        String envPort = System.getenv("JOYREAD_PORT");
        int port = args.length > 0 ? Integer.parseInt(args[0])
                : (envPort != null && !envPort.isBlank() ? Integer.parseInt(envPort) : 8080);
        String host = System.getenv("JOYREAD_HOST");
        if (host == null || host.isBlank()) host = "0.0.0.0";
        JoyReadEmbeddedServer app = new JoyReadEmbeddedServer(new JoyReadContext());
        int bound = app.start(host, port);
        System.out.println("JoyRead Cloud Server started on http://" + host + ":" + bound);
    }
}
