import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;

public class Suite {
    record Expected(String key, String value, long deadline, long hits, long order) {
        int bytes() {
            return (key + value).getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
        }
    }
    public static void main(String[] args) throws Exception {
        for (String policy : List.of("lru", "lfu")) {
            model(policy);
            snapshots(policy);
            contention(policy);
        }
        segments();
        System.out.println("cache checks passed");
    }

    static void segments() {
        var cache = new Cache(8, "slru", () -> 100, 4);
        for (String key : List.of("a", "b", "c", "d")) {
            cache.put(key, "x", 0);
            cache.get(key);
        }
        cache.put("e", "x", 0);
        assert cache.get("a") == null;
        for (int i = 0; i < 100; i++) cache.put("s", "x", 0);
        var copy = new Cache(8, "slru", () -> 100, 4);
        copy.restore(cache.snapshot());
        for (var c : List.of(cache, copy)) {
            c.put("t", "x", 0);
            assert c.get("s") == null;
            assert c.get("b").equals("x");
            c.put("y", "1234567", 0);
            assert c.get("y").equals("1234567");
            assert c.snapshot().size() == 1;
        }
    }

    static void model(String policy) {
        AtomicLong time = new AtomicLong(100);
        Cache cache = new Cache(32, policy, time::get);
        Map<String, Expected> ref = new HashMap<>();
        var order = Comparator.comparingLong(Expected::order);
        if (policy.equals("lfu")) order = Comparator.comparingLong(Expected::hits).thenComparing(order);
        Random rand = new Random(71203);
        for (long i = 1; i <= 50000; i++) {
            long now = time.addAndGet(rand.nextInt(3));
            ref.values().removeIf(e -> e.deadline() > 0 && e.deadline() <= now);
            String key = "k" + rand.nextInt(12);
            var old = ref.get(key);
            long deadline = now + 1 + rand.nextInt(120);
            switch (rand.nextInt(8)) {
                case 0, 1, 2 -> {
                    String value = rand.nextBoolean() ? "ç" : "x";
                    if (i % 2 == 0) deadline = 0;
                    ref.remove(key);
                    var item = new Expected(key, value, deadline, 1, i);
                    while (ref.values().stream().mapToLong(Expected::bytes).sum() + item.bytes() > 32)
                        ref.remove(Collections.min(ref.values(), order).key());
                    ref.put(key, item);
                    cache.put(key, value, deadline);
                }
                case 3 -> { assert cache.delete(key) == (ref.remove(key) != null); }
                case 4 -> {
                    assert cache.expire(key, deadline) == (old != null);
                    if (old != null) ref.put(key, new Expected(key, old.value(), deadline, old.hits(), old.order()));
                }
                default -> {
                    assert Objects.equals(cache.get(key), old == null ? null : old.value());
                    if (old != null) ref.put(key, new Expected(key, old.value(), old.deadline(), old.hits()+1, i));
                }
            }
            var actual = cache.snapshot();
            assert actual.size() == ref.size() : i;
            int n = 0;
            for (var expected : ref.values().stream().sorted(order).toList()) {
                var entry = actual.get(n++);
                assert entry.key().equals(expected.key()) && entry.value().equals(expected.value())
                        && entry.hits() == expected.hits() && entry.deadline() == expected.deadline() : i;
            }
        }
        cache = new Cache(100, policy, time::get, 2);
        cache.put("k", "v", 0);
        for (int t = 1; t <= 10000; t++) cache.expire("k", time.get()+t);
        assert cache.info().contains("timers=1 ");
        cache.delete("k");
        assert cache.info().contains("timers=0 ");
        cache = new Cache(32, policy);
        cache.put("x", "ok", 0);
        try {
            cache.put("x", "a".repeat(32), 0);
            throw new AssertionError();
        } catch (IllegalArgumentException expected) {
            assert "ok".equals(cache.get("x"));
        }
    }

    static void snapshots(String policy) throws IOException {
        var cache = new Cache(100, policy, () -> 1);
        cache.put("é", "🙂", 5);
        cache.put("ab", "v", 0);
        cache.get("ab");
        var dir = Files.createTempDirectory("ember");
        var file = dir.resolve("saved");
        var snapshot = new Snapshot(file);
        snapshot.write(cache);
        Cache next = new Cache(100, policy, () -> 5);
        snapshot.load(next);
        assert next.get("é") == null && next.snapshot().getFirst().hits() == 2;
        try {
            snapshot.load(new Cache(1, policy));
            throw new AssertionError("restore above budget");
        } catch (IOException expected) {
            assert Files.exists(file);
        }
        byte[] bytes = Files.readAllBytes(file);
        bytes[bytes.length - 5] ^= 1;
        Files.write(file, bytes);
        var empty = new Cache(100, policy);
        try {
            snapshot.load(empty);
            throw new AssertionError("accepted corrupt data");
        } catch (IOException expected) {
            assert empty.snapshot().isEmpty();
            Files.delete(file);
            Files.delete(dir);
        }
    }

    static void contention(String policy) throws Exception {
        var fill = new Cache(2048, policy);
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var claims = new ArrayList<Future<Boolean>>();
            for (int i = 0; i < 64; i++)
                claims.add(pool.submit(() -> Ember.execute(fill, "ADD a 60 token").equals("1")));
            int winners = 0;
            for (var f : claims) if (f.get()) winners++;
            assert winners == 1;
            assert Ember.execute(fill, "SWAP a old 10 stale").equals("0");
            assert Ember.execute(fill, "SWAP a token 10 filled value").equals("1");
            assert fill.get("a").equals("filled value");
        }
        Cache cache = new Cache(2048, policy);
        cache.put("shared", "value", 0);
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<?>> readers = new ArrayList<>();
            for (int i = 0; i < 32; i++) readers.add(pool.submit(() -> {
                for (int n = 0; n < 2000; n++) assert cache.get("shared").equals("value");
            }));
            for (var reader : readers) reader.get();
        }
        assert cache.snapshot().getFirst().hits() == 64001;
    }
}
