package org.matsim.project.calibration;

import java.io.*;
import java.nio.file.*;
import java.util.*;


/** Nine independent ABC-MCMC searches using the packaged RF model, with RF evaluation only. */
public final class RandomForestCalibration {
    record Candidate(int id, double[] parameters, CalibrationMetrics.Evaluation evaluation) { }
    record Search(int repetition, Candidate best) { }
    private final CalibrationConfig config;
    private final Path model;
    private ABCMCMC.Simulator forest;
    RandomForestCalibration(CalibrationConfig config,ABCMCMC.Simulator forest) {
        this.config=config; this.forest=forest; this.model=null;
    }

    public RandomForestCalibration(CalibrationConfig config, Path propertiesFile) {
        this(config,propertiesFile,null);
    }
    public RandomForestCalibration(CalibrationConfig config, Path propertiesFile, Path packageOverride) {
        this.config=config;
        Path parent=propertiesFile.toAbsolutePath().getParent();
        
        model=packageOverride==null ? parent.resolve(config.required("randomForestPackage")).normalize().toAbsolutePath() : packageOverride.toAbsolutePath(); Math.addExact(config.calibrationSeed,8);
    }

    public void run() throws Exception {
        try(var loaded=new RandomForestRunner(model,config.observed)) { forest=loaded; execute(); }
    }
    private void execute() throws Exception {

        Files.createDirectories(config.output.getParent());
        Files.createDirectory(config.output);
        Properties saved=new Properties(); saved.putAll(config.properties);
        saved.setProperty("randomForestPackage",model.toString());
        try(var writer=Files.newBufferedWriter(config.output.resolve("rf_config.properties"))) { saved.store(writer,"RF calibration"); }
        long rfStart=System.nanoTime();
        List<Search> searches=new ArrayList<>();
        try(var history=Files.newBufferedWriter(config.output.resolve("rf_history.csv"));
            var chain=Files.newBufferedWriter(config.output.resolve("rf_chain.csv"))) {
            List<Object> h=new ArrayList<>(List.of("repetition","evaluation","proposal")); h.addAll(CalibrationConfig.PARAMETERS);
            h.addAll(List.of("car","pt","walk","KL","accepted","rfRuntimeSeconds","status","error")); ResultManager.row(history,h);
            ResultManager.row(chain,List.of("repetition","proposal","evaluation","accepted","reason","currentKL","bestKL"));
            for(int repetition=1;repetition<=9;repetition++) searches.add(search(repetition,history,chain));
        }
        double rfSeconds=MATSimRunner.seconds(rfStart);
        try(var out=Files.newBufferedWriter(config.output.resolve("rf_best.csv"))) {
            List<Object> h=new ArrayList<>(List.of("repetition","evaluation")); h.addAll(CalibrationConfig.PARAMETERS);
            h.addAll(List.of("predictedCar","predictedPt","predictedWalk","predictedKL")); ResultManager.row(out,h);
            for(Search s:searches) {
                Candidate c=s.best(); List<Object> row=new ArrayList<>(List.of(s.repetition(),c.id())); ResultManager.values(row,c.parameters());
                row.addAll(List.of(c.evaluation().shares().car(),c.evaluation().shares().pt(),c.evaluation().shares().walk(),c.evaluation().kl())); ResultManager.row(out,row);
            }
        }
        Files.writeString(config.output.resolve("rf_runtime.csv"),"rfStageSeconds\n"+rfSeconds+"\n");
    }

    Search search(int repetition,BufferedWriter history,BufferedWriter chain) throws Exception {
        Random random=new Random(config.calibrationSeed+repetition-1);
        Candidate current=null,best=null;
        int evaluations=0,proposals=0;
        while(evaluations<CalibrationConfig.BUDGET) {
            if(Thread.currentThread().isInterrupted()) throw new InterruptedException();
            double[] values= current==null ? config.initial.clone() : config.propose(current.parameters(),random);
            int proposal=++proposals;
            if(!config.inBounds(values)) { ResultManager.row(chain,List.of(repetition,proposal,"",false,"OUT_OF_BOUNDS",current==null ? "" : current.evaluation().kl(),best==null ? "" : best.evaluation().kl())); continue; }
            int id=++evaluations; long started=System.nanoTime(); CalibrationMetrics.Evaluation e=null; String error="";
            try { e=CalibrationMetrics.evaluate(config.observed,predict(values)); } catch(Exception failure) { error=failure.toString(); }
            double runtime=MATSimRunner.seconds(started); boolean accepted=e!=null && e.accepted();
            if(e!=null) { Candidate candidate=new Candidate(id,values,e); if(best==null || e.kl()<best.evaluation().kl()) best=candidate; if(accepted) current=candidate; }
            List<Object> row=new ArrayList<>(List.of(repetition,id,proposal)); ResultManager.values(row,values);
            if(e==null) row.addAll(List.of("","","" ,"")); else row.addAll(List.of(e.shares().car(),e.shares().pt(),e.shares().walk(),e.kl()));
            row.addAll(List.of(accepted,runtime,e==null ? "FAILED" : "SUCCESS",error)); ResultManager.row(history,row);
            ResultManager.row(chain,List.of(repetition,proposal,id,accepted,e==null ? "PREDICTION_FAILED" : accepted ? "" : "KL_THRESHOLD_EXCEEDED",current==null ? "" : current.evaluation().kl(),best==null ? "" : best.evaluation().kl()));
            if(current==null) throw new IllegalStateException("RF initial prediction failed or exceeded KL threshold in repetition "+repetition);
        }
        return new Search(repetition,best);
    }

    private CalibrationMetrics.Shares predict(double[] values) { return forest.run(0,values).shares(); }

    public static void main(String[] args) throws Exception {
        if(args.length<1 || args.length>2) throw new IllegalArgumentException("Usage: RandomForestCalibration calibration.properties [model-package]");
        Path file=Path.of(args[0]); new RandomForestCalibration(new CalibrationConfig(file,true),file,args.length==2 ? Path.of(args[1]) : null).run();
    }
}
