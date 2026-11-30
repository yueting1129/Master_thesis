package org.matsim.calibration.pso;

import org.apache.commons.csv.CSVFormat;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;

/** Read-only input boundary. Only mode shares are exposed to the optimiser. */
final class ObservedData {
    private final Path directory;
    private final Map<String, String> hashes;
    final Map<String, Double> shares;

    ObservedData(Path directory) throws Exception {
        this.directory = directory.toRealPath();
        for (String name : List.of("modestats.csv", "output_trips.csv", "output_config.xml"))
            if (!Files.isRegularFile(this.directory.resolve(name))) throw new IOException("Missing observed file: " + name);
        hashes = fingerprints();
        shares = ModeShares.iteration400(this.directory.resolve("modestats.csv"));
        validateCsv(this.directory.resolve("output_trips.csv"), Set.of("main_mode", "trav_time", "traveled_distance"));
        var factory = DocumentBuilderFactory.newInstance();
        factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
        factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
        factory.setXIncludeAware(false); factory.setExpandEntityReferences(false);
        var doc = factory.newDocumentBuilder().parse(this.directory.resolve("output_config.xml").toFile());
        if (!doc.getDocumentElement().getTagName().equals("config") || doc.getElementsByTagName("module").getLength() == 0)
            throw new IOException("Invalid observed output_config.xml: expected MATSim config modules");
        for (String name : List.of("traveldistancestats.csv", "scorestats.csv"))
            if (Files.exists(this.directory.resolve(name))) validateCsv(this.directory.resolve(name), Set.of("iteration"));
        verifyUnchanged();
    }
    private static void validateCsv(Path file, Set<String> required) throws IOException {
        String first;
        try (var reader = Files.newBufferedReader(file)) { first = reader.readLine(); }
        if (first == null) throw new IOException("Empty observed file: " + file);
        char delimiter = first.contains("\t") ? '\t' : first.contains(";") ? ';' : ',';
        try (var reader = Files.newBufferedReader(file);
             var parser = CSVFormat.DEFAULT.builder().setDelimiter(delimiter).setHeader().setSkipHeaderRecord(true).build().parse(reader)) {
            List<String> header = parser.getHeaderNames();
            if (!new HashSet<>(header).containsAll(required) || new HashSet<>(header).size() != header.size())
                throw new IOException("Invalid columns in " + file + "; required: " + required);
            long rows = 0;
            for (var row : parser) { if (row.size() != header.size()) throw new IOException("Malformed row in " + file); rows++; }
            if (rows == 0) throw new IOException("No data rows in " + file);
        }
    }
    private Map<String, String> fingerprints() throws Exception {
        Map<String, String> result = new TreeMap<>();
        for (String name : List.of("modestats.csv", "output_trips.csv", "output_config.xml", "traveldistancestats.csv", "scorestats.csv")) {
            Path file = directory.resolve(name);
            if (!Files.exists(file)) continue;
            var digest = MessageDigest.getInstance("SHA-256");
            try (InputStream stream = Files.newInputStream(file)) {
                byte[] buffer = new byte[65536]; int count;
                while ((count = stream.read(buffer)) != -1) digest.update(buffer, 0, count);
            }
            result.put(name, HexFormat.of().formatHex(digest.digest()));
        }
        return result;
    }
    void verifyUnchanged() throws Exception {
        if (!hashes.equals(fingerprints())) throw new IOException("Observed dataset changed; calibration aborted");
    }
    void writeManifest(Path target) throws IOException {
        List<String> lines = new ArrayList<>(); lines.add("observed_directory=" + directory);
        hashes.forEach((name, hash) -> lines.add(hash + "  " + name));
        Files.write(target, lines, StandardOpenOption.CREATE_NEW);
    }
    void verifyExistingRepetitions(Path root) throws IOException {
        List<String> expected = hashes.entrySet().stream().map(e -> e.getValue() + "  " + e.getKey()).toList();
        for (int r = 1; r <= 9; r++) {
            Path repetition = root.resolve("repetition_" + r);
            if (!Files.exists(repetition)) continue;
            Path manifest = repetition.resolve("observed_manifest.sha256");
            if (!Files.isRegularFile(manifest)) throw new IOException("Existing repetition lacks observed manifest: " + repetition);
            List<String> lines = Files.readAllLines(manifest);
            if (lines.isEmpty() || !lines.subList(1, lines.size()).equals(expected))
                throw new IOException("Existing repetition used a different observed dataset: " + repetition);
        }
    }
}
