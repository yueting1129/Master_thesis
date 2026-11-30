package org.matsim.calibration.pso;

import java.nio.file.Path;
import java.util.*;

/** Fixed-budget, sequential asynchronous global-best PSO. No MATSim dependency. */
public final class Pso {
    public static final List<String> NAMES = List.of("waitingPt", "constant.car",
            "marginalUtilityOfTraveling_util_hr.car", "marginalUtilityOfTraveling_util_hr.pt",
            "constant.pt", "marginalUtilityOfTraveling_util_hr.walk");
    public static final double[] LOWER = {-.5, -1, -1, -.5, -.5, -1.5};
    public static final double[] UPPER = {0, 1, 0, 0, .5, 0};
    public static final int SIZE = 5, DIM = 6, ROUNDS = 7, BUDGET = 40;
    public interface Objective { Map<String, Double> evaluate(double[] x, Path directory) throws Exception; }
    public interface Sink {
        void initial(int particle, double[] x) throws Exception;
        void attempt(Attempt a) throws Exception;
    }
    public record Best(double[] position, double loss, int simulation, int particle,
                       Map<String, Double> shares, boolean success) {
        public Best { position = position.clone(); shares = Map.copyOf(shares); }
        @Override public double[] position() { return position.clone(); }
    }
    public record Attempt(int repetition, int simulation, int round, int particle, double inertia,
                          double[] previous, double[] oldVelocity, double[] r1, double[] r2,
                          double[] velocity, double[] raw, double[] position, double[] personal,
                          double personalLoss, Best before, Best after, double loss,
                          Map<String, Double> shares, boolean personalUpdated, boolean globalUpdated,
                          boolean success, int violations, double seconds, String failure) {}
    public record Result(List<Attempt> attempts, Best best, Best thresholdBest, double initialBest,
                         int violations, int repairedParticles, double seconds) {}
    private static final class Particle {
        double[] x, v = new double[DIM], personal;
        double loss = Double.POSITIVE_INFINITY;
        Particle(double[] x) { this.x = x.clone(); personal = x.clone(); }
    }
    public static double inertia(int round) {
        if (round < 1 || round > ROUNDS) throw new IllegalArgumentException("round");
        return .9 - (.9 - .4) * (round - 1) / (ROUNDS - 1);
    }
    public static double[][] lhs(Random random) {
        double[][] x = new double[SIZE][DIM];
        for (int j = 0; j < DIM; j++) {
            List<Double> column = new ArrayList<>();
            for (int i = 0; i < SIZE; i++)
                column.add(LOWER[j] + (UPPER[j] - LOWER[j]) * (i + random.nextDouble()) / SIZE);
            Collections.shuffle(column, random);
            for (int i = 0; i < SIZE; i++) x[i][j] = column.get(i);
        }
        return x;
    }
    public static boolean outside(double value, int j) { return value < LOWER[j] || value > UPPER[j]; }
    public static void validatePosition(double[] x) {
        if (x.length != DIM) throw new IllegalArgumentException("Expected six parameters");
        for (int j = 0; j < DIM; j++) if (!Double.isFinite(x[j]) || outside(x[j], j))
            throw new IllegalArgumentException("Invalid parameter " + NAMES.get(j));
    }
    public static double[] repair(double[] raw, Random random) {
        double[] x = raw.clone();
        for (int j = 0; j < DIM; j++) if (outside(x[j], j))
            x[j] = LOWER[j] + random.nextDouble() * (UPPER[j] - LOWER[j]);
        return x;
    }
    public static Result run(int repetition, Map<String, Double> observed, Path root,
                             Objective objective, Sink sink) throws Exception {
        return run(repetition, observed, root, objective, sink, .015);
    }
    public static Result run(int repetition, Map<String, Double> observed, Path root,
                             Objective objective, Sink sink, double klLimit) throws Exception {
        if (repetition < 1 || repetition > 9) throw new IllegalArgumentException("repetition must be 1..9");
        observed = ModeShares.validate(observed);
        long start = System.nanoTime();
        Random random = new Random(1000L + repetition);
        double[][] samples = lhs(random);
        Particle[] particles = new Particle[SIZE];
        for (int i = 0; i < SIZE; i++) {
            particles[i] = new Particle(samples[i]);
            sink.initial(i + 1, samples[i].clone());
        }
        Best best = null, initialCandidate = null, thresholdBest = null;
        List<Attempt> attempts = new ArrayList<>();
        int violations = 0, repaired = 0;
        double initialBest = Double.POSITIVE_INFINITY;
        for (int id = 1; id <= BUDGET; id++) {
            int index = (id - 1) % SIZE, round = (id - 1) / SIZE;
            Particle p = particles[index];
            double w = round == 0 ? 0 : inertia(round);
            Best before = best;
            double[] previous = p.x.clone(), oldV = p.v.clone(), r1 = new double[DIM], r2 = new double[DIM];
            double[] raw = p.x.clone();
            int count = 0;
            if (round > 0) {
                for (int j = 0; j < DIM; j++) {
                    r1[j] = random.nextDouble(); r2[j] = random.nextDouble();
                    p.v[j] = w * p.v[j] + 2 * r1[j] * (p.personal[j] - p.x[j])
                            + (best == null ? 0 : 2 * r2[j] * (best.position[j] - p.x[j]));
                    raw[j] = p.x[j] + p.v[j];
                    if (outside(raw[j], j)) count++;
                }
                p.x = repair(raw, random);
                violations += count;
                if (count > 0) repaired++;
            }
            double loss = Double.POSITIVE_INFINITY;
            Map<String, Double> shares = Map.of();
            String failure = "";
            long evalStart = System.nanoTime();
            try {
                validatePosition(p.x);
                shares = ModeShares.validate(objective.evaluate(p.x.clone(), simulationDirectory(root, id)));
                loss = ModeShares.kl(observed, shares);
                if (!Double.isFinite(loss)) throw new IllegalArgumentException("Non-finite KL divergence");
            } catch (Exception e) {
                loss = Double.POSITIVE_INFINITY;
                failure = e.getClass().getSimpleName() + ": " + e.getMessage();
            }
            double seconds = (System.nanoTime() - evalStart) / 1e9;
            boolean success = Double.isFinite(loss) && loss <= klLimit;
            // Thresholds are diagnostics only; never used in movement or best comparisons.
            if (success) for (String mode : observed.keySet())
                if (Math.abs(observed.get(mode) - shares.get(mode)) > .02) success = false;
            boolean pu = loss < p.loss, gu = false;
            Best candidate = Double.isFinite(loss) ? new Best(p.x, loss, id, index + 1, shares, success) : null;
            if (pu) { p.personal = p.x.clone(); p.loss = loss; }
            if (round == 0) {
                if (candidate != null && (initialCandidate == null || loss < initialCandidate.loss)) initialCandidate = candidate;
                if (id == SIZE) { best = initialCandidate; initialBest = best == null ? Double.POSITIVE_INFINITY : best.loss; gu = best != null; }
            } else if (candidate != null && (best == null || loss < best.loss)) { best = candidate; gu = true; }
            if (success && (thresholdBest == null || loss < thresholdBest.loss)) thresholdBest = candidate;
            Attempt a = new Attempt(repetition, id, round, index + 1, w, previous, oldV, r1, r2,
                    p.v.clone(), raw, p.x.clone(), p.personal.clone(), p.loss, before, best,
                    loss, Map.copyOf(shares), pu, gu, success, count, seconds, failure);
            attempts.add(a);
            sink.attempt(a);
        }
        return new Result(List.copyOf(attempts), best, thresholdBest, initialBest, violations, repaired,
                (System.nanoTime() - start) / 1e9);
    }
    public static Path simulationDirectory(Path root, int id) {
        return root.resolve("simulations").resolve(String.format(Locale.ROOT, "simulation_%03d", id));
    }
    private Pso() {}
}

