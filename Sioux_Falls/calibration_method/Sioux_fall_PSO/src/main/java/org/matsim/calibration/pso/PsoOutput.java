package org.matsim.calibration.pso;

import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Each row is flushed and closed immediately. An interrupted run is not resumable. */
final class PsoOutput implements Pso.Sink {
    private final Path root;
    private final int repetition;
    private final Map<String, Double> observed;
    private double bestSoFar = Double.POSITIVE_INFINITY;
    PsoOutput(Path root, int repetition, Map<String, Double> observed) throws IOException {
        this.root = root; this.repetition = repetition; this.observed = observed;
        Files.createDirectories(root.getParent());
        Files.createDirectory(root);
        row("boundary_violations.csv", boundary(null, 0), false);
        row("accepted_samples.csv", solution(null), false);
    }
    private LinkedHashMap<String, Object> fields(Object... kv) {
        LinkedHashMap<String, Object> result = new LinkedHashMap<>();
        result.put("repetition_id", repetition);
        for (int i = 0; i < kv.length; i += 2) result.put(kv[i].toString(), kv[i + 1]);
        return result;
    }
    private void vector(Map<String, Object> row, String prefix, double[] x) {
        for (int j = 0; j < Pso.DIM; j++) row.put(prefix + Pso.NAMES.get(j), x == null ? "" : x[j]);
    }
    private void modes(Map<String, Object> row, Map<String, Double> simulated) {
        for (String mode : observed.keySet()) {
            Double value = simulated.get(mode);
            row.put("simulated." + mode, value == null ? "" : value);
            row.put("observed." + mode, observed.get(mode));
            row.put("absolute_error." + mode, value == null ? "" : Math.abs(value - observed.get(mode)));
        }
    }
    private Map<String, Object> solution(Pso.Best b) {
        var row = fields("simulation_id", b == null ? "" : b.simulation(), "particle_id", b == null ? "" : b.particle(),
                "kl_loss", b == null ? "" : b.loss(), "success", b != null && b.success());
        vector(row, "", b == null ? null : b.position());
        modes(row, b == null ? Map.of() : b.shares());
        return row;
    }
    @Override public void initial(int particle, double[] x) throws IOException {
        var row = fields("particle_id", particle); vector(row, "", x); row("initial_samples.csv", row, true);
    }
    private Map<String, Object> boundary(Pso.Attempt a, int j) {
        return fields("simulation_id", a == null ? "" : a.simulation(), "round", a == null ? "" : a.round(),
                "particle_id", a == null ? "" : a.particle(), "parameter", Pso.NAMES.get(j),
                "lower", Pso.LOWER[j], "upper", Pso.UPPER[j], "raw", a == null ? "" : a.raw()[j],
                "repaired", a == null ? "" : a.position()[j], "velocity", a == null ? "" : a.velocity()[j]);
    }
    @Override public void attempt(Pso.Attempt a) throws IOException {
        bestSoFar = Math.min(bestSoFar, a.loss());
        var row = fields("simulation_id", a.simulation(), "stage", a.round() == 0 ? "INITIALISATION" : "PSO_UPDATE",
                "round", a.round(), "particle_id", a.particle(), "inertia", a.inertia());
        vector(row, "", a.position()); modes(row, a.shares());
        row.putAll(fields("kl_loss", a.loss(), "best_so_far_kl", bestSoFar,
                "personal_best_updated", a.personalUpdated(), "global_best_updated", a.globalUpdated(),
                "success", a.success(), "boundary_violations", a.violations(), "boundary_repair_required", a.violations() > 0,
                "runtime_seconds", a.seconds(), "status", a.failure().isEmpty() ? "VALID" : "FAILED", "failure_reason", a.failure()));
        row("calibration_history.csv", row, true);
        var particle = fields("simulation_id", a.simulation(), "particle_id", a.particle(), "round", a.round());
        vector(particle, "previous.", a.previous()); vector(particle, "previous_velocity.", a.oldVelocity());
        vector(particle, "r1.", a.r1()); vector(particle, "r2.", a.r2()); vector(particle, "velocity.", a.velocity());
        vector(particle, "raw.", a.raw()); vector(particle, "repaired.", a.position()); vector(particle, "personal_best.", a.personal());
        particle.put("personal_best_loss", a.personalLoss());
        vector(particle, "global_before.", a.before() == null ? null : a.before().position());
        particle.put("global_before_loss", a.before() == null ? Double.POSITIVE_INFINITY : a.before().loss());
        vector(particle, "global_after.", a.after() == null ? null : a.after().position());
        particle.put("global_after_loss", a.after() == null ? Double.POSITIVE_INFINITY : a.after().loss());
        row("particle_history.csv", particle, true);
        if (a.round() > 0) for (int j = 0; j < Pso.DIM; j++)
            if (Pso.outside(a.raw()[j], j)) row("boundary_violations.csv", boundary(a, j), true);
        if (a.success()) row("accepted_samples.csv", solution(new Pso.Best(a.position(), a.loss(), a.simulation(),
                a.particle(), a.shares(), true)), true);
    }
    void finish(Pso.Result result) throws IOException {
        row("best_parameters.csv", solution(result.best()), result.best() != null);
        row("best_successful_parameters.csv", solution(result.thresholdBest()), result.thresholdBest() != null);
        row("boundary_summary.csv", fields("total_particle_updates", 35, "total_coordinate_updates", 210,
                "boundary_violations", result.violations(), "repaired_particles", result.repairedParticles(),
                "boundary_violation_rate_percent", result.violations() / 210.0 * 100), true);
        long valid = result.attempts().stream().filter(a -> Double.isFinite(a.loss())).count();
        var successes = result.attempts().stream().filter(Pso.Attempt::success).toList();
        row("repetition_summary.csv", fields("pso_seed", 1000 + repetition, "matsim_seed", 4711,
                "status", result.best() == null ? "FAILED" : "COMPLETED", "total_attempts", result.attempts().size(),
                "valid_evaluations", valid, "failed_evaluations", 40 - valid, "successful_threshold_count", successes.size(),
                "initial_best_kl", result.initialBest(), "final_best_kl", result.best() == null ? Double.POSITIVE_INFINITY : result.best().loss(),
                "best_simulation_id", result.best() == null ? "" : result.best().simulation(),
                "first_successful_simulation_id", successes.isEmpty() ? "" : successes.getFirst().simulation(),
                "global_best_success", result.best() != null && result.best().success(),
                "runtime_seconds", result.seconds(), "boundary_violations", result.violations(),
                "repaired_particles", result.repairedParticles(), "boundary_violation_rate_percent", result.violations() / 210.0 * 100), true);
    }
    private void row(String name, Map<String, Object> values, boolean includeData) throws IOException {
        Path file = root.resolve(name);
        boolean header = !Files.exists(file);
        try (BufferedWriter writer = Files.newBufferedWriter(file, StandardOpenOption.CREATE, StandardOpenOption.APPEND)) {
            if (header) { writer.write(csv(values.keySet())); writer.newLine(); }
            if (includeData) { writer.write(csv(values.values())); writer.newLine(); }
        }
    }
    private static String csv(Collection<?> values) {
        return String.join(",", values.stream().map(v -> "\"" + String.valueOf(v).replace("\"", "\"\"") + "\"").toList());
    }
}
