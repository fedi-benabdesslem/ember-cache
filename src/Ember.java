import java.util.Locale;

public class Ember {
    private static final Snapshot snapshot = new Snapshot(java.nio.file.Path.of("data/cache.gz"));
    private static long deadline(String seconds) {
        long n = Long.parseLong(seconds);
        if (n < 1 || n > 315360000) throw new IllegalArgumentException("invalid ttl");
        return System.currentTimeMillis() + n * 1000;
    }

    static String command(Cache cache, String line) {
        String[] args = line.split(" ", 3);
        return switch (args[0].toUpperCase(Locale.ROOT)) {
            case "SET" -> {
                cache.put(args[1], args[2], 0);
                yield "OK";
            }
            case "ADD" -> {
                String[] parts = args[2].split(" ", 2);
                yield cache.conditional(args[1], null, parts[1], deadline(parts[0])) ? "1" : "0";
            }
            case "SWAP" -> {
                String[] parts = args[2].split(" ", 3);
                yield cache.conditional(args[1], parts[0], parts[2], deadline(parts[1])) ? "1" : "0";
            }
            case "SETEX" -> {
                String[] fields = args[2].split(" ", 2);
                cache.put(args[1], fields[1], deadline(fields[0]));
                yield "OK";
            }
            case "EXPIRE" -> cache.expire(args[1], deadline(args[2])) ? "1" : "0";
            case "PTTL" -> Long.toString(cache.ttl(args[1]));
            case "GET" -> {
                String value = cache.get(args[1]);
                yield value == null ? "MISS" : "VALUE " + value;
            }
            case "DEL" -> cache.delete(args[1]) ? "1" : "0";
            case "INFO" -> cache.info();
            default -> "ERR unknown command";
        };
    }

    static String execute(Cache cache, String line) {
        if (line.equalsIgnoreCase("SAVE")) {
            try {
                snapshot.write(cache);
                return "OK";
            } catch (java.io.IOException e) {
                System.err.println(e);
                return "ERR snapshot failed";
            }
        }
        String[] fields = line.split(" ", 3);
        String op = fields[0].toUpperCase(Locale.ROOT);
        if (fields.length == 3 && (op.equals("GET") || op.equals("DEL") || op.equals("PTTL")))
            return "ERR extra arguments";
        if (op.equals("INFO") && fields.length != 1) return "ERR extra arguments";
        if (!op.equals("INFO") && (fields.length < 2 || fields[1].isBlank() || fields[1].length() > 256))
            return "ERR invalid key";
        try {
            return command(cache, line);
        } catch (IndexOutOfBoundsException | IllegalArgumentException e) {
            return "ERR invalid arguments or size";
        }
    }

    public static void main(String[] args) throws Exception {
        Cache cache = new Cache(Long.parseLong(System.getenv().getOrDefault("BYTES", "16777216")),
                System.getenv().getOrDefault("POLICY", "lru"), System::currentTimeMillis,
                Integer.parseInt(System.getenv().getOrDefault("MAX_KEYS", "250000")));
        try (var channel = snapshot.openLock(); var lock = channel.tryLock()) {
            if (lock == null) throw new java.io.IOException("cache directory already in use");
            snapshot.load(cache);
            Thread.startVirtualThread(() -> sweep(cache));
            new Server(cache).run();
        }
    }

    private static void sweep(Cache cache) {
        try {
            while (!Thread.currentThread().isInterrupted()) {
                Thread.sleep(250);
                cache.purge();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
