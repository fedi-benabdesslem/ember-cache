import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

public class Wire {
    record Instance(Process process, int port) implements AutoCloseable {
        public void close() {
            process.destroyForcibly();
            process.onExit().orTimeout(5, TimeUnit.SECONDS).join();
        }
    }

    static Instance start(Path dir) throws Exception {
        var builder = new ProcessBuilder("java", "-Xmx128m", "-cp", Path.of("out").toAbsolutePath().toString(), "Ember");
        builder.directory(dir.toFile()).redirectError(ProcessBuilder.Redirect.INHERIT);
        builder.environment().putAll(Map.of("PORT", "0", "BIND", "127.0.0.1", "EMBER_TOKEN", "local",
                "POLICY", "lfu", "BYTES", "1048576", "MAX_KEYS", "10000"));
        Process p = builder.start();
        try {
            String address = p.inputReader().readLine();
            return new Instance(p, Integer.parseInt(address.substring(address.lastIndexOf(':') + 1)));
        } catch (Exception e) {
            p.destroyForcibly();
            throw e;
        }
    }

    static class Client implements Closeable {
        final Socket socket;
        final BufferedReader in;

        Client(int port) throws IOException {
            socket = new Socket("127.0.0.1", port);
            socket.setSoTimeout(10000);
            socket.setTcpNoDelay(true);
            in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
        }

        String ask(String command) throws IOException {
            socket.getOutputStream().write((command + "\n").getBytes(StandardCharsets.UTF_8));
            return in.readLine();
        }

        void login() throws IOException {
            assert "OK".equals(ask("AUTH local"));
        }

        public void close() throws IOException {
            socket.close();
        }
    }

    public static void main(String[] args) throws Exception {
        Path dir = Files.createTempDirectory("wire");
        try {
            try (var instance = start(dir)) {
                int port = instance.port();
                try (var bad = new Client(port)) {
                    assert bad.ask("INFO").equals("ERR unauthorized");
                    assert bad.in.readLine() == null;
                }
                try (var bad = new Client(port)) {
                    bad.login();
                    assert bad.ask("x".repeat(65537)) == null;
                }
                try (var c = new Client(port)) {
                    c.login();
                    assert c.ask("SET x").startsWith("ERR");
                    assert c.ask("SET x café\r\nGET x\nSAVE").equals("OK");
                    assert c.in.readLine().equals("VALUE café");
                    assert c.in.readLine().equals("OK");
                }
                if (args.length > 0) load(port, Integer.parseInt(args[0]));
            }
            try (var instance = start(dir); var c = new Client(instance.port())) {
                c.login();
                assert c.ask("GET x").equals("VALUE café");
            }
        } finally {
            try (var paths = Files.walk(dir)) {
                for (Path p : paths.sorted(Comparator.reverseOrder()).toList()) Files.delete(p);
            }
        }
        System.out.println("wire + snapshot restart passed");
    }

    static void load(int port, int seconds) throws Exception {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds);
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<Long>> results = new ArrayList<>();
            for (int i = 0; i < 16; i++) {
                int id = i;
                results.add(pool.submit(() -> {
                    long count = 0;
                    try (var c = new Client(port)) {
                        c.login();
                        while (System.nanoTime() < end) {
                            String k = id + "-" + (count % 256);
                            String v = "v" + count;
                            assert c.ask("SETEX " + k + " 30 " + v + "\nGET " + k).equals("OK");
                            assert ("VALUE " + v).equals(c.in.readLine());
                            count++;
                        }
                    }
                    return count;
                }));
            }
            long count = 0;
            for (var f : results) count += f.get();
            try (var c = new Client(port)) {
                c.login();
                System.out.printf("%d pairs in %ds, %s%n", count, seconds, c.ask("INFO"));
            }
        }
    }
}
