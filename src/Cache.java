import java.nio.charset.StandardCharsets;
import java.util.*;

final class Cache {
    record Item(String key, String value, long deadline, long hits, long order) {
        long bytes() {
            return key.getBytes(StandardCharsets.UTF_8).length + value.getBytes(StandardCharsets.UTF_8).length;
        }
    }

    private final long limit;
    private final Map<String, Item> items = new HashMap<>();
    private final NavigableSet<Item> victims;
    private long used, sequence, hits, misses, evictions;

    Cache(long limit, String policy) {
        if (limit < 1) throw new IllegalArgumentException("invalid byte limit");
        this.limit = limit;
        Comparator<Item> recent = Comparator.comparingLong(Item::order);
        victims = new TreeSet<>(switch (policy) {
            case "lru" -> recent;
            case "lfu" -> Comparator.comparingLong(Item::hits).thenComparing(recent);
            default -> throw new IllegalArgumentException("expected lru or lfu");
        });
    }

    synchronized void put(String key, String value, long deadline) {
        Item next = new Item(key, value, deadline, 1, ++sequence);
        long size = next.bytes();
        if (size > limit) throw new IllegalArgumentException("entry too large");
        delete(key);
        while (used + size > limit) {
            delete(victims.first().key());
            evictions++;
        }
        items.put(key, next);
        victims.add(next);
        used += size;
    }

    synchronized String get(String key) {
        Item old = items.get(key);
        if (old == null) {
            misses++;
            return null;
        }
        hits++;
        replace(old, new Item(key, old.value(), old.deadline(), old.hits() + 1, ++sequence));
        return old.value();
    }

    private void replace(Item old, Item next) {
        victims.remove(old);
        victims.add(next);
        items.put(next.key(), next);
    }

    synchronized boolean delete(String key) {
        Item old = items.remove(key);
        if (old == null) return false;
        victims.remove(old);
        used -= old.bytes();
        return true;
    }

    synchronized String info() {
        return "keys=" + items.size() + " bytes=" + used + " hits=" + hits
                + " misses=" + misses + " evicted=" + evictions;
    }
}
