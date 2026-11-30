package org.matsim.ga;

import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import org.matsim.core.config.*;

public final class RunGa {
    private RunGa() {}
    private static void validateMappings(Settings settings,Path validation) throws Exception {
        Files.createDirectories(validation);
        var base=ConfigUtils.loadConfig(settings.base().toString());var original=MatsimAdapter.parameters(base);
        DataFiles.row(validation.resolve("mapping_report.csv"),"parameter","base_value","lower","upper");
        for(int j=0;j<6;j++)DataFiles.row(validation.resolve("mapping_report.csv"),Ga.NAMES.get(j),original.get(j),Ga.LOWER.get(j),Ga.UPPER.get(j));
        Files.writeString(validation.resolve("configuration_notes.txt"),"No existing calibration implementation/bounds found in this repository. Bounds are taken from the supplied specification.\nBase innovation fraction="+base.replanning().getFractionOfIterationsToDisableInnovation()+"; calibration explicitly sets 0.8.\nBase compression="+base.controller().getCompressionType()+"; unchanged. Archived zst trips are converted after simulation.\nLegacy base XML modules planCalcScore/controler/strategy are interpreted by MATSim 2026 as scoring/controller/replanning.\n");
        // Verify every parameter, both boundaries and an interior point, through serialization.
        for(int i=0;i<3;i++) {
            List<Double> x=new ArrayList<>();for(int j=0;j<6;j++)x.add(i==0?Ga.LOWER.get(j):i==1?Ga.UPPER.get(j):Ga.LOWER.get(j)+0.37*(Ga.UPPER.get(j)-Ga.LOWER.get(j)));
            var genes=new Ga.Genes(x);var config=MatsimAdapter.prepare(settings.base(),validation.resolve("unused_output_"+i),genes);
            Path generated=validation.resolve("mapping_"+i+".xml");new ConfigWriter(config).write(generated.toString());MatsimAdapter.verify(ConfigUtils.loadConfig(generated.toString()),genes);
        }
    }
    private static void failure(Path dir,Exception error) throws Exception {
        failure(dir,error,"OBSERVED_DATA_VALIDATION_FAILED");
    }
    private static void failure(Path dir,Exception error,String status) throws Exception {
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("calibration.log"),Instant.now()+" "+status+" "+error+"\nconsumed_simulation_budget=0\n",StandardOpenOption.CREATE,StandardOpenOption.APPEND);
        DataFiles.row(dir.resolve("run_summary.csv"),"completion","status","counted_evaluations","physical_attempts","error");
        DataFiles.row(dir.resolve("run_summary.csv"),"INCOMPLETE",status,0,0,error);
    }
    public static void prepare(Path configDirectory) throws Exception {
        List<Settings> settings=new ArrayList<>();for(int i=1;i<=9;i++)settings.add(Settings.load(configDirectory.resolve("ga_"+i+".properties")));
        var first=settings.getFirst();Path root=first.output().getParent();Files.createDirectories(root);
        DataFiles.Reference reference;
        try {reference=DataFiles.reference(first.observed());}catch(Exception e){failure(root.resolve("validation_failure_"+System.currentTimeMillis()),e);throw e;}
        for(var s:settings)if(!Files.isSameFile(s.observed(),first.observed())||!Files.isSameFile(s.base(),first.base())||!s.output().getParent().equals(root))throw new IllegalStateException("Repetitions do not share experiment inputs");
        Path manifest=root.resolve("observed_data_manifest.csv");
        if(Files.exists(manifest)) {
            try {reference.verify(manifest);}catch(Exception e){failure(root.resolve("validation_failure_"+System.currentTimeMillis()),e);throw e;}
        } else {
            Path lock=root.resolve(".manifest.lock");Files.createFile(lock);
            try {Path temp=root.resolve("observed_data_manifest.csv.tmp");if(Files.exists(temp))throw new IllegalStateException("Incomplete previous manifest creation");reference.writeManifest(temp);Files.move(temp,manifest);}finally{Files.delete(lock);}
        }
        Path validation=root.resolve("validation_"+System.currentTimeMillis());Files.createDirectory(validation);
        ExecutionEnvironment.record(validation.resolve("runtime_environment.properties"));
        try {validateMappings(first,validation);}catch(Exception e){failure(validation,e,"CONFIGURATION_VALIDATION_FAILED");throw e;}
        for(var s:settings)try(var writer=Files.newBufferedWriter(validation.resolve("ga_"+s.repetition()+".properties"))){s.values().store(writer,"Validated settings; no simulations executed");}
        System.out.println("VALIDATION_COMPLETE; simulation budget consumed=0; "+validation);
    }
    public static void run(Path file) throws Exception {
        Settings settings=Settings.load(file);Path out=settings.output();
        if(Files.exists(out))throw new IllegalStateException("Refusing existing results: "+out);
        Files.createDirectory(out); // Common experiment directory must already have been prepared.
        ExecutionEnvironment.record(out.resolve("runtime_environment.properties"));
        DataFiles.Reference reference;
        try {reference=DataFiles.reference(settings.observed());reference.verify(out.getParent().resolve("observed_data_manifest.csv"));reference.writeManifest(out.resolve("observed_data_manifest.csv"));OutputRetention.distanceShares(reference.tripFile(),out.resolve("observed_mode_share_by_distance.csv"));}
        catch(Exception e){failure(out,e);throw e;}
        try(var writer=Files.newBufferedWriter(out.resolve("run_settings.properties"))){settings.values().store(writer,"Validated fixed experimental settings");}
        for(var e:reference.manifest())if(e.get(5).equals("UNAVAILABLE"))Files.writeString(out.resolve("calibration.log"),"Optional reference unavailable: "+e.get(0)+"\n",StandardOpenOption.CREATE,StandardOpenOption.APPEND);
        try {validateMappings(settings,out.resolve("configuration_validation"));}
        catch(Exception e){failure(out,e,"CONFIGURATION_VALIDATION_FAILED");throw e;}
        var calibration=new Calibration(out,reference.target(),settings.seed(),Calibration.matsim(settings));
        boolean complete=calibration.run();
        PostAnalysis.run(out,reference,complete);
        if(!complete)throw new IllegalStateException("Repetition incomplete; see "+out.resolve("calibration.log"));
    }
    public static void main(String[] args) throws Exception {
        if(args.length!=2)throw new IllegalArgumentException("Usage: RunGa --prepare calibration | --run calibration/ga_N.properties | --all calibration | --plot calibration/ga_N.properties");
        switch(args[0]) {
            case "--prepare" -> prepare(Path.of(args[1]));
            case "--run" -> run(Path.of(args[1]));
            case "--plot" -> System.out.println("FIGURES_COMPLETE: "+PlotGaResults.generate(Settings.load(Path.of(args[1]))));
            case "--all" -> {for(int i=1;i<=9;i++)run(Path.of(args[1]).resolve("ga_"+i+".properties"));}
            default -> throw new IllegalArgumentException("Unknown operation");
        }
    }
}

