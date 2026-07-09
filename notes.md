# Eviction measurements

Keep the old lookup trace unchanged for comparisons. Seed 42, 2048 slots of 64 bytes,
100k warmup then 500k measured lookups. Every 10k, 7k draws from a hot set of 1024
then 3k sequential reads. Misses include insertion. No sockets here.

I ran Bench from 6405444 and the current implementation with OpenJDK 25, -Xms256m -Xmx256m.
Medians from three processes per version on this machine. Treat the timings as local estimates.

| Policy | Before, lookups/s | After, lookups/s | Hits in both |
| --- | ---: | ---: | ---: |
| LRU | 5,379,318 | 8,495,773 | 308,869 |
| LFU | 4,381,298 | 13,134,824 | 357,861 |

The old path allocated an item and changed two indexes on each hit. Entries now carry links
inside frequency buckets. A hit either moves to the adjacent bucket or increments a singleton
bucket in place. Hits are O(1) excluding expiration work. A binary heap stores one entry per
timed key. Moving a deadline or deleting an expiring key costs O(log n). The model check
compares all keys, deadlines, counts and eviction order after 50k operations per policy.

## What if the hot set moves?

Trace rotates to a fresh group of 1250 keys every 100k lookups. Same cache size and 70/30
mix. The scan ranges repeat between phases. Seed 617.

| Policy | First phase | Second | Fifth |
| --- | ---: | ---: | ---: |
| LRU | 57.54% | 57.56% | 57.55% |
| LFU | 68.73% | 44.40% | 0.06% |
| SLRU | 68.73% | 68.30% | 68.03% |

LFU never ages old counts. It can hold onto stale keys indefinitely. SLRU puts new keys on
probation. A second access promotes them to the protected list. Demote the oldest protected
entry when the list exceeds roughly three quarters of either budget. In SLRU snapshots the
rank is the segment number. The hit and miss counters in INFO reset on restart.

## Socket run

16 clients, each repeatedly pipelining SETEX and GET over its own 256 keys with a 30s TTL.
A 180s loopback run checked 24,552,277 pairs, with no misses or mismatches. 4096 timed keys,
4096 heap entries at the end. The child ran with a 128 MiB heap. An earlier SAVE was recovered
after a forced stop. This run exercises churn on a fixed working set. It does not measure
capacity eviction under load. The global lock and snapshot copy pause remain scaling limits.
