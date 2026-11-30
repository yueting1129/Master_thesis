package org.matsim.project.calibration;

import java.nio.file.*;
import java.util.*;
import org.matsim.core.config.*;
import org.matsim.core.controler.Controler;

public final class MATSimRunner implements ABCMCMC.Simulator {
    private final CalibrationConfig settings;
    final int lastIteration;
    final char delimiter;
    public MATSimRunner(CalibrationConfig settings) {
        this.settings=settings;
        Config base=ConfigUtils.loadConfig(settings.base.toString());
        validateModel(base);
        lastIteration=base.controller().getLastIteration();
        String separator=base.global().getDefaultDelimiter();
        if(separator.length()!=1) throw new IllegalArgumentException("CSV delimiter must have one character");
        delimiter=separator.charAt(0);
    }
    static void validateModel(Config config) {
        if(config.scoring().getScoringParametersPerSubpopulation().size()!=1 || config.scoring().getScoringParameters(null)==null)
            throw new IllegalArgumentException("Calibration requires one default scoring parameter set; inspect subpopulations");
        for(String mode:List.of("car","pt","walk")) if(!config.scoring().getModes().containsKey(mode)) throw new IllegalArgumentException("Missing scoring mode "+mode);
        if(config.controller().getWriteTripsInterval()<=0) throw new IllegalArgumentException("Base config disables trip output");
    }
    static void configure(Config config,double[] values,long seed,Path output) {
        validateModel(config);
        config.scoring().setMarginalUtlOfWaitingPt_utils_hr(values[0]);
        var modes=config.scoring().getModes();
        modes.get("car").setConstant(values[1]); modes.get("car").setMarginalUtilityOfTraveling(values[2]);
        modes.get("pt").setMarginalUtilityOfTraveling(values[3]); modes.get("pt").setConstant(values[4]);
        modes.get("walk").setMarginalUtilityOfTraveling(values[5]);
        config.global().setRandomSeed(seed); config.controller().setOutputDirectory(output.toString());
        config.controller().setWriteEventsInterval(0);
        config.controller().setWritePlansInterval(0);
        config.controller().setWriteEventsUntilIteration(-1);
        config.controller().setWritePlansUntilIteration(-1);
        config.controller().setWriteSnapshotsInterval(0);
        config.controller().setWriteTripsInterval(Math.max(1,config.controller().getLastIteration()));
        config.scoring().setWriteExperiencedPlans(false);
    }
    public ABCMCMC.Attempt run(int id,double[] values) {
        Path directory=settings.output.resolve(String.format(Locale.ROOT,"simulation-%03d",id));
        long started=System.nanoTime(); Process process=null;
        try {
            Files.createDirectory(directory);
            Path raw=directory.resolve("raw");
            List<String> command=command(settings,raw,values);
            long matsimStarted=System.nanoTime();
            process=new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(directory.resolve("simulation.log").toFile()).start();
            int exit=process.waitFor();
            Files.writeString(directory.resolve("runtime.csv"),"matsimRuntimeSeconds\n"+seconds(matsimStarted)+"\n");
            if(exit!=0) throw new java.io.IOException("MATSim exited with code "+exit);
            verifyAppliedConfig(ConfigUtils.loadConfig(OutputReader.find(raw,"output_config.xml").toString()),values,settings.matsimSeed,raw);
            var shares=OutputReader.read(OutputReader.find(raw,"modestats.csv"),delimiter,lastIteration);
            OutputReader.summarizeTrips(OutputReader.trips(raw),delimiter,directory.resolve("mode_share_by_distance.csv"));
            return new ABCMCMC.Attempt(shares,seconds(started),"SUCCESS","",directory);
        } catch(Exception e) {
            if(e instanceof InterruptedException) { if(process!=null) process.destroyForcibly(); Thread.currentThread().interrupt(); }
            return new ABCMCMC.Attempt(null,seconds(started),"FAILED",e.toString(),directory);
        }
    }
    static void verifyAppliedConfig(Config config,double[] expected,long seed,Path output) {
        var modes=config.scoring().getModes();
        double[] actual={config.scoring().getMarginalUtlOfWaitingPt_utils_hr(),modes.get("car").getConstant(),
                modes.get("car").getMarginalUtilityOfTraveling(),modes.get("pt").getMarginalUtilityOfTraveling(),
                modes.get("pt").getConstant(),modes.get("walk").getMarginalUtilityOfTraveling()};
        for(int i=0;i<actual.length;i++) if(Double.compare(expected[i],actual[i])!=0)
            throw new IllegalStateException("MATSim parameter mismatch: "+CalibrationConfig.PARAMETERS.get(i)+" expected="+expected[i]+" actual="+actual[i]);
        if(config.global().getRandomSeed()!=seed) throw new IllegalStateException("MATSim random seed mismatch");
        if(!Path.of(config.controller().getOutputDirectory()).toAbsolutePath().normalize().equals(output.toAbsolutePath().normalize()))
            throw new IllegalStateException("MATSim output directory mismatch");
    }
    static List<String> command(CalibrationConfig settings,Path raw,double[] values) {
        List<String> command=new ArrayList<>();
        command.add(settings.java); command.addAll(settings.jvmArguments());
        command.addAll(List.of("-cp",settings.jar.toString(),MATSimRunner.class.getName(),settings.base.toString(),raw.toString(),Long.toString(settings.matsimSeed)));
        for(double value:values) command.add(Double.toString(value));
        return List.copyOf(command);
    }
    static void writeArguments(Path path,String prefix,List<String> arguments) throws java.io.IOException {
        Properties properties=new Properties();
        properties.setProperty(prefix+".count",Integer.toString(arguments.size()));
        for(int i=0;i<arguments.size();i++) properties.setProperty(prefix+"."+i,arguments.get(i));
        try(var writer=Files.newBufferedWriter(path,StandardOpenOption.CREATE_NEW)) { properties.store(writer,"Ordered argument vector (not shell syntax)"); }
    }
    static double seconds(long start) { return (System.nanoTime()-start)/1e9; }
    /** Child JVM entry point. Loading the original URL preserves all relative input resolutions. */
    public static void main(String[] args) throws Exception {
        if(args.length!=9) throw new IllegalArgumentException("Expected base, output, seed and six values");
        Path output=Path.of(args[1]);
        if(Files.exists(output)) throw new IllegalArgumentException("Output already exists: "+output);
        // Runtime input arguments include JVM options injected through the environment.
        Config config=ConfigUtils.loadConfig(args[0]);
        double[] values=new double[6]; for(int i=0;i<6;i++) values[i]=Double.parseDouble(args[i+3]);
        configure(config,values,Long.parseLong(args[2]),output);
        Controler controller=new Controler(config);
        controller.addOverridingModule(new org.matsim.core.controler.AbstractModule() {
            @Override public void install() {
                bind(org.matsim.core.controler.corelisteners.DumpDataAtEnd.class).to(CompactDump.class);
            }
        });
        controller.run();
    }
    /** Only export the config needed for verification and move the final, complete trips. */
    public static final class CompactDump implements org.matsim.core.controler.corelisteners.DumpDataAtEnd,
            org.matsim.core.controler.listener.ShutdownListener {
        @com.google.inject.Inject Config config;
        @com.google.inject.Inject org.matsim.core.controler.OutputDirectoryHierarchy io;
        @Override public void notifyShutdown(org.matsim.core.controler.events.ShutdownEvent event) {
            if(event.isUnexpected()) return;
            new ConfigWriter(config).write(io.getOutputFilename(Controler.DefaultFiles.config,
                    org.matsim.core.config.groups.ControllerConfigGroup.CompressionType.none));
            try {
                Files.move(Path.of(io.getIterationFilename(event.getIteration(),Controler.DefaultFiles.tripscsv)),
                        Path.of(io.getOutputFilename(Controler.DefaultFiles.tripscsv)));
            } catch(java.io.IOException e) { throw new java.io.UncheckedIOException(e); }
        }
    }
}
