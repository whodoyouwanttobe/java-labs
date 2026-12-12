package org.example.bench;

import com.fasterxml.jackson.core.JsonEncoding;
import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import org.example.generator.ContactGenerator;
import org.example.io.BinarySerializer;
import org.example.io.JsonSerializer;
import org.example.io.SerializationException;
import org.example.io.Serializer;
import org.example.model.Contact;
import org.example.model.CorporateContact;
import org.example.store.ContactStore;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * Стенд замеров для отчёта: прогревочные прогоны, несколько измерений, перцентили p50/p95/p99,
 * выгрузка в CSV и графики PNG. Запуск:
 *
 * <pre>
 * mvn -q test-compile exec:java -Dexec.classpathScope=test \
 *     -Dexec.mainClass=org.example.bench.BenchmarkSuite
 * </pre>
 *
 * <p>Результаты: {@code target/bench/results.csv}, {@code summary.md} и PNG-диаграммы.
 */
public final class BenchmarkSuite {

    private static final int[] SIZES = {10_000, 100_000};
    private static final int WARMUP = 3;
    private static final int REPS = 7;
    private static final int PREFIX_QUERIES = 1000;
    private static final int PREFIX_LIMIT = 10;

    private static long checksum;

    private BenchmarkSuite() {
    }

    public static void main(String[] args) throws Exception {
        Path out = Path.of("target", "bench");
        Files.createDirectories(out);
        List<Row> rows = new ArrayList<>();

        for (int n : SIZES) {
            Contact[] contacts = generate(n);
            String[] prefixes = prefixes(contacts);
            rows.addAll(structureRows(contacts, prefixes, n));
            rows.addAll(formatRows(contacts, n));
        }

        writeCsv(out.resolve("results.csv"), rows);
        writeSummary(out.resolve("summary.md"), rows);
        Charts.render(out, rows);
        System.out.println(Files.readString(out.resolve("summary.md")));
    }

    // ---------------------------------------------------------------- структуры

    private static List<Row> structureRows(Contact[] contacts, String[] prefixes, int n) {
        List<Row> rows = new ArrayList<>();

        List<Contact> trieSource = List.of(contacts);
        rows.add(measure(n, "structure", "Trie", "вставка, мс", () -> {
            ContactStore store = new ContactStore();
            for (Contact contact : trieSource) {
                store.add(contact);
            }
            checksum += store.size();
        }));
        ContactStore trie = new ContactStore();
        for (Contact contact : contacts) {
            trie.add(contact);
        }
        rows.add(measure(n, "structure", "Trie", "поиск, мс (100k запросов)", () -> {
            for (Contact contact : trieSource) {
                checksum += trie.find(contact.getName()).getPhone().length();
            }
        }));
        rows.add(measure(n, "structure", "Trie", "автодополнение, мс (" + PREFIX_QUERIES + " запросов)", () -> {
            for (String prefix : prefixes) {
                checksum += trie.findByPrefix(prefix, PREFIX_LIMIT).length;
            }
        }));
        rows.add(measure(n, "structure", "Trie", "удаление, мс", () -> {
            ContactStore copy = new ContactStore();
            for (Contact contact : trieSource) {
                copy.add(contact);
            }
            for (Contact contact : trieSource) {
                copy.remove(contact.getName());
            }
            checksum += copy.size();
        }));

        TreeMap<String, Contact> treeMap = new TreeMap<>();
        Map<String, Contact> hashMap = new HashMap<>();
        for (Contact contact : contacts) {
            String key = contact.getName().toLowerCase(Locale.ROOT);
            treeMap.put(key, contact);
            hashMap.put(key, contact);
        }
        rows.add(measure(n, "structure", "TreeMap", "поиск, мс (100k запросов)", () -> {
            for (Contact contact : trieSource) {
                checksum += treeMap.get(contact.getName().toLowerCase(Locale.ROOT)).getPhone().length();
            }
        }));
        rows.add(measure(n, "structure", "TreeMap", "автодополнение, мс (" + PREFIX_QUERIES + " запросов)", () -> {
            for (String prefix : prefixes) {
                int taken = 0;
                for (Contact contact : treeMap.subMap(prefix, prefix + Character.MAX_VALUE).values()) {
                    checksum += contact.getName().length();
                    if (++taken == PREFIX_LIMIT) {
                        break;
                    }
                }
            }
        }));
        rows.add(measure(n, "structure", "HashMap", "поиск, мс (100k запросов)", () -> {
            for (Contact contact : trieSource) {
                checksum += hashMap.get(contact.getName().toLowerCase(Locale.ROOT)).getPhone().length();
            }
        }));
        return rows;
    }

    // ---------------------------------------------------------------- форматы

    private static List<Row> formatRows(Contact[] contacts, int n) throws IOException {
        Path dir = Files.createTempDirectory("bench-formats-");
        List<Row> rows = new ArrayList<>();
        try {
            Serializer json = new JsonSerializer();
            Serializer bin = new BinarySerializer();
            Path jsonFile = dir.resolve("contacts.json");
            Path binFile = dir.resolve("contacts.ctb");
            Path streamFile = dir.resolve("contacts-stream.json");

            rows.add(measure(n, "format", "json-databind", "сохранение, мс", () -> {
                try {
                    json.save(contacts, jsonFile, Serializer.SCHEMA_VERSION);
                } catch (IOException error) {
                    throw new IllegalStateException(error);
                }
            }, () -> sizeOf(jsonFile)));

            rows.add(measure(n, "format", "json-databind", "загрузка, мс", () -> {
                try {
                    checksum += json.load(jsonFile).length;
                } catch (IOException | SerializationException error) {
                    throw new IllegalStateException(error);
                }
            }));

            rows.add(measure(n, "format", "json-streaming", "сохранение, мс", () -> {
                try {
                    saveStreaming(contacts, streamFile);
                } catch (IOException error) {
                    throw new IllegalStateException(error);
                }
            }, () -> sizeOf(streamFile)));

            rows.add(measure(n, "format", "json-streaming", "загрузка, мс", () -> {
                try {
                    checksum += loadStreaming(streamFile);
                } catch (IOException error) {
                    throw new IllegalStateException(error);
                }
            }));

            rows.add(measure(n, "format", "binary-custom", "сохранение, мс", () -> {
                try {
                    bin.save(contacts, binFile, Serializer.SCHEMA_VERSION);
                } catch (IOException error) {
                    throw new IllegalStateException(error);
                }
            }, () -> sizeOf(binFile)));

            rows.add(measure(n, "format", "binary-custom", "загрузка, мс", () -> {
                try {
                    checksum += bin.load(binFile).length;
                } catch (IOException | SerializationException error) {
                    throw new IllegalStateException(error);
                }
            }));
        } finally {
            deleteRecursively(dir);
        }
        return rows;
    }

    /** JSON через потоковый API: без дерева объектов и рефлексии Jackson Databind. */
    static void saveStreaming(Contact[] contacts, Path file) throws IOException {
        JsonFactory factory = new JsonFactory();
        try (JsonGenerator out = factory.createGenerator(file.toFile(), JsonEncoding.UTF8)) {
            out.writeStartObject();
            out.writeNumberField("schema_version", Serializer.SCHEMA_VERSION);
            out.writeArrayFieldStart("contacts");
            for (Contact contact : contacts) {
                out.writeStartObject();
                out.writeStringField("type", contact.getType());
                out.writeStringField("name", contact.getName());
                out.writeStringField("phone", contact.getPhone());
                out.writeStringField("email", contact.getEmail());
                out.writeStringField("organization", contact.getOrganization());
                if (contact instanceof CorporateContact corporate) {
                    out.writeStringField("position", corporate.getPosition());
                    out.writeStringField("internalNumber", corporate.getInternalNumber());
                }
                out.writeStringField("updatedAt", contact.getUpdatedAt());
                out.writeStringField("note", contact.getNote());
                out.writeEndObject();
            }
            out.writeEndArray();
            out.writeEndObject();
        }
    }

    /** Потоковое чтение: считаем записи и поля, не строя объектную модель. */
    static int loadStreaming(Path file) throws IOException {
        JsonFactory factory = new JsonFactory();
        int records = 0;
        int names = 0;
        try (JsonParser parser = factory.createParser(file.toFile())) {
            while (parser.nextToken() != null) {
                if (parser.currentToken() == JsonToken.FIELD_NAME && "name".equals(parser.currentName())) {
                    names++;
                    parser.nextToken();
                    if (parser.currentToken() == JsonToken.VALUE_STRING) {
                        records++;
                    }
                }
            }
        }
        if (records != names) {
            throw new IOException("Поток разобран неверно");
        }
        return records;
    }

    // ---------------------------------------------------------------- измерения

    private static Row measure(int n, String group, String implementation, String operation, Runnable task) {
        return measure(n, group, implementation, operation, task, () -> 0);
    }

    /**
     * Прогрев (WARMUP) выводит JIT на устойчивый режим, затем REPS замеров; в отчёт идут
     * p50/p95/p99 — среднее по «холодным» прогонам врёт сильнее.
     */
    private static Row measure(int n, String group, String implementation, String operation,
                               Runnable task, LongSupplier size) {
        for (int i = 0; i < WARMUP; i++) {
            task.run();
        }
        double[] millis = new double[REPS];
        for (int i = 0; i < REPS; i++) {
            long start = System.nanoTime();
            task.run();
            millis[i] = (System.nanoTime() - start) / 1_000_000.0;
        }
        Arrays.sort(millis);
        return new Row(n, group, implementation, operation,
                round(mean(millis)), round(percentile(millis, 50)),
                round(percentile(millis, 95)), round(percentile(millis, 99)), size.getAsLong());
    }

    private static double mean(double[] values) {
        double sum = 0;
        for (double value : values) {
            sum += value;
        }
        return sum / values.length;
    }

    /** Перцентиль по уже отсортированному массиву (ближайший ранг). */
    private static double percentile(double[] sorted, int percent) {
        int index = (int) Math.ceil(percent / 100.0 * sorted.length) - 1;
        return sorted[Math.max(0, Math.min(sorted.length - 1, index))];
    }

    private static Contact[] generate(int n) {
        ContactStore store = new ContactStore();
        new ContactGenerator(42).fill(store, n);
        return store.toArray();
    }

    private static String[] prefixes(Contact[] contacts) {
        String[] prefixes = new String[PREFIX_QUERIES];
        for (int i = 0; i < PREFIX_QUERIES; i++) {
            String name = contacts[i * contacts.length / PREFIX_QUERIES].getName().toLowerCase(Locale.ROOT);
            prefixes[i] = name.substring(0, 1 + i % 8);
        }
        return prefixes;
    }

    private static long sizeOf(Path file) {
        try {
            return Files.size(file);
        } catch (IOException error) {
            return 0;
        }
    }

    private static void deleteRecursively(Path dir) throws IOException {
        try (var paths = Files.walk(dir)) {
            paths.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                    // временная папка — не повод падать
                }
            });
        }
    }

    private static double round(double value) {
        return Math.round(value * 1000.0) / 1000.0;
    }

    // ---------------------------------------------------------------- вывод

    private static void writeCsv(Path file, List<Row> rows) throws IOException {
        StringBuilder text = new StringBuilder(
                "n;group;implementation;operation;mean_ms;p50_ms;p95_ms;p99_ms;size_bytes\n");
        for (Row row : rows) {
            text.append(row.n).append(';').append(row.group).append(';').append(row.implementation)
                    .append(';').append(row.operation).append(';').append(fmt(row.meanMs))
                    .append(';').append(fmt(row.p50Ms)).append(';').append(fmt(row.p95Ms))
                    .append(';').append(fmt(row.p99Ms)).append(';').append(row.sizeBytes).append('\n');
        }
        Files.writeString(file, text.toString());
    }

    private static void writeSummary(Path file, List<Row> rows) throws IOException {
        StringBuilder text = new StringBuilder("# Замеры производительности\n\n");
        text.append("Прогрев: ").append(WARMUP).append(" прогона, измерений: ").append(REPS)
                .append(", в таблице — p50, мс.\n\n");

        for (int n : SIZES) {
            text.append("## N = ").append(n).append("\n\n| Операция | Реализация | p50, мс | p95 | p99 |\n");
            text.append("|---|---|---|---|---|\n");
            rows.stream().filter(row -> row.n == n && row.group.equals("structure"))
                    .forEach(row -> text.append('|').append(row.operation).append('|')
                            .append(row.implementation).append('|').append(fmt(row.p50Ms)).append('|')
                            .append(fmt(row.p95Ms)).append('|').append(fmt(row.p99Ms)).append("|\n"));

            text.append("\n### Форматы\n\n| Формат | Операция | p50, мс | p95 | p99 | Размер, байт |\n");
            text.append("|---|---|---|---|---|---|\n");
            rows.stream().filter(row -> row.n == n && row.group.equals("format"))
                    .forEach(row -> text.append('|').append(row.implementation).append('|')
                            .append(row.operation).append('|').append(fmt(row.p50Ms)).append('|')
                            .append(fmt(row.p95Ms)).append('|').append(fmt(row.p99Ms)).append('|')
                            .append(row.sizeBytes).append("|\n"));
            text.append('\n');
        }
        text.append("Контрольная сумма (защита от удаления замеров JIT): ").append(checksum).append('\n');
        Files.writeString(file, text.toString());
    }

    private static String fmt(double value) {
        return String.format(Locale.ROOT, "%.3f", value);
    }

    /** Строка результата: одна операция одной реализации на одном размере. */
    record Row(int n, String group, String implementation, String operation,
               double meanMs, double p50Ms, double p95Ms, double p99Ms, long sizeBytes) {
    }

    @FunctionalInterface
    private interface LongSupplier {
        long getAsLong();
    }
}
