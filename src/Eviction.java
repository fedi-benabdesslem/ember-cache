import java.util.*;

final class Eviction {
    static final class Entry {
        final String key, value;
        final long bytes;
        long deadline, hits;
        Entry before, after;
        int slot = -1;
        Bucket bucket;

        Entry(Cache.Item item) {
            key = item.key();
            value = item.value();
            bytes = item.bytes();
            deadline = item.deadline();
            hits = item.hits();
        }
    }

    private static final class Bucket {
        long rank;
        Bucket lower, higher;
        Entry oldest, newest;

        void link(Entry entry) {
            entry.bucket = this;
            entry.before = newest;
            entry.after = null;
            if (newest == null) oldest = entry;
            else newest.after = entry;
            newest = entry;
        }

        void unlink(Entry entry) {
            if (entry.before == null) oldest = entry.after;
            else entry.before.after = entry.after;
            if (entry.after == null) newest = entry.before;
            else entry.after.before = entry.before;
            if (oldest == null) {
                lower.higher = higher;
                higher.lower = lower;
            }
        }

        Bucket next(long target) {
            if (higher.rank == target) return higher;
            Bucket b = new Bucket();
            b.rank = target;
            b.lower = this;
            b.higher = higher;
            higher.lower = b;
            higher = b;
            return b;
        }
    }

    private final Bucket root = new Bucket();
    final boolean lfu;

    Eviction(String policy) {
        root.higher = root.lower = root;
        lfu = switch (policy) {
            case "lru" -> false;
            case "lfu" -> true;
            default -> throw new IllegalArgumentException("expected lru or lfu");
        };
    }

    void add(Entry e) {
        if (!lfu || e.hits == 1) root.next(1).link(e);
        else if (root.lower.rank == e.hits) root.lower.link(e);
        else root.lower.next(e.hits).link(e);
    }

    void hit(Entry e) {
        Bucket b = e.bucket;
        if (e.hits < Long.MAX_VALUE) e.hits++;
        if (!lfu || b.rank == e.hits) {
            if (b.newest == e) return;
            b.unlink(e);
            b.link(e);
        } else if (b.oldest == b.newest && b.higher.rank != e.hits) {
            b.rank = e.hits;
        } else {
            Bucket dest = b.next(e.hits);
            b.unlink(e);
            dest.link(e);
        }
    }

    void remove(Entry e) {
        e.bucket.unlink(e);
    }

    String first() {
        return root.higher.oldest.key;
    }

    List<Cache.Item> ordered(int size) {
        var result = new ArrayList<Cache.Item>(size);
        for (Bucket b = root.higher; b != root; b = b.higher)
            for (Entry e = b.oldest; e != null; e = e.after)
                result.add(new Cache.Item(e.key, e.value, e.deadline, e.hits));
        return result;
    }
}
