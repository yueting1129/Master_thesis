package org.matsim.calibration.pso;

import java.io.*;
import java.nio.file.*;
import java.util.*;

public final class RunPsoCalibration {
    public static void main(String[] args) throws Exception {
        if (args.length != 1) throw new IllegalArgumentException("Usage: RunPsoCalibration calibration/pso/pso.properties (or repetition_N.properties)");
        Path file = Path.of(args[0]).toAbsolutePath().normalize();
        Properties config = load(file);
        if (config.containsKey("include")) {
            Properties common = load(file.getParent().resolve(config.getProperty("include")));
            common.putAll(config); config = common;
        }
        Set<String> allowed = Set.of("include", "baseConfig", "observedDirectory", "outputRoot", "repetitions");
        for (String key : config.stringPropertyNames()) if (!allowed.contains(key))
            throw new IllegalArgumentException("Unknown configuration setting: " + key);
        Path base = resolve(file, config, "baseConfig"), reference = resolve(file, config, "observedDirectory"),
                root = resolve(file, config, "outputRoot");
        if (!Files.isRegularFile(base)) throw new FileNotFoundException("Base config: " + base);
        if (root.startsWith(reference) || reference.startsWith(root))
            throw new IOException("Observed data and output directories must be separate");
        ObservedData dataset = new ObservedData(reference);
        dataset.verifyExistingRepetitions(root);
        Map<String, Double> observed = dataset.shares;
        Set<Integer> repetitions = new LinkedHashSet<>();
        for (String token : config.getProperty("repetitions").split(",")) {
            int r = Integer.parseInt(token.trim());
            if (r < 1 || r > 9 || !repetitions.add(r)) throw new IllegalArgumentException("Repetitions must be unique IDs 1..9");
            if (Files.exists(root.resolve("repetition_" + r))) throw new IOException("Refusing existing repetition directory: " + r);
        }
        for (int r : repetitions) {
            dataset.verifyUnchanged();
            Path directory = root.resolve("repetition_" + r);
            PsoOutput output = new PsoOutput(directory, r, observed);
            dataset.writeManifest(directory.resolve("observed_manifest.sha256"));
            SimulationOutputs.distanceShares(reference.resolve("output_trips.csv"), directory.resolve("observed_mode_share_by_distance.csv"));
            try (Writer writer = Files.newBufferedWriter(directory.resolve("experiment.properties"))) {
                config.store(writer, "PSO seed=" + (1000 + r) + "; MATSim seed=4711; repetition=" + r);
            }
            Pso.Result result = Pso.run(r, observed, directory, new MatsimEvaluation(base), output);
            output.finish(result);
            dataset.verifyUnchanged();
            writeBestTripLocation(directory, result);
            System.out.println("Repetition " + r + ": 40 attempts; best KL=" + (result.best() == null ? "FAILED" : result.best().loss()));
        }
    }
    static void writeBestTripLocation(Path directory, Pso.Result result) throws IOException {
        if (result.best() == null) return;
        Path output = Pso.simulationDirectory(directory, result.best().simulation()).resolve("output");
        List<Path> trips;
        try (var files = Files.list(output)) {
            trips = files.filter(p -> p.getFileName().toString().matches("(?:.*\\.)?output_trips\\.csv(?:\\.gz|\\.zst)?")).toList();
        }
        List<String> lines = new ArrayList<>();
        lines.add("best_simulation_id=" + result.best().simulation());
        lines.add("simulation_directory=" + directory.relativize(output));
        lines.add("status=" + (trips.size() == 1 ? "AVAILABLE" : "MISSING_OR_AMBIGUOUS"));
        for (Path path : trips) lines.add("trip_file=" + directory.relativize(path));
        Files.write(directory.resolve("best_simulation_outputs.txt"), lines, StandardOpenOption.CREATE_NEW);
        if (trips.size() != 1) System.err.println("Best simulation trip output missing or ambiguous: " + output);
    }
    private static Path resolve(Path file, Properties properties, String key) {
        String value = properties.getProperty(key);
        if (value == null || value.isBlank()) throw new IllegalArgumentException("Missing " + key);
        return file.getParent().resolve(value).normalize().toAbsolutePath();
    }
    private static Properties load(Path path) throws IOException {
        Properties properties = new Properties();
        try (Reader reader = Files.newBufferedReader(path)) { properties.load(reader); }
        return properties;
    }
    private RunPsoCalibration() {}
}
