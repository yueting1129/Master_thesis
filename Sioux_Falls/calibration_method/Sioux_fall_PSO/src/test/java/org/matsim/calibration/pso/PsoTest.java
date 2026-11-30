package org.matsim.calibration.pso;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class PsoTest {
    @TempDir Path temp;
    final Map<String, Double> observed = Map.of("car", .5, "pt", .3, "walk", .2);
    final Pso.Sink silent = new Pso.Sink() {
        public void initial(int id, double[] x) {}
        public void attempt(Pso.Attempt a) {}
    };
    Map<String, Double> distribution(double car) { return Map.of("car", car, "pt", .8 - car, "walk", .2); }
    Pso.Result run(Pso.Objective objective) throws Exception { return Pso.run(1, observed, temp, objective, silent); }
    @Test void lhsStratifiesEveryDimensionAndSeedsAreIndependent() {
        Set<String> starts = new HashSet<>();
        for (int r = 1; r <= 9; r++) {
            double[][] x = Pso.lhs(new Random(1000 + r));
            assertEquals(5, x.length); starts.add(Arrays.deepToString(x));
            assertTrue(Arrays.deepEquals(x, Pso.lhs(new Random(1000 + r))));
            for (int j = 0; j < 6; j++) {
                Set<Integer> bins = new HashSet<>();
                for (double[] point : x) { Pso.validatePosition(point);
                    bins.add((int)((point[j] - Pso.LOWER[j]) / (Pso.UPPER[j] - Pso.LOWER[j]) * 5)); }
                assertEquals(Set.of(0, 1, 2, 3, 4), bins);
            }
        }
        assertEquals(9, starts.size());
    }
    @Test void budgetScheduleZeroVelocitiesAndNoEarlyStop() throws Exception {
        Pso.Result result = run((x, p) -> observed);
        assertEquals(40, result.attempts().size());
        assertEquals(40, result.attempts().stream().filter(Pso.Attempt::success).count());
        assertEquals(.9, Pso.inertia(1)); assertEquals(.4, Pso.inertia(7));
        for (int id = 1; id <= 40; id++) {
            var a = result.attempts().get(id - 1);
            assertEquals((id - 1) / 5, a.round()); assertEquals((id - 1) % 5 + 1, a.particle());
            if (id <= 5) assertArrayEquals(new double[6], a.velocity());
            else assertEquals(Pso.inertia(a.round()), a.inertia());
        }
        assertEquals(1, result.best().simulation()); // Equal losses retain historical best.
    }
    @Test void asynchronousBestAndFullVelocityEquation() throws Exception {
        AtomicInteger id = new AtomicInteger();
        var result = run((x, p) -> distribution(.7 - .004 * id.incrementAndGet()));
        boolean largeVelocity = false;
        for (int k = 5; k < 40; k++) {
            var a = result.attempts().get(k);
            assertEquals(k, a.before().simulation());
            assertEquals(k + 1, a.after().simulation());
            var previous = result.attempts().get(k - 5);
            assertArrayEquals(previous.position(), a.previous());
            assertArrayEquals(previous.velocity(), a.oldVelocity());
            assertEquals(6, Arrays.stream(a.r1()).distinct().count());
            assertEquals(6, Arrays.stream(a.r2()).distinct().count());
            for (int j = 0; j < 6; j++) {
                double expected = a.inertia() * a.oldVelocity()[j]
                        + 2 * a.r1()[j] * (previous.personal()[j] - a.previous()[j])
                        + 2 * a.r2()[j] * (a.before().position()[j] - a.previous()[j]);
                assertEquals(expected, a.velocity()[j]);
                assertEquals(a.previous()[j] + expected, a.raw()[j]);
                if (!Pso.outside(a.raw()[j], j)) assertEquals(a.raw()[j], a.position()[j]);
                largeVelocity |= Math.abs(expected) > .5 * (Pso.UPPER[j] - Pso.LOWER[j]);
            }
        }
        assertTrue(largeVelocity);
    }
    @Test void worsePositionsPersistAndBestsNeverIncrease() throws Exception {
        AtomicInteger id = new AtomicInteger();
        var result = run((x, p) -> distribution(id.incrementAndGet() <= 5 ? .51 : .7));
        for (int k = 5; k < 40; k++) {
            var a = result.attempts().get(k); var old = result.attempts().get(k - 5);
            assertArrayEquals(old.position(), a.previous());
            assertEquals(old.personalLoss(), a.personalLoss());
            assertFalse(a.personalUpdated()); assertFalse(a.globalUpdated());
            assertTrue(a.loss() > a.personalLoss());
        }
        assertEquals(1, result.best().simulation());
    }
    @Test void boundaryRepairChangesOnlyViolationsAndIncludesEndpoints() {
        double[] raw = {-.5, 1, -.2, -4, .6, -1.5};
        double[] repaired = Pso.repair(raw, new Random(1001));
        Pso.validatePosition(repaired);
        for (int j : new int[]{0, 1, 2, 5}) assertEquals(raw[j], repaired[j]);
        assertNotEquals(raw[3], repaired[3]); assertNotEquals(raw[4], repaired[4]);
        assertEquals(-4, raw[3]);
    }
    @Test void diagnosticsCountCoordinatesNotParticlesEvenOnFailure() throws Exception {
        AtomicInteger id = new AtomicInteger();
        var result = run((x, p) -> { if (id.incrementAndGet() % 3 == 0) throw new Exception("mock failure");
            return distribution(.55 + .1 * Math.abs(x[0])); });
        int coordinates = 0, particles = 0; boolean multiple = false;
        for (var a : result.attempts()) {
            Pso.validatePosition(a.position());
            int count = 0;
            if (a.round() > 0) for (int j = 0; j < 6; j++) if (Pso.outside(a.raw()[j], j)) count++;
            assertEquals(count, a.violations());
            coordinates += count; if (count > 0) particles++; multiple |= count > 1;
        }
        assertTrue(multiple); assertEquals(coordinates, result.violations()); assertEquals(particles, result.repairedParticles());
        assertTrue(coordinates <= 210); assertTrue(particles <= 35); assertEquals(40, id.get());
    }
    @Test void failedInitialisationDisablesSocialUntilFirstFiniteLoss() throws Exception {
        AtomicInteger id = new AtomicInteger();
        var result = run((x, p) -> { if (id.incrementAndGet() <= 5) throw new Exception("initial failure"); return observed; });
        assertNull(result.attempts().get(4).after());
        var sixth = result.attempts().get(5);
        assertArrayEquals(new double[6], sixth.velocity()); assertEquals(6, sixth.after().simulation());
        assertEquals(6, result.attempts().get(6).before().simulation());
        assertEquals(40, id.get());
    }
    @Test void allFailuresStillConsumeFortyAttemptsAndProduceNoSolution() throws Exception {
        var result = run((x, p) -> { throw new Exception("always fails"); });
        assertNull(result.best()); assertNull(result.thresholdBest());
        assertEquals(40, result.attempts().size());
        assertTrue(result.attempts().stream().allMatch(a -> !a.personalUpdated() && !a.globalUpdated() && !a.failure().isEmpty()));
        PsoOutput output = new PsoOutput(temp.resolve("failed"), 1, observed); output.finish(result);
        assertEquals(1, Files.readAllLines(temp.resolve("failed/best_parameters.csv")).size());
    }
    @Test void finalBestIsMinimumAcrossAllAttemptsAndVectorsAreIndependent() throws Exception {
        var result = run((x, p) -> distribution(.5 + .2 * Math.abs(x[0])));
        assertEquals(result.attempts().stream().mapToDouble(Pso.Attempt::loss).min().orElseThrow(), result.best().loss());
        double first = result.best().position()[0]; double[] copy = result.best().position(); copy[0] = 999;
        assertEquals(first, result.best().position()[0]);
        for (var a : result.attempts()) assertNotSame(a.position(), a.personal());
    }
    @Test void nineRepetitionsHaveIndependentStatesSeedsAndUniqueDirectories() throws Exception {
        Set<Path> paths = new HashSet<>(); Set<String> starts = new HashSet<>();
        for (int r = 1; r <= 9; r++) {
            Path root = temp.resolve("repetition_" + r);
            var result = Pso.run(r, observed, root, (x, p) -> { assertTrue(paths.add(p)); return observed; }, silent);
            starts.add(Arrays.toString(result.attempts().getFirst().position()));
            assertArrayEquals(Pso.lhs(new Random(1000 + r))[0], result.attempts().getFirst().position());
            assertEquals(1, result.best().simulation()); assertEquals(40, result.attempts().size());
        }
        assertEquals(360, paths.size()); assertEquals(9, starts.size());
    }
    @Test void strictDistributionsAndZeroRules() {
        assertEquals(0, ModeShares.kl(Map.of("a", 1., "b", 0.), Map.of("a", 1., "b", 0.)));
        assertEquals(Double.POSITIVE_INFINITY, ModeShares.kl(Map.of("a", 1., "b", 0.), Map.of("a", 0., "b", 1.)));
        assertThrows(IllegalArgumentException.class, () -> ModeShares.validate(Map.of("a", 50., "b", 50.)));
        assertThrows(IllegalArgumentException.class, () -> ModeShares.validate(Map.of("a", Double.NaN)));
        assertThrows(IllegalArgumentException.class, () -> ModeShares.validate(Map.of("a", .9)));
        assertThrows(IllegalArgumentException.class, () -> ModeShares.kl(observed, Map.of("other", 1.)));
        assertEquals(1., ModeShares.validate(Map.of("a", .5, "b", .5000001)).values().stream().mapToDouble(x -> x).sum(), 1e-15);
    }
    @Test void nonFiniteAndMalformedObjectivesFailWithoutReplacement() throws Exception {
        AtomicInteger id = new AtomicInteger();
        var result = run((x, p) -> switch (id.incrementAndGet() % 4) {
            case 0 -> Map.of("car", 0., "pt", .8, "walk", .2);
            case 1 -> Map.of("car", Double.NaN);
            case 2 -> Map.of("car", .1);
            default -> Map.of("wrong", 1.);
        });
        assertNull(result.best()); assertEquals(40, id.get());
    }
    @Test void readsIteration400ByNameAndRejectsMissingOrDuplicateRows() throws Exception {
        Path file = temp.resolve("modestats.csv");
        Files.writeString(file, "iteration;walk;car;pt\n399;0.1;0.8;0.1\n400;0.2;0.5;0.3\n");
        assertEquals(observed, ModeShares.iteration400(file));
        Files.writeString(file, "iteration,car,pt,walk\n399,0.5,0.3,0.2\n");
        assertThrows(IllegalArgumentException.class, () -> ModeShares.iteration400(file));
        Files.writeString(file, "iteration,car,pt,walk\n400,0.5,0.3,0.2\n400,0.5,0.3,0.2\n");
        assertThrows(IllegalArgumentException.class, () -> ModeShares.iteration400(file));
        Files.writeString(file, "mode,share\nwalk,0.2\ncar,0.5\npt,0.3\n");
        assertEquals(observed, ModeShares.reference(file));
    }
    @Test void outputsAreIncrementalAndRefuseOverwrite() throws Exception {
        Path root = temp.resolve("repetition_1"); PsoOutput out = new PsoOutput(root, 1, observed);
        AtomicInteger id = new AtomicInteger();
        var result = Pso.run(1, observed, root, (x, p) -> {
            int n = id.incrementAndGet();
            if (n > 1) assertEquals(n, Files.readAllLines(root.resolve("calibration_history.csv")).size());
            return observed;
        }, out);
        out.finish(result);
        assertEquals(41, Files.readAllLines(root.resolve("calibration_history.csv")).size());
        assertEquals(41, Files.readAllLines(root.resolve("accepted_samples.csv")).size());
        assertEquals(6, Files.readAllLines(root.resolve("initial_samples.csv")).size());
        assertThrows(FileAlreadyExistsException.class, () -> new PsoOutput(root, 1, observed));
    }
    @Test void actualMatsimConfigurationOverridesOnlyRequiredSettings() {
        Path base = Path.of("scenarios/siouxfalls-2014/config_default.xml");
        var original = org.matsim.core.config.ConfigUtils.loadConfig(base.toAbsolutePath().toString());
        double[] x = {-.3, .6, -.7, -.4, .3, -.9};
        var config = MatsimEvaluation.configuration(base, temp.resolve("output"), x);
        assertEquals(0, config.controller().getFirstIteration()); assertEquals(400, config.controller().getLastIteration());
        assertEquals(4711, config.global().getRandomSeed()); assertEquals(.8, config.replanning().getFractionOfIterationsToDisableInnovation());
        assertEquals(x[0], config.scoring().getMarginalUtlOfWaitingPt_utils_hr());
        assertEquals(x[1], config.scoring().getModes().get("car").getConstant());
        assertEquals(x[2], config.scoring().getModes().get("car").getMarginalUtilityOfTraveling());
        assertEquals(x[3], config.scoring().getModes().get("pt").getMarginalUtilityOfTraveling());
        assertEquals(x[4], config.scoring().getModes().get("pt").getConstant());
        assertEquals(x[5], config.scoring().getModes().get("walk").getMarginalUtilityOfTraveling());
        for (String group : List.of("qsim", "network", "plans", "facilities", "transit"))
            assertEquals(original.getModules().get(group).getParams(), config.getModules().get(group).getParams());
        assertEquals(original.getContext(), config.getContext());
    }
    @Test void successThresholdsNeverReplaceTheLowerKlGlobalBest() throws Exception {
        AtomicInteger id = new AtomicInteger();
        Map<String, Double> thresholdPass = Map.of("car", .481, "pt", .3, "walk", .219);
        Map<String, Double> lowerKlButNotSuccess = Map.of("car", .521, "pt", .2874, "walk", .1916);
        var result = run((x, p) -> id.incrementAndGet() == 1 ? thresholdPass : lowerKlButNotSuccess);
        assertEquals(2, result.best().simulation()); assertFalse(result.best().success());
        assertEquals(1, result.thresholdBest().simulation()); assertTrue(result.thresholdBest().success());
        assertTrue(result.best().loss() < result.thresholdBest().loss());
        assertEquals(40, id.get());
    }
    @Test void failedUpdatesKeepNewPositionVelocityAndHistoricalPersonalBest() throws Exception {
        AtomicInteger id = new AtomicInteger();
        var result = run((x, p) -> { if (id.incrementAndGet() > 5) throw new Exception("update failure");
            return distribution(.55 + .1 * Math.abs(x[0])); });
        for (int k = 5; k < 40; k++) {
            var a = result.attempts().get(k); var old = result.attempts().get(k - 5);
            assertArrayEquals(old.position(), a.previous()); assertArrayEquals(old.velocity(), a.oldVelocity());
            assertArrayEquals(old.personal(), a.personal()); assertEquals(old.personalLoss(), a.personalLoss());
            assertFalse(a.personalUpdated()); assertFalse(a.globalUpdated());
        }
    }
}
