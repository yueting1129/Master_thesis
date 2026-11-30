package org.matsim.project.calibration;

import java.nio.file.*;
import org.matsim.core.config.ConfigUtils;

/** Read-only import of the already executed simulation 1. Never launches MATSim. */
public final class InitialSimulation {
    private InitialSimulation() { }
    static ABCMCMC.Attempt read(CalibrationConfig settings) {
        return read(settings.initialOutput,settings.base,settings.initial,settings.matsimSeed);
    }
    private static ABCMCMC.Attempt read(Path initialOutput,Path basePath,double[] initial,long seed) {
        try {
            var config=ConfigUtils.loadConfig(OutputReader.find(initialOutput,"output_config.xml").toString());
            MATSimRunner.validateModel(config);
            MATSimRunner.verifyAppliedConfig(config,initial,seed,Path.of(config.controller().getOutputDirectory()));
            var base=ConfigUtils.loadConfig(basePath.toString());
            if(config.controller().getLastIteration()!=base.controller().getLastIteration())
                throw new IllegalArgumentException("Initial output and base config have different lastIteration");
            if(config.replanning().getFractionOfIterationsToDisableInnovation()!=base.replanning().getFractionOfIterationsToDisableInnovation())
                throw new IllegalArgumentException("Initial output and base config have different innovation cutoff");
            String separator=config.global().getDefaultDelimiter();
            if(separator.length()!=1) throw new IllegalArgumentException("Unsupported initial CSV delimiter");
            var shares=OutputReader.read(OutputReader.find(initialOutput,"modestats.csv"),separator.charAt(0),config.controller().getLastIteration());
            OutputReader.validateTrips(OutputReader.trips(initialOutput),separator.charAt(0));
            return new ABCMCMC.Attempt(shares,0,"REUSED_INITIAL","",initialOutput);
        } catch(Exception e) {
            return new ABCMCMC.Attempt(null,0,"INITIAL_IMPORT_FAILED",e.toString(),initialOutput);
        }
    }
    /** Read-only local check; deliberately independent of experiment launch settings. */
    public static void main(String[] args) throws Exception {
        if(args.length!=1) throw new IllegalArgumentException("Usage: InitialSimulation calibration.properties");
        Path file=Path.of(args[0]).toAbsolutePath();
        var properties=new java.util.Properties();
        try(var reader=Files.newBufferedReader(file)) { properties.load(reader); }
        double[] initial=new double[6];
        for(int i=0;i<6;i++) {
            String key=CalibrationConfig.PARAMETERS.get(i);
            double low=number(properties,key+".lower"), high=number(properties,key+".upper");
            initial[i]=number(properties,key+".initial");
            if(low>=high || initial[i]<low || initial[i]>high) throw new IllegalArgumentException("Invalid initial bounds: "+key);
        }
        var observed=new CalibrationMetrics.Shares(number(properties,"observed.car"),number(properties,"observed.pt"),number(properties,"observed.walk"));
        var result=read(file.getParent().resolve(required(properties,"initialOutputDirectory")),file.getParent().resolve(required(properties,"baseConfig")),initial,Long.parseLong(required(properties,"matsimSeed")));
        if(result.shares()==null) throw new IllegalStateException(result.error());
        var evaluation=CalibrationMetrics.evaluate(observed,result.shares());
        System.out.println("INITIAL VALIDATION ONLY - no MATSim simulations launched, no output files modified");
        for(int i=0;i<6;i++) System.out.println(CalibrationConfig.PARAMETERS.get(i)+"="+initial[i]);
        System.out.println("Observed: "+observed);
        System.out.println("Simulated: "+result.shares());
        System.out.println("KL="+evaluation.kl()+"; threshold="+CalibrationMetrics.KL_LIMIT+"; passed="+evaluation.klSatisfied());
        System.out.println("Absolute deviations: car="+evaluation.carDeviation()+", pt="+evaluation.ptDeviation()+", walk="+evaluation.walkDeviation()+"; limit="+CalibrationMetrics.DEVIATION_LIMIT+"; passed="+evaluation.deviationsSatisfied());
        System.out.println("INITIAL_STATE="+(evaluation.accepted() ? "ACCEPTED" : "REJECTED"));
        if(!evaluation.accepted()) throw new IllegalStateException("Initial state fails acceptance conditions");
    }
    private static String required(java.util.Properties p,String key) {
        String value=p.getProperty(key); if(value==null || value.isBlank()) throw new IllegalArgumentException("Missing setting: "+key); return value.trim();
    }
    private static double number(java.util.Properties p,String key) {
        double value=Double.parseDouble(required(p,key)); if(!Double.isFinite(value)) throw new IllegalArgumentException("Nonfinite setting: "+key); return value;
    }
}
