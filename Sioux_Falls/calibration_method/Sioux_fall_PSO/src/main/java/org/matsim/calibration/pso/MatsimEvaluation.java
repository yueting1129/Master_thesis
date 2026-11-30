package org.matsim.calibration.pso;

import org.matsim.core.config.*;
import org.matsim.core.controler.Controler;
import org.matsim.core.controler.OutputDirectoryHierarchy;
import org.matsim.core.scenario.ScenarioUtils;
import java.nio.file.*;
import java.util.*;

/** One fresh JVM per attempt: MATSim errors and static state cannot contaminate later attempts. */
public final class MatsimEvaluation implements Pso.Objective {
    private final Path base;
    public MatsimEvaluation(Path base) { this.base = base.toAbsolutePath(); }
    @Override public Map<String, Double> evaluate(double[] x, Path directory) throws Exception {
        Files.createDirectories(directory.getParent());
        Files.createDirectory(directory); // Refuse reuse even when the old directory is empty.
        List<String> command = new ArrayList<>(List.of(
                Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-cp", System.getProperty("java.class.path"), MatsimEvaluation.class.getName(),
                base.toString(), directory.toAbsolutePath().toString()));
        for (double value : x) command.add(Double.toString(value));
        Properties launch = new Properties();
        for (int i = 0; i < command.size(); i++) launch.setProperty("argument." + i, command.get(i));
        try (var writer = Files.newBufferedWriter(directory.resolve("launch_command.properties"))) { launch.store(writer, "Launch arguments in order"); }
        Process process = new ProcessBuilder(command).redirectErrorStream(true)
                .redirectOutput(directory.resolve("simulation.log").toFile()).start();
        int exit;
        try { exit = process.waitFor(); }
        catch (InterruptedException e) { process.destroyForcibly(); Thread.currentThread().interrupt(); throw e; }
        if (exit != 0) throw new IllegalStateException("MATSim exit " + exit + "; see " + directory.resolve("simulation.log"));
        SimulationOutputs.finish(directory);
        Path output = directory.resolve("output");
        try (var paths = Files.list(output)) {
            List<Path> files = paths.filter(p -> p.getFileName().toString().equals("modestats.csv")
                    || p.getFileName().toString().endsWith(".modestats.csv")).toList();
            if (files.size() != 1) throw new IllegalStateException("Expected one modestats.csv; found " + files.size());
            return ModeShares.iteration400(files.getFirst());
        }
    }
    static Config configuration(Path base, Path output, double[] x) {
        Pso.validatePosition(x);
        Config config = ConfigUtils.loadConfig(base.toAbsolutePath().toString());
        config.controller().setFirstIteration(0);
        config.controller().setLastIteration(400);
        config.replanning().setFractionOfIterationsToDisableInnovation(.8);
        config.global().setRandomSeed(4711);
        config.controller().setOutputDirectory(output.toAbsolutePath().toString());
        config.controller().setOverwriteFileSetting(OutputDirectoryHierarchy.OverwriteFileSetting.failIfDirectoryExists);
        config.scoring().setMarginalUtlOfWaitingPt_utils_hr(x[0]);
        config.scoring().getModes().get("car").setConstant(x[1]);
        config.scoring().getModes().get("car").setMarginalUtilityOfTraveling(x[2]);
        config.scoring().getModes().get("pt").setMarginalUtilityOfTraveling(x[3]);
        config.scoring().getModes().get("pt").setConstant(x[4]);
        config.scoring().getModes().get("walk").setMarginalUtilityOfTraveling(x[5]);
        return config;
    }
    public static void main(String[] args) throws Exception {
        if (args.length != 8) throw new IllegalArgumentException("baseConfig attemptDirectory sixParameters");
        Path directory = Path.of(args[1]);
        Properties jvm = new Properties();
        var arguments = java.lang.management.ManagementFactory.getRuntimeMXBean().getInputArguments();
        for (int i = 0; i < arguments.size(); i++) jvm.setProperty("argument." + i, arguments.get(i));
        jvm.setProperty("java.version", System.getProperty("java.version"));
        try (var writer = Files.newBufferedWriter(directory.resolve("actual_jvm_arguments.properties"))) { jvm.store(writer, "Actual JVM arguments"); }
        double[] x = new double[Pso.DIM];
        for (int j = 0; j < Pso.DIM; j++) x[j] = Double.parseDouble(args[j + 2]);
        Config config = configuration(Path.of(args[0]), directory.resolve("output"), x);
        new ConfigWriter(config).write(directory.resolve("actual_config.xml").toString());
        Files.writeString(directory.resolve("actual_config_context.txt"), config.getContext().toExternalForm());
        new Controler(ScenarioUtils.loadScenario(config)).run();
    }
}
