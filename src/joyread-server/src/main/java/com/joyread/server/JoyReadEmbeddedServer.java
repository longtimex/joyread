package com.joyread.server;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Executors;

/**
 * 悦读云独立可运行 HTTP + SSE 服务器（将所有请求委托至 JoyReadApiDispatcher）
 */
public class JoyReadEmbeddedServer {
    private final JoyReadContext ctx;
    private final JoyReadApiDispatcher dispatcher;
    private HttpServer server;

    public JoyReadEmbeddedServer(JoyReadContext ctx) {
        this.ctx = ctx;
        this.dispatcher = new JoyReadApiDispatcher(ctx);
    }

    public int start(int port) throws IOException {
        this.server = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 256);
        this.server.setExecutor(Executors.newFixedThreadPool(16));
        this.server.createContext("/", this::handleExchange);
        this.server.start();
        return this.server.getAddress().getPort();
    }

    public void stop() {
        if (this.server != null) this.server.stop(0);
    }

    public JoyReadContext getContext() { return ctx; }
    public JoyReadApiDispatcher getDispatcher() { return dispatcher; }

    private void handleExchange(HttpExchange ex) throws IOException {
        String reqId = ex.getRequestHeaders().getFirst("X-Request-Id");
        if (reqId == null || reqId.isBlank()) reqId = "jr-" + Long.toHexString(System.nanoTime());
        ex.getResponseHeaders().set("X-Request-Id", reqId);
        ex.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
        ex.getResponseHeaders().set("Access-Control-Allow-Methods", "GET,POST,PUT,DELETE,OPTIONS");
        ex.getResponseHeaders().set("Access-Control-Allow-Headers", "Authorization,Content-Type,X-Request-Id");
        ex.getResponseHeaders().set("Access-Control-Expose-Headers", "X-Request-Id");
        if ("OPTIONS".equalsIgnoreCase(ex.getRequestMethod())) {
            ex.sendResponseHeaders(204, -1);
            return;
        }
        Map<String, String> headers = new LinkedHashMap<>();
        ex.getRequestHeaders().forEach((k, v) -> { if (v != null && !v.isEmpty()) headers.put(k, v.get(0)); });
        String rawBody = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        String fullPath = ex.getRequestURI().getRawPath();
        if (ex.getRequestURI().getRawQuery() != null) fullPath += "?" + ex.getRequestURI().getRawQuery();

        JoyReadApiDispatcher.HttpResult res = dispatcher.dispatch(ex.getRequestMethod(), fullPath, headers, rawBody);
        byte[] bytes = res.body().getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", res.contentType());
        ex.sendResponseHeaders(res.statusCode(), bytes.length);
        try (OutputStream os = ex.getResponseBody()) { os.write(bytes); }
    }

    public static void main(String[] args) throws Exception {
        int port = args.length > 0 ? Integer.parseInt(args[0]) : 8080;
        JoyReadEmbeddedServer app = new JoyReadEmbeddedServer(new JoyReadContext());
        int bound = app.start(port);
        System.out.println("JoyRead Cloud Server started on http://127.0.0.1:" + bound);
    }
}
