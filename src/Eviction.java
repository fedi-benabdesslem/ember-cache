import java.util.*;

final class Eviction {
    private final boolean countHits;
    private final TreeMap<Long, LinkedHashSet<String>> buckets = new TreeMap<>();

    Eviction(String policy) {
        countHits = switch (policy) {
            case "lru" -> false;
            case "lfu" -> true;
            default -> throw new IllegalArgumentException("expected lru or lfu");
        };
    }

    private long rank(Cache.Item item) {
        return countHits ? item.hits() : 0;
    }

    void add(Cache.Item item) {
        buckets.computeIfAbsent(rank(item), k -> new LinkedHashSet<>()).add(item.key());
    }

    void remove(Cache.Item item) {
        var bucket = buckets.get(rank(item));
        bucket.remove(item.key());
        if (bucket.isEmpty()) buckets.remove(rank(item));
    }

    String first() {
        return buckets.firstEntry().getValue().getFirst();
    }

    List<Cache.Item> ordered(Map<String, Cache.Item> entries) {
        List<Cache.Item> result = new ArrayList<>(entries.size());
        for (var bucket : buckets.values()) {
            for (String key : bucket) result.add(entries.get(key));
        }
        return result;
    }
}
