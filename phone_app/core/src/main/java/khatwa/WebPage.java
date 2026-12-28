package khatwa;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * A small web server inside the phone. A laptop on the same Wi-Fi opens the page and sees the session live.
 * Nothing is sent to the internet, and the live data needs the code shown on the phone.
 */
public final class WebPage {
    public interface Files { InputStream open(String name) throws IOException; }

    private final Session session;
    private final Files files;
    private final String code;
    private final ServerSocket server;
    private final ExecutorService workers = Executors.newFixedThreadPool(8);

    public WebPage(Session session, Files files, String code, int port) throws IOException {
        this.session = session;
        this.files = files;
        this.code = code;
        server = new ServerSocket(port);
        Thread thread = new Thread(this::accept, "web page");
        thread.setDaemon(true);
        thread.start();
    }

    public void close() {
        try { server.close(); } catch (IOException ignored) { /* already closed */ }
        workers.shutdownNow();
    }

    private void accept() {
        while (!server.isClosed()) {
            try {
                Socket socket = server.accept();
                workers.execute(() -> answer(socket));
            } catch (IOException | java.util.concurrent.RejectedExecutionException stopped) {
                if (server.isClosed()) return;
            }
        }
    }

    private void answer(Socket socket) {
        try (Socket open = socket) {
            open.setSoTimeout(5000);
            open.setTcpNoDelay(true);
            BufferedReader in = new BufferedReader(new InputStreamReader(open.getInputStream(), StandardCharsets.US_ASCII));
            String[] request = String.valueOf(in.readLine()).split(" ");
            OutputStream out = open.getOutputStream();
            if (request.length < 2 || !request[0].equals("GET")) { send(out, "405 Not allowed", "text/plain", new byte[0]); return; }
            String path = request[1].split("\\?")[0], query = request[1].contains("?") ? request[1].substring(request[1].indexOf('?') + 1) : "";
            if (path.equals("/live") || path.equals("/choose")) {
                if (!query.equals("code=" + code) && !(path.equals("/choose") && query.startsWith("code=" + code + "&exercise="))) {
                    Thread.sleep(500);      // makes guessing slow
                    send(out, "403 Wrong code", "text/plain", "Wrong code".getBytes(StandardCharsets.UTF_8));
                    return;
                }
                if (path.equals("/live")) { stream(out); return; }
                boolean known = session.choose(query.substring(query.lastIndexOf('=') + 1));
                send(out, known ? "200 OK" : "400 Unknown exercise", "text/plain", new byte[0]);
                return;
            }
            String name = path.equals("/") ? "live.html" : path.substring(1);
            if (!name.matches("(assets/)?[A-Za-z0-9_.-]+") || name.contains("..") || name.equals("model.bin")) {
                send(out, "404 Not found", "text/plain", new byte[0]);
                return;
            }
            try (InputStream file = files.open(name)) {
                send(out, "200 OK", type(name), readAll(file));
            } catch (IOException missing) {
                send(out, "404 Not found", "text/plain", new byte[0]);
            }
        } catch (IOException | InterruptedException closed) {
            // The browser closed the page. Nothing to do.
        }
    }

    /** Sends the newest state ten times a second for as long as the page is open. */
    private void stream(OutputStream out) throws IOException, InterruptedException {
        out.write(("HTTP/1.1 200 OK\r\nContent-Type: text/event-stream\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        long seen = 0;
        while (!server.isClosed()) {
            String state = session.json(seen);
            seen = Long.parseLong(state.replaceFirst(".*?\"count\":(\\d+).*", "$1"));
            out.write(("data: " + state + "\n\n").getBytes(StandardCharsets.UTF_8));
            out.flush();
            Thread.sleep(100);
        }
    }

    private static void send(OutputStream out, String status, String type, byte[] body) throws IOException {
        out.write(("HTTP/1.1 " + status + "\r\nContent-Type: " + type + "\r\nContent-Length: " + body.length
            + "\r\nX-Content-Type-Options: nosniff\r\nReferrer-Policy: no-referrer\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        out.write(body);
        out.flush();
    }

    private static String type(String name) {
        if (name.endsWith(".html")) return "text/html; charset=utf-8";
        if (name.endsWith(".js")) return "text/javascript; charset=utf-8";
        if (name.endsWith(".css")) return "text/css; charset=utf-8";
        if (name.endsWith(".svg")) return "image/svg+xml";
        if (name.endsWith(".woff2")) return "font/woff2";
        return "application/octet-stream";
    }

    private static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream all = new ByteArrayOutputStream();
        byte[] part = new byte[1 << 14];
        for (int n = in.read(part); n >= 0; n = in.read(part)) all.write(part, 0, n);
        return all.toByteArray();
    }
}
