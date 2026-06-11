import java.util.*;

public class Bench {
    public static void main(String[] args) {
        for (String policy : List.of("lru", "lfu")) {
            run(policy, 100000, false);
            run(policy, 500000, true);
        }
    }

    private static void run(String policy, int size, boolean report) {
        Cache cache = new Cache(128 * 1024, policy);
        String[] keys = new String[16384];
        for (int i = 0; i < keys.length; i++) keys[i] = Integer.toString(i + 100000);
        String payload = "x".repeat(58);
        Random rng = new Random(42);
        long[] latency = new long[size];
        long start = System.nanoTime();
        for (int i = 0; i < size; i++) {
            int index = i % 10000 < 7000 ? rng.nextInt(1024) : i % keys.length;
            long before = System.nanoTime();
            if (cache.get(keys[index]) == null) cache.put(keys[index], payload, 0);
            latency[i] = System.nanoTime() - before;
        }
        long elapsed = System.nanoTime() - start;
        if (!report) return;
        Arrays.sort(latency);
        System.out.printf(Locale.ROOT, "%s %.0f ops/s p50=%dns p99=%dns %s%n", policy,
                size * 1e9 / elapsed, latency[size / 2], latency[size * 99 / 100], cache.info());
    }
}
