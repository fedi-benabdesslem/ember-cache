import java.util.*;

public class Trace {
    public static void main(String[] args) {
        int phase = 100000;
        for (String policy : List.of("lru", "lfu", "slru")) {
            Cache cache = new Cache(2048 * 64, policy);
            Random random = new Random(617);
            String payload = "v".repeat(58);
            for (int window = 0; window < 5; window++) {
                int hits = 0;
                for (int i = 0; i < phase; i++) {
                    int key = i % 10000 < 7000 ? random.nextInt(1250) + 1250 * window : 50000 + i;
                    String name = Integer.toString(100000 + key);
                    if (cache.get(name) == null) cache.put(name, payload, 0);
                    else hits++;
                }
                System.out.printf(Locale.ROOT, "%s phase %d %.2f%% hits%n", policy, window, hits * 100.0 / phase);
            }
        }
    }
}
