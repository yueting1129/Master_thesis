package org.matsim.project.calibration;

import java.nio.file.*;
import java.util.*;

public final class ABCMCMC {
    public record Attempt(CalibrationMetrics.Shares shares,double runtime,String status,String error,Path directory) { }
    @FunctionalInterface public interface Simulator { Attempt run(int simulationId,double[] parameters); }
    public record State(int simulationId,double[] parameters,CalibrationMetrics.Evaluation evaluation) {
        public State { parameters=parameters.clone(); }
        @Override public double[] parameters() { return parameters.clone(); }
    }
    final CalibrationConfig config;
    final Simulator simulator;
    final Random random;
    State current,best,bestAccepted;
    int simulations,proposals,outOfBounds,evaluated,accepted,successful,firstAccepted,newExecutions,reusedSimulations;
    double simulationRuntime;
    public ABCMCMC(CalibrationConfig config,Simulator simulator) { this(config,simulator,new Random(config.calibrationSeed)); }
    ABCMCMC(CalibrationConfig config,Simulator simulator,Random random) { this.config=config; this.simulator=simulator; this.random=random; }
    void update(State candidate) {
        if(best==null || candidate.evaluation.kl()<best.evaluation.kl()) best=candidate;
        if(candidate.evaluation.accepted()) {
            current=candidate;
            if(firstAccepted==0) firstAccepted=candidate.simulationId;
            if(bestAccepted==null || candidate.evaluation.kl()<bestAccepted.evaluation.kl()) bestAccepted=candidate;
        }
    }
    public void run(ResultManager results) throws Exception {
        String status="FAILED";
        try {
            simulate(config.initial,0,results);
            if(current==null) throw new IllegalStateException("Initial simulation failed or did not meet KL <= 0.015; inspect simulation_history.csv");
            while(simulations<CalibrationConfig.BUDGET) {
                if(Thread.currentThread().isInterrupted()) throw new InterruptedException("Calibration interrupted");
                proposals++;
                double[] candidate=config.propose(current.parameters,random);
                if(!config.inBounds(candidate)) {
                    outOfBounds++; results.chain(this,candidate,null,null,false,"OUT_OF_BOUNDS");
                } else simulate(candidate,proposals,results);
            }
            status="COMPLETED";
        } finally { results.finish(this,status,MATSimRunner.seconds(config.workflowStarted)); }
    }
    private void simulate(double[] parameters,int proposal,ResultManager results) throws Exception {
        long started=System.nanoTime();
        simulations++;
        Attempt attempt;
        if(proposal==0) {
            attempt=InitialSimulation.read(config);
            if(attempt.shares!=null) reusedSimulations=1;
        } else {
            newExecutions++;
            attempt=simulator.run(simulations,parameters.clone());
        }
        CalibrationMetrics.Evaluation evaluation=null;
        boolean accept=false;
        if(attempt.shares!=null) {
            successful++;
            if(proposal>0) evaluated++;
            evaluation=CalibrationMetrics.evaluate(config.observed,attempt.shares);
            accept=evaluation.accepted();
            update(new State(simulations,parameters,evaluation));
            if(proposal>0 && accept) accepted++;
        }
        results.chain(this,parameters,simulations,evaluation,accept,evaluation==null ? attempt.error : accept ? "" : "KL_THRESHOLD_EXCEEDED");
        try { results.archive(simulations,attempt); }
        finally {
            double elapsed=proposal==0 ? 0 : MATSimRunner.seconds(started);
            simulationRuntime+=elapsed;
            results.simulation(this,parameters,proposal,new Attempt(attempt.shares,elapsed,attempt.status,attempt.error,attempt.directory),evaluation,accept);
        }
    }
    public static void main(String[] args) throws Exception {
        if(args.length!=1) throw new IllegalArgumentException("Usage: ABCMCMC calibration.properties");
        CalibrationConfig config=new CalibrationConfig(Path.of(args[0]));
        MATSimRunner runner=new MATSimRunner(config);
        try(ResultManager results=new ResultManager(config,runner.delimiter,runner.lastIteration)) { new ABCMCMC(config,runner).run(results); }
    }
}
