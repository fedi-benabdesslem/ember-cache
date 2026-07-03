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

        Bucket nextOrSelf(long target) {
            return rank == target ? this : next(target);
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

    private final boolean segmented;
    private final long protectedLimit;
    private final int protectedKeys;
    private long protectedBytes;
    private int protectedCount;

    Eviction(String policy, long limit, int maxKeys) {
        segmented = policy.equals("slru");
        protectedLimit = limit / 4 * 3;
        protectedKeys = maxKeys - Math.max(1, maxKeys / 4);
        root.higher = root.lower = root;
        lfu = switch (policy) {
            case "lru", "slru" -> false;
            case "lfu" -> true;
            default -> throw new IllegalArgumentException("expected lru, lfu or slru");
        };
    }

    void add(Entry e) {
        if (segmented && e.hits >= 2) {
            root.lower.nextOrSelf(2).link(e);
            protect(e);
        } else if (!lfu || e.hits == 1) root.next(1).link(e);
        else if (root.lower.rank == e.hits) root.lower.link(e);
        else root.lower.next(e.hits).link(e);
    }

    private void protect(Entry e) {
        protectedBytes += e.bytes;
        protectedCount++;
        while (protectedBytes > protectedLimit || protectedCount > protectedKeys) {
            Entry demoted = root.lower.oldest;
            remove(demoted);
            root.next(1).link(demoted);
        }
    }

    void hit(Entry e) {
        Bucket b = e.bucket;
        if (e.hits < Long.MAX_VALUE) e.hits++;
        if (segmented && b.rank == 1) {
            b.unlink(e);
            root.lower.nextOrSelf(2).link(e);
            protect(e);
        } else if (!lfu || b.rank == e.hits) {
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
        if (segmented && e.bucket.rank == 2) {
            protectedBytes -= e.bytes;
            protectedCount--;
        }
        e.bucket.unlink(e);
    }

    String first() {
        return root.higher.oldest.key;
    }

    List<Cache.Item> ordered(int size) {
        var result = new ArrayList<Cache.Item>(size);
        for (Bucket b = root.higher; b != root; b = b.higher)
            for (Entry e = b.oldest; e != null; e = e.after)
                result.add(new Cache.Item(e.key, e.value, e.deadline, segmented ? b.rank : e.hits));
        return result;
    }
}
