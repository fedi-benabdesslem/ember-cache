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
    private long expired, used, sequence, hits, misses, evictions;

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
        purge();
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
        schedule(next);
    }

    synchronized String get(String key) {
        purge();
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
        purge();
        return "keys=" + items.size() + " bytes=" + used + " hits=" + hits
                + " expired=" + expired + " misses=" + misses + " evicted=" + evictions;
    }

    private record Timer(String key, long deadline) {}
    private final PriorityQueue<Timer> timers = new PriorityQueue<>(Comparator.comparingLong(Timer::deadline));

    private void schedule(Item item) {
        if (item.deadline() > 0) timers.add(new Timer(item.key(), item.deadline()));
        if (timers.size() > 2L * items.size() + 256) {
            timers.clear();
            for (Item entry : items.values()) {
                if (entry.deadline() > 0) timers.add(new Timer(entry.key(), entry.deadline()));
            }
        }
    }

    synchronized void purge() {
        long now = System.currentTimeMillis();
        while (!timers.isEmpty() && timers.peek().deadline() <= now) {
            Timer timer = timers.remove();
            Item item = items.get(timer.key());
            if (item != null && item.deadline() == timer.deadline()) {
                delete(timer.key());
                expired++;
            }
        }
    }

    synchronized boolean expire(String key, long deadline) {
        purge();
        Item old = items.get(key);
        if (old == null) return false;
        Item next = new Item(key, old.value(), deadline, old.hits(), old.order());
        replace(old, next);
        schedule(next);
        return true;
    }

    synchronized long ttl(String key) {
        purge();
        Item item = items.get(key);
        if (item == null) return -2;
        return item.deadline() == 0 ? -1 : Math.max(0, item.deadline() - System.currentTimeMillis());
    }

    synchronized List<Item> snapshot() {
        purge();
        return List.copyOf(victims);
    }

    synchronized void restore(Item item) {
        if (item.deadline() != 0 && item.deadline() <= System.currentTimeMillis()) return;
        if (item.bytes() > limit) return;
        put(item.key(), item.value(), item.deadline());
        Item added = items.get(item.key());
        replace(added, new Item(item.key(), item.value(), item.deadline(), item.hits(), added.order()));
    }
}
