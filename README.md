# Ember

JDK 21+, make. Run from this directory.

    POLICY=lfu BYTES=16777216 make run
    nc localhost 6380

    SET a hello world
    GET a
    SETEX b 60 temporary
    EXPIRE a 10
    PTTL a
    DEL b
    INFO
    SAVE

One UTF-8 line per request and reply. GET returns VALUE followed by a space and the value, or MISS.
Expiry arguments are seconds. PTTL returns milliseconds, -1 for permanent keys, -2 for missing keys.
SET replaces the value and drops the old TTL. Keys have no spaces. 64 KiB per line, 256 clients, 60s read timeout.

BIND defaults to 127.0.0.1, PORT to 6380. No auth. Keep it on a trusted network.

    docker build -t ember .
    docker run --rm -p 127.0.0.1:6380:6380 -v ember-data:/app/data ember

SAVE takes a copy under the cache lock and writes data/cache.gz outside it. Only completed snapshots
survive restarts. Each server needs its own data directory. Deadlines are absolute so downtime counts.

## Eviction notes

BYTES counts key and value bytes in UTF-8. Leave room for the JVM, indexes and a snapshot.
Default lru uses one ordered bucket. lfu keeps a sorted map of hit counts, oldest first on ties.
A hit costs O(log f) for f distinct counts. Changing a TTL keeps the order.
The timer heap can contain old deadlines. Check the current deadline on pop and periodically
rebuild to bound stale timers. One cache lock keeps the three indexes in sync.

make bench runs the same half-million lookups twice, once per policy. 2048 slots, a 1024-key hot
set interrupted by sequential scans. On my run LRU had 308869 hits and LFU had 357861.
This favors LFU since the hot set never changes. Times exclude TCP and include filling misses.
