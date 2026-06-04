import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;

final class Server {
    private final Cache cache;
    private final Semaphore slots = new Semaphore(256);

    Server(Cache cache) {
        this.cache = cache;
    }

    void run() throws IOException {
        int port = Integer.parseInt(System.getenv().getOrDefault("PORT", "6380"));
        String host = System.getenv().getOrDefault("BIND", "127.0.0.1");
        try (ServerSocket listener = new ServerSocket(port, 128, InetAddress.getByName(host))) {
            System.out.println("ember " + listener.getLocalSocketAddress());
            for (;;) {
                Socket client = listener.accept();
                if (slots.tryAcquire()) Thread.startVirtualThread(() -> serve(client));
                else client.close();
            }
        }
    }

    private void serve(Socket socket) {
        try (socket) {
            socket.setSoTimeout(60000);
            socket.setTcpNoDelay(true);
            var input = new BufferedInputStream(socket.getInputStream());
            var buffer = new ByteArrayOutputStream();
            for (int c; (c = input.read()) >= 0;) {
                if (c == '\n') {
                    String line = buffer.toString(StandardCharsets.UTF_8);
                    if (line.endsWith("\r")) line = line.substring(0, line.length() - 1);
                    String result = Ember.execute(cache, line);
                    socket.getOutputStream().write((result + "\n").getBytes(StandardCharsets.UTF_8));
                    buffer.reset();
                } else {
                    if (buffer.size() >= 65536) return;
                    buffer.write(c);
                }
            }
        } catch (IOException ignored) {
        } finally {
            slots.release();
        }
    }
}
