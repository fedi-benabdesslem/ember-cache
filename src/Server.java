import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;

final class Server {
    private final Cache cache;
    private final String token = System.getenv().getOrDefault("EMBER_TOKEN", "");
    private final Semaphore slots = new Semaphore(256);

    private static final class Progress {
        volatile long lastReply = System.nanoTime();
    }

    private final ConcurrentHashMap<Socket, Progress> active = new ConcurrentHashMap<>();

    private void closeStalled() {
        long now = System.nanoTime();
        active.forEach((socket, progress) -> {
            if (now - progress.lastReply > TimeUnit.SECONDS.toNanos(60)) {
                try {
                    socket.close();
                } catch (IOException ignored) {
                }
            }
        });
    }

    Server(Cache cache) {
        this.cache = cache;
    }

    void run() throws IOException {
        int port = Integer.parseInt(System.getenv().getOrDefault("PORT", "6380"));
        String host = System.getenv().getOrDefault("BIND", "127.0.0.1");
        try (var watchdog = Executors.newSingleThreadScheduledExecutor();
             ServerSocket listener = new ServerSocket(port, 128, InetAddress.getByName(host))) {
            watchdog.scheduleWithFixedDelay(this::closeStalled, 5, 5, TimeUnit.SECONDS);
            System.out.println("ember " + listener.getLocalSocketAddress());
            for (;;) {
                Socket client = listener.accept();
                if (slots.tryAcquire()) Thread.startVirtualThread(() -> serve(client));
                else client.close();
            }
        }
    }

    private void serve(Socket socket) {
        Progress progress = new Progress();
        active.put(socket, progress);
        try (socket) {
            socket.setSoTimeout(60000);
            socket.setTcpNoDelay(true);
            var input = new BufferedInputStream(socket.getInputStream());
            var output = new BufferedOutputStream(socket.getOutputStream());
            var decoder = StandardCharsets.UTF_8.newDecoder();
            var frame = java.nio.ByteBuffer.allocate(65536);
            boolean authorized = token.isEmpty();
            for (int c; (c = input.read()) >= 0;) {
                if (c == '\n') {
                    frame.flip();
                    String line = decoder.decode(frame).toString();
                    frame.clear();
                    if (line.endsWith("\r")) line = line.substring(0, line.length() - 1);
                    if (line.indexOf('\r') >= 0 || line.indexOf(0) >= 0) return;
                    String result;
                    if (!authorized) {
                        authorized = java.security.MessageDigest.isEqual(
                                ("AUTH " + token).getBytes(StandardCharsets.UTF_8), line.getBytes(StandardCharsets.UTF_8));
                        result = authorized ? "OK" : "ERR unauthorized";
                    } else {
                        result = Ember.execute(cache, line);
                    }
                    output.write(result.getBytes(StandardCharsets.UTF_8));
                    output.write('\n');
                    output.flush();
                    progress.lastReply = System.nanoTime();
                    if (!authorized) return;
                } else {
                    if (!frame.hasRemaining()) return;
                    frame.put((byte) c);
                }
            }
        } catch (IOException ignored) {
        } finally {
            active.remove(socket);
            slots.release();
        }
    }
}
