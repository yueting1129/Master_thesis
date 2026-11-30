package org.matsim.calibration.pso;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;

/** Strict named distributions: no smoothing, percentages, or implicit missing-mode zeros. */
public final class ModeShares {
    public static Map<String, Double> validate(Map<String, Double> input) {
        if (input.isEmpty()) throw new IllegalArgumentException("Empty distribution");
        double sum = 0;
        for (var e : input.entrySet()) {
            if (e.getKey().isBlank() || e.getValue() == null || !Double.isFinite(e.getValue())
                    || e.getValue() < 0 || e.getValue() > 1)
                throw new IllegalArgumentException("Invalid mode share: " + e);
            sum += e.getValue();
        }
        if (Math.abs(sum - 1) > 1e-6) throw new IllegalArgumentException("Shares sum to " + sum + ", expected 1");
        Map<String, Double> result = new LinkedHashMap<>();
        for (var e : input.entrySet()) result.put(e.getKey(), e.getValue() / sum);
        return Collections.unmodifiableMap(result);
    }
    public static double kl(Map<String, Double> observed, Map<String, Double> simulated) {
        if (!observed.keySet().equals(simulated.keySet())) throw new IllegalArgumentException("Mode categories differ");
        double sum = 0;
        for (String mode : observed.keySet()) {
            double p = observed.get(mode), q = simulated.get(mode);
            if (p == 0) continue;
            if (q == 0) return Double.POSITIVE_INFINITY;
            sum += p * Math.log(p / q);
        }
        return sum;
    }
    /** Reference: mode,share long CSV OR a MATSim iteration-by-mode table (row 400). */
    public static Map<String, Double> reference(Path file) throws IOException {
        List<String> lines = Files.readAllLines(file);
        if (lines.isEmpty()) throw new IllegalArgumentException("Empty reference file");
        String delimiter = delimiter(lines.getFirst());
        String[] header = split(lines.getFirst(), delimiter);
        if (Arrays.equals(header, new String[]{"mode", "share"})) {
            Map<String, Double> values = new LinkedHashMap<>();
            for (String line : lines.subList(1, lines.size())) {
                if (line.isBlank()) continue;
                String[] row = split(line, delimiter);
                if (row.length != 2 || values.putIfAbsent(row[0], Double.parseDouble(row[1])) != null)
                    throw new IllegalArgumentException("Invalid or duplicate reference mode row: " + line);
            }
            return validate(values);
        }
        return iteration400(file);
    }
    public static Map<String, Double> iteration400(Path file) throws IOException {
        List<String> lines = Files.readAllLines(file);
        if (lines.isEmpty()) throw new IllegalArgumentException("Empty mode statistics");
        String delimiter = delimiter(lines.getFirst());
        String[] header = split(lines.getFirst(), delimiter);
        if (header.length < 2 || !header[0].equals("iteration") || new HashSet<>(List.of(header)).size() != header.length)
            throw new IllegalArgumentException("Invalid mode statistics header");
        Map<String, Double> result = null;
        for (String line : lines.subList(1, lines.size())) {
            if (line.isBlank()) continue;
            String[] row = split(line, delimiter);
            if (row.length != header.length) throw new IllegalArgumentException("Malformed mode statistics row");
            if (Integer.parseInt(row[0]) != 400) continue;
            if (result != null) throw new IllegalArgumentException("Duplicate iteration 400");
            result = new LinkedHashMap<>();
            for (int j = 1; j < header.length; j++) result.put(header[j], Double.parseDouble(row[j]));
        }
        if (result == null) throw new IllegalArgumentException("Missing iteration 400");
        return validate(result);
    }
    private static String delimiter(String header) {
        if (header.contains("\t")) return "\t";
        return header.contains(";") ? ";" : ",";
    }
    private static String[] split(String line, String delimiter) {
        return Arrays.stream(line.replace("\uFEFF", "").split(delimiter, -1))
                .map(String::trim).map(s -> s.startsWith("\"") && s.endsWith("\"") && s.length() >= 2
                        ? s.substring(1, s.length() - 1) : s).toArray(String[]::new);
    }
    private ModeShares() {}
}
