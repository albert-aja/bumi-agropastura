package com.bumi.agropastura.marketprice;

import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;

/** A local stand-in for the two government servers, answering with their verified JSON shapes. */
class MarketPriceFeedServer implements AutoCloseable {

    static final String PIHPS_JSON = """
            {"data": [
              {"no": "I", "name": "Semua Provinsi", "level": 0, "31/12/2026": "17,100", "30/12/2026": "-"},
              {"no": "II", "name": "Sumatera Utara", "level": 1, "31/12/2026": "16,950", "30/12/2026": ""},
              {"no": "1", "name": "Kota Medan", "level": 2, "31/12/2026": "99,999"}
            ]}""";

    static final String SP2KP_JSON = """
            {"status": "success", "data": [
              {"daftarHarga": [{"date": "2026-12-31", "harga": 30000}, {"date": "2026-12-30", "harga": 0}],
               "kode": "1501", "wilayah": "Kab. Kerinci"},
              {"daftarHarga": [{"date": "2026-12-31", "harga": 30001}, {"date": "2026-12-30", "harga": -5}],
               "kode": "1502", "wilayah": "Kab. Merangin"},
              {"daftarHarga": [{"date": "2026-12-31", "harga": 30001}],
               "kode": "1503", "wilayah": "Kab. Sarolangun"}
            ]}""";

    record Seen(String method, String path, String query, String contentType, String userAgent, String body) {}

    final List<Seen> requests = new CopyOnWriteArrayList<>();
    volatile int status = 200;
    volatile String body;
    volatile long delayMillis;
    private final HttpServer server;

    MarketPriceFeedServer(String body) throws IOException {
        this.body = body;
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(Executors.newCachedThreadPool(r -> {
            Thread thread = new Thread(r);
            thread.setDaemon(true);
            return thread;
        }));
        server.createContext("/", exchange -> {
            requests.add(new Seen(exchange.getRequestMethod(), exchange.getRequestURI().getPath(),
                    exchange.getRequestURI().getQuery(), exchange.getRequestHeaders().getFirst("Content-Type"),
                    exchange.getRequestHeaders().getFirst("User-Agent"),
                    new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
            if (delayMillis > 0) {
                try {
                    Thread.sleep(delayMillis);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            byte[] out = this.body.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, out.length);
            try (OutputStream stream = exchange.getResponseBody()) {
                stream.write(out);
            }
        });
        server.start();
    }

    String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
