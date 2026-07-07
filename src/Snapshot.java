import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.channels.FileChannel;
import java.util.zip.*;

final class Snapshot {
    private static final int FORMAT = 0x454d4201;
    private final Path file;

    Snapshot(Path file) {
        this.file = file;
    }

    FileChannel openLock() throws IOException {
        Files.createDirectories(file.getParent());
        return FileChannel.open(file.resolveSibling("cache.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
    }

    synchronized void write(Cache cache) throws IOException {
        var entries = cache.snapshot();
        Files.createDirectories(file.getParent());
        Path temp = file.resolveSibling(file.getFileName() + ".tmp");
        try (var raw = new FileOutputStream(temp.toFile());
             var out = new DataOutputStream(new BufferedOutputStream(new GZIPOutputStream(raw)))) {
            out.writeInt(FORMAT);
            out.writeInt(entries.size());
            for (Cache.Item item : entries) {
                out.writeUTF(item.key());
                byte[] bytes = item.value().getBytes(StandardCharsets.UTF_8);
                out.writeInt(bytes.length);
                out.write(bytes);
                out.writeLong(item.deadline());
                out.writeLong(item.hits());
            }
        }
        try (var channel = FileChannel.open(temp, StandardOpenOption.WRITE)) {
            channel.force(true);
        }
        Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        try (var dir = FileChannel.open(file.getParent(), StandardOpenOption.READ)) {
            dir.force(true);
        }
    }

    void load(Cache cache) throws IOException {
        if (!Files.exists(file)) return;
        try (var in = new DataInputStream(new BufferedInputStream(new GZIPInputStream(Files.newInputStream(file))))) {
            if (in.readInt() != FORMAT) throw new IOException("snapshot format");
            int count = in.readInt();
            if (count < 0 || count > cache.maxKeys()) throw new IOException("bad item count");
            long remaining = cache.maxBytes();
            var entries = new java.util.ArrayList<Cache.Item>();
            var keys = new java.util.HashSet<String>();
            for (int i = 0; i < count; i++) {
                String key = in.readUTF();
                int size = in.readInt();
                remaining -= key.getBytes(StandardCharsets.UTF_8).length;
                if (key.isBlank() || key.length() > 256 || size < 0 || size > 65536 || size > remaining) throw new IOException("bad value length");
                byte[] bytes = new byte[size];
                in.readFully(bytes);
                long deadline = in.readLong(), hits = in.readLong();
                if (hits < 1 || deadline < 0 || !keys.add(key)) throw new IOException("invalid entry");
                remaining -= size;
                String value = StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString();
                if (value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0) throw new IOException("bad value");
                entries.add(new Cache.Item(key, value, deadline, hits));
            }
            if (in.read() != -1) throw new IOException("trailing snapshot data");
            cache.restore(entries);
        }
    }
}
