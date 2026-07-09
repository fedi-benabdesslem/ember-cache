# Ember

A bounded, in-memory string cache. JDK 21+, make. Run from this directory.

    POLICY=slru make run
    nc 127.0.0.1 6380

    SET a hello world
    GET a
    SETEX b 60 temporary
    EXPIRE a 10
    PTTL a
    DEL b
    INFO
    SAVE

One UTF-8 line per request and reply. GET returns VALUE followed by a space and the value, or MISS.
Expiry arguments are positive seconds. PTTL returns milliseconds, -1 for permanent keys, -2 for missing keys.
SET replaces the value and clears the old TTL. Keys have no spaces. DEL and EXPIRE return 1 on success and 0 for a miss.
64 KiB per line, 256 clients. Malformed UTF-8 and oversized frames close the connection.
Idle reads time out after 60s. A watchdog drops clients making no reply progress, including blocked writes.

## Concurrent fills

    ADD page:7 5 owner-123
    SWAP page:7 owner-123 300 rendered html

ADD only inserts if absent. A winner gets 1 and can start the expensive work. Other clients get 0.
SWAP checks the current value under the same lock as the write and returns 0 on mismatch. Use a
fresh, single-word random marker per fill. If the first worker stalls and a new one takes over,
the late result cannot overwrite it. The marker is visible to readers. Eviction can still happen.
This is for suppressing duplicate cache fills, not exclusive access to an external resource.

## Local settings

- BIND defaults to 127.0.0.1 and PORT to 6380.
- Set EMBER_TOKEN to require AUTH followed by a space and the token as the first line.
  Plain TCP, no TLS. Keep it on a private interface.
- BYTES defaults to 16777216. It counts key and value bytes in UTF-8. MAX_KEYS defaults
  to 250000. Leave space for the JVM, entries, timers, sockets and snapshot copies.
- POLICY accepts lru (default), lfu and slru. Start with slru if scans displace hot keys.

    docker build -t ember .
    docker run --rm -p 127.0.0.1:6380:6380 -v ember-data:/app/data ember

SAVE copies the eviction order under the lock and compresses it outside the lock. The file and
parent directory are synced around the atomic rename. Only completed snapshots survive restarts.
Use one data directory per server. Deadlines are absolute so downtime counts. Restore validates
the snapshot before installing it. Keep the same policy and capacity when restarting. An oversized
snapshot fails startup. Restore the original limits and save a smaller dataset before shrinking.

## Checks

    make test
    make stress SECONDS_RUN=180
    make bench

The stress target starts its own JVM on loopback with temporary storage, then kills and restarts
it. Run details and the eviction trade-offs are in notes.md.
