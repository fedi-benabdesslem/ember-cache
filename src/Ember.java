import java.util.Locale;

public class Ember {
    static String command(Cache cache, String line) {
        String[] args = line.split(" ", 3);
        return switch (args[0].toUpperCase(Locale.ROOT)) {
            case "SET" -> {
                cache.put(args[1], args[2], 0);
                yield "OK";
            }
            case "GET" -> {
                String value = cache.get(args[1]);
                yield value == null ? "MISS" : "VALUE " + value;
            }
            case "DEL" -> cache.delete(args[1]) ? "1" : "0";
            case "INFO" -> cache.info();
            default -> "ERR unknown command";
        };
    }

    public static void main(String[] args) {
        Cache cache = new Cache(1048576, "lru");
        new java.util.Scanner(System.in).forEachRemaining(line -> System.out.println(command(cache, line)));
    }
}
