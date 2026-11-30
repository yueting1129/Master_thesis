package org.matsim.ga;

import java.nio.file.*;
import java.util.*;
import org.matsim.core.config.*;
import org.matsim.core.controler.Controler;
import org.matsim.core.controler.OutputDirectoryHierarchy;
import org.matsim.core.scenario.ScenarioUtils;
import org.matsim.core.utils.io.IOUtils;

/** One fresh JVM per physical attempt. No GA RNG or observed data in this process. */
public final class MatsimAdapter {
    private MatsimAdapter() {}
    public static List<Double> parameters(Config c) {
        var s=c.scoring();var modes=s.getModes();
        for(String mode:List.of("car","pt","walk"))if(!modes.containsKey(mode))throw new FailureClassifier.MappingFailure("Missing scoring mode "+mode);
        if(s.getScoringParametersPerSubpopulation().size()!=1)throw new FailureClassifier.MappingFailure("Ambiguous scoring subpopulations");
        return List.of(s.getMarginalUtlOfWaitingPt_utils_hr(),modes.get("car").getConstant(),modes.get("car").getMarginalUtilityOfTraveling(),modes.get("pt").getMarginalUtilityOfTraveling(),modes.get("pt").getConstant(),modes.get("walk").getMarginalUtilityOfTraveling());
    }
    public static void verify(Config c,Ga.Genes genes) {
        if(!parameters(c).equals(genes.values()))throw new FailureClassifier.MappingFailure("MATSim parameter mapping mismatch");
        if(c.controller().getFirstIteration()!=0||c.controller().getLastIteration()!=400||!c.controller().getMobsim().equals("qsim")||c.qsim().getNumberOfThreads()!=8||c.global().getRandomSeed()!=4711||c.replanning().getFractionOfIterationsToDisableInnovation()!=0.8)throw new FailureClassifier.MappingFailure("MATSim settings mismatch");
    }
    public static Config prepare(Path base,Path output,Ga.Genes genes) {
        Config c=ConfigUtils.loadConfig(base.toString());parameters(c);
        // Keep input references valid when the generated configuration is archived elsewhere.
        c.network().setInputFile(c.network().getInputFileURL(c.getContext()).toString());
        c.plans().setInputFile(c.plans().getInputFileURL(c.getContext()).toString());
        if(c.facilities().getInputFile()!=null)c.facilities().setInputFile(c.facilities().getInputFileURL(c.getContext()).toString());
        if(c.transit().getTransitScheduleFile()!=null)c.transit().setTransitScheduleFile(c.transit().getTransitScheduleFileURL(c.getContext()).toString());
        if(c.transit().getVehiclesFile()!=null)c.transit().setVehiclesFile(c.transit().getVehiclesFileURL(c.getContext()).toString());
        var s=c.scoring();var modes=s.getModes();var x=genes.values();
        s.setMarginalUtlOfWaitingPt_utils_hr(x.get(0));modes.get("car").setConstant(x.get(1));modes.get("car").setMarginalUtilityOfTraveling(x.get(2));
        modes.get("pt").setMarginalUtilityOfTraveling(x.get(3));modes.get("pt").setConstant(x.get(4));modes.get("walk").setMarginalUtilityOfTraveling(x.get(5));
        c.controller().setFirstIteration(0);c.controller().setLastIteration(400);c.controller().setMobsim("qsim");c.qsim().setNumberOfThreads(8);
        c.global().setRandomSeed(4711);c.replanning().setFractionOfIterationsToDisableInnovation(0.8);
        c.controller().setOutputDirectory(output.toAbsolutePath().toString());
        c.controller().setOverwriteFileSetting(OutputDirectoryHierarchy.OverwriteFileSetting.failIfDirectoryExists);
        // Storage-only overrides requested for calibration: retain final analysis data, not iteration dumps.
        c.controller().setWriteEventsInterval(0);
        c.controller().setWritePlansInterval(0);
        c.controller().setWriteSnapshotsInterval(0);
        c.controller().setCreateGraphsInterval(0);
        c.controller().setWriteTripsInterval(400);
        verify(c,genes);return c;
    }
    public static void main(String[] args) throws Exception {
        Path base=Path.of(args[0]),attempt=Path.of(args[1]);List<Double> values=new ArrayList<>();for(int j=2;j<8;j++)values.add(Double.parseDouble(args[j]));
        var genes=new Ga.Genes(values);Path output=attempt.resolve("output");
        try {
            ExecutionEnvironment.record(attempt.resolve("runtime_environment.properties"));
            Config config=prepare(base,output,genes);
            new ConfigWriter(config).write(attempt.resolve("generated_config.xml").toString());
            verify(ConfigUtils.loadConfig(attempt.resolve("generated_config.xml").toString()),genes);
            var controler=new Controler(ScenarioUtils.loadScenario(config));
            long simulationStart=System.nanoTime();
            try {controler.run();}
            finally {Files.writeString(attempt.resolve("matsim_runtime_seconds.txt"),Double.toString(Calibration.seconds(simulationStart)));}
            Config effective;
            try {
                DataFiles.configXml(output.resolve("output_config.xml"));
                effective=ConfigUtils.loadConfig(output.resolve("output_config.xml").toString());
            } catch(Exception e) {
                Files.writeString(attempt.resolve("execution_status.txt"),"INVALID_OUTPUT\nInvalid effective output_config.xml: "+e);System.exit(2);return;
            }
            verify(effective,genes);
            // Preserve base compression settings. Convert the archived trip stream only, after MATSim.
            Path zst=output.resolve("output_trips.csv.zst");
            if(!Files.exists(output.resolve("output_trips.csv"))&&!Files.exists(output.resolve("output_trips.csv.gz"))&&Files.exists(zst)) {
                try(var reader=IOUtils.getBufferedReader(zst.toString());var writer=IOUtils.getBufferedWriter(output.resolve("output_trips.csv.gz").toString())) {reader.transferTo(writer);}
                catch(Exception e) {Files.writeString(attempt.resolve("archival_problem.txt"),"Trip conversion failed: "+e);}
            }
            Files.writeString(attempt.resolve("execution_status.txt"),"SUCCESS");
        } catch(Throwable failure) {
            // Unknown runtime exceptions are not guessed to be candidate-related.
            String status=FailureClassifier.classify(failure).name();
            Files.writeString(attempt.resolve("execution_status.txt"),status+"\n"+failure);
            failure.printStackTrace();System.exit(1);
        }
    }
}
