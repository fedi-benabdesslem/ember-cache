import java.nio.charset.StandardCharsets;
import java.util.*;

final class Cache {
    record Item(String key, String value, long deadline, long hits) {
        long bytes() {
            return key.getBytes(StandardCharsets.UTF_8).length + value.getBytes(StandardCharsets.UTF_8).length;
        }
    }

    private final long limit;
    private final java.util.function.LongSupplier clock;
    private final Map<String, Eviction.Entry> items = new HashMap<>();
    private final Deadlines timers = new Deadlines();
    private final Eviction victims;
    private final int maxKeys;
    private long expired, used, hits, misses, evictions;

    Cache(long limit, String policy) {
        this(limit, policy, System::currentTimeMillis);
    }

    Cache(long limit, String policy, java.util.function.LongSupplier clock) {
        this(limit, policy, clock, 250000);
    }

    Cache(long limit, String policy, java.util.function.LongSupplier clock, int maxKeys) {
        if (limit < 1 || maxKeys < 1) throw new IllegalArgumentException("invalid capacity");
        this.clock = clock;
        this.limit = limit;
        this.maxKeys = maxKeys;
        victims = new Eviction(policy, limit, maxKeys);
    }

    synchronized void put(String key, String value, long deadline) {
        purge();
        insert(new Eviction.Entry(new Item(key, value, deadline, 1)));
    }

    private void insert(Eviction.Entry next) {
        if (next.bytes > limit) throw new IllegalArgumentException("entry too large");
        remove(next.key);
        while (used > limit - next.bytes || items.size() >= maxKeys) {
            remove(victims.first());
            evictions++;
        }
        items.put(next.key, next);
        victims.add(next);
        used += next.bytes;
        timers.add(next);
    }

    synchronized boolean conditional(String key, String expected, String value, long deadline) {
        purge();
        var entry = items.get(key);
        if (!Objects.equals(expected, entry == null ? null : entry.value)) return false;
        insert(new Eviction.Entry(new Item(key, value, deadline, 1)));
        return true;
    }

    synchronized String get(String key) {
        purge();
        var entry = items.get(key);
        if (entry == null) {
            misses++;
            return null;
        }
        hits++;
        victims.hit(entry);
        return entry.value;
    }

    synchronized boolean delete(String key) {
        purge();
        return remove(key);
    }

    private boolean remove(String key) {
        var old = items.remove(key);
        if (old == null) return false;
        victims.remove(old);
        timers.remove(old);
        used -= old.bytes;
        return true;
    }

    synchronized String info() {
        purge();
        return "keys=" + items.size() + " bytes=" + used + " hits=" + hits + " timers=" + timers.size()
                + " expired=" + expired + " misses=" + misses + " evicted=" + evictions;
    }

    synchronized void purge() {
        if (timers.size() == 0) return;
        long now = clock.getAsLong();
        while (timers.first() != null && timers.first().deadline <= now) {
            remove(timers.first().key);
            expired++;
        }
    }

    synchronized boolean expire(String key, long deadline) {
        purge();
        var e = items.get(key);
        if (e == null) return false;
        timers.remove(e);
        e.deadline = deadline;
        timers.add(e);
        return true;
    }

    synchronized long ttl(String key) {
        purge();
        var item = items.get(key);
        if (item == null) return -2;
        return item.deadline == 0 ? -1 : Math.max(0, item.deadline - clock.getAsLong());
    }

    int maxKeys() { return maxKeys; }
    long maxBytes() { return limit; }

    synchronized List<Item> snapshot() {
        purge();
        return victims.ordered(items.size());
    }

    synchronized void restore(List<Item> entries) {
        if (!items.isEmpty()) throw new IllegalStateException("restore needs empty cache");
        if (victims.lfu) entries.sort(Comparator.comparingLong(Item::hits));
        long now = clock.getAsLong();
        for (Item item : entries) {
            if (item.deadline() != 0 && item.deadline() <= now) continue;
            var e = new Eviction.Entry(item);
            if (e.bytes <= limit) insert(e);
        }
    }
}
