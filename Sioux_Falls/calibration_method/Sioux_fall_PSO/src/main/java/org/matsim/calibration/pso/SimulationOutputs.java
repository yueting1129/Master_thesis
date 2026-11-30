package org.matsim.calibration.pso;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.apache.commons.csv.CSVFormat;
import org.matsim.core.utils.io.IOUtils;

final class SimulationOutputs {
    static Path find(Path dir, String pattern) throws IOException {
        try (var stream = Files.list(dir)) {
            var files = stream.filter(Files::isRegularFile).filter(p -> p.getFileName().toString().matches("(?:.*\\.)?" + pattern)).toList();
            if (files.size() != 1 || Files.size(files.getFirst()) == 0) throw new IOException("Missing, empty or ambiguous output: " + pattern);
            return files.getFirst();
        }
    }
    static void distanceShares(Path trips, Path destination) throws IOException {
        int[] edges = {0, 1000, 2000, 5000, 10000, 20000};
        long[][] counts = new long[6][3]; long rows = 0;
        try (var reader = IOUtils.getBufferedReader(trips.toString())) {
            reader.mark(65536); String header = reader.readLine(); reader.reset();
            if (header == null) throw new IOException("Empty trips");
            char delimiter = header.contains(";") ? ';' : header.contains("\t") ? '\t' : ',';
            try (var csv = CSVFormat.DEFAULT.builder().setDelimiter(delimiter).setHeader().setSkipHeaderRecord(true).build().parse(reader)) {
                if (!csv.getHeaderNames().containsAll(List.of("main_mode", "traveled_distance"))) throw new IOException("Missing trip columns");
                for (var row : csv) {
                    if (!row.isConsistent()) throw new IOException("Malformed trip row");
                    double distance = Double.parseDouble(row.get("traveled_distance"));
                    if (!Double.isFinite(distance) || distance < 0) throw new IOException("Invalid distance");
                    rows++;
                    int mode = List.of("car", "pt", "walk").indexOf(row.get("main_mode"));
                    if (mode < 0) continue;
                    int bin = 0; while (bin < 5 && distance >= edges[bin + 1]) bin++;
                    counts[bin][mode]++;
                }
            }
        }
        if (rows == 0) throw new IOException("No trips");
        try (var writer = Files.newBufferedWriter(destination)) {
            writer.write("distance_lower_m,distance_upper_m,car_count,pt_count,walk_count,total_trips,car_share,pt_share,walk_share\n");
            for (int b = 0; b < 6; b++) {
                long[] c = counts[b]; long total = c[0] + c[1] + c[2];
                writer.write(edges[b] + "," + (b == 5 ? "Infinity" : edges[b+1]) + "," + c[0] + "," + c[1] + "," + c[2] + "," + total);
                for (long n : c) writer.write("," + (total == 0 ? "" : Double.toString((double)n / total)));
                writer.newLine();
            }
        }
    }
    static void finish(Path directory) throws Exception {
        Path output = directory.toRealPath().resolve("output");
        if (Files.isSymbolicLink(output) || !output.toRealPath().equals(output)) throw new IOException("Unsafe output directory");
        Path modes = find(output, "modestats\\.csv"), scores = find(output, "scorestats\\.csv");
        ModeShares.iteration400(modes);
        try (var reader = Files.newBufferedReader(scores)) {
            String header = reader.readLine(); boolean last = false;
            if (header == null || !header.startsWith("iteration")) throw new IOException("Invalid scores");
            String delimiter = header.contains(";") ? ";" : header.contains("\t") ? "\t" : ",";
            int columns = header.split(delimiter, -1).length;
            for (String line; (line = reader.readLine()) != null;) {
                if (line.isBlank()) continue;
                String[] row = line.split(delimiter, -1);
                if (row.length != columns || columns < 2) throw new IOException("Malformed scores");
                int iteration = Integer.parseInt(row[0]);
                for (int i = 1; i < row.length; i++) if (!Double.isFinite(Double.parseDouble(row[i]))) throw new IOException("Invalid score");
                if (iteration == 400) { if (last) throw new IOException("Duplicate final scores"); last = true; }
            }
            if (!last) throw new IOException("Missing final scores");
        }
        Path trips = find(output, "output_trips\\.csv(?:\\.gz|\\.zst)?"), config = find(output, "output_config\\.xml");
        var factory = javax.xml.parsers.DocumentBuilderFactory.newInstance();
        factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
        factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
        factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        var doc = factory.newDocumentBuilder().parse(config.toFile());
        if (!doc.getDocumentElement().getTagName().equals("config") || doc.getElementsByTagName("module").getLength() == 0) throw new IOException("Invalid output config");
        for (String name : List.of("simulation.log", "launch_command.properties", "actual_jvm_arguments.properties"))
            if (!Files.isRegularFile(directory.resolve(name)) || Files.size(directory.resolve(name)) == 0) throw new IOException("Missing " + name);
        // Preflight the entire deletion scope before any deletion; never traverse symbolic links.
        List<Path> paths;
        try (var walk = Files.walk(output)) { paths = walk.sorted(Comparator.reverseOrder()).toList(); }
        for (Path path : paths) if (Files.isSymbolicLink(path) || !path.toRealPath().startsWith(output)) throw new IOException("Unsafe output path: " + path);
        distanceShares(trips, output.resolve("mode_share_by_distance.csv"));
        Set<Path> keep = Set.of(modes, scores, trips, config, output.resolve("mode_share_by_distance.csv"));
        for (Path path : paths) {
            if (path.equals(output) || keep.contains(path)) continue;
            Files.delete(path);
        }
    }
}
