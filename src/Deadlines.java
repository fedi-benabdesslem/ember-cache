import java.util.ArrayList;

final class Deadlines {
    private final ArrayList<Eviction.Entry> heap = new ArrayList<>();

    int size() { return heap.size(); }

    Eviction.Entry first() {
        return heap.isEmpty() ? null : heap.getFirst();
    }

    void add(Eviction.Entry e) {
        if (e.deadline == 0) return;
        heap.add(e);
        place(heap.size() - 1, e);
    }

    void remove(Eviction.Entry e) {
        if (e.slot < 0) return;
        var last = heap.removeLast();
        if (last != e) place(e.slot, last);
        e.slot = -1;
    }

    private void set(int i, Eviction.Entry e) {
        heap.set(i, e);
        e.slot = i;
    }

    private void place(int i, Eviction.Entry e) {
        while (i > 0) {
            int parent = (i - 1) / 2;
            if (heap.get(parent).deadline <= e.deadline) break;
            set(i, heap.get(parent));
            i = parent;
        }
        while (i < heap.size() / 2) {
            int child = 2 * i + 1;
            if (child + 1 < heap.size() && heap.get(child + 1).deadline < heap.get(child).deadline) child++;
            if (heap.get(child).deadline >= e.deadline) break;
            set(i, heap.get(child));
            i = child;
        }
        set(i, e);
    }
}
