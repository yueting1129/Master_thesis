package org.matsim.project.calibration;

import java.io.*;
import java.nio.file.*;
import java.util.*;

public final class ResultManager implements AutoCloseable {
    private final CalibrationConfig config;
    private final BufferedWriter simulations,chain,archives;
    private final char delimiter;
    private final int finalIteration;
    private int archiveFailures;
    public ResultManager(CalibrationConfig config,char delimiter,int finalIteration) throws Exception {
        this.config=config; this.delimiter=delimiter; this.finalIteration=finalIteration;
        Files.createDirectories(config.output.getParent()); Files.createDirectory(config.output);
        Properties saved=new Properties(); saved.putAll(config.properties);
        saved.setProperty("klTolerance",Double.toString(CalibrationMetrics.KL_LIMIT)); saved.remove("maxDeviation"); saved.setProperty("simulationBudget","40");
        saved.setProperty("baseConfig",config.base.toString()); saved.setProperty("matsimJar",config.jar.toString()); saved.setProperty("javaExecutable",config.java.toString()); saved.setProperty("outputDirectory",config.output.toString());
        for(int i=0;i<6;i++) saved.setProperty(CalibrationConfig.PARAMETERS.get(i)+".sigma",Double.toString(config.sigma[i]));
        saved.setProperty("jvmMaxHeap",config.memory);
        saved.setProperty("initialOutputDirectory",config.initialOutput.toString());
        saved.setProperty("initializationMode","reuse");
        saved.setProperty("jvmArgument.count",Integer.toString(config.jvmArguments().size()));
        for(int i=0;i<config.jvmArguments().size();i++) saved.setProperty("jvmArgument."+i,config.jvmArguments().get(i));
        try(var writer=Files.newBufferedWriter(config.output.resolve("calibration_config.properties"))) { saved.store(writer,"ABC-MCMC experiment; no burn-in or thinning"); }
        Path reference=Files.createDirectory(config.output.resolve("reference"));
        String suffix=config.reference.toString().endsWith(".zst") ? ".zst" : config.reference.toString().endsWith(".gz") ? ".gz" : "";
        OutputManager.copyVerified(config.reference,reference.resolve("reference_trips.csv"+suffix),false);
        OutputReader.summarizeTrips(config.reference,delimiter,reference.resolve("mode_share_by_distance.csv"));
        Files.copy(config.base,config.output.resolve("base_config.xml"));
        simulations=Files.newBufferedWriter(config.output.resolve("simulation_history.csv"));
        chain=Files.newBufferedWriter(config.output.resolve("chain_history.csv"));
        archives=Files.newBufferedWriter(config.output.resolve("archive_history.csv"));
        List<Object> header=new ArrayList<>(List.of("repetitionId","simulationId","proposalId")); header.addAll(CalibrationConfig.PARAMETERS);
        header.addAll(List.of("observedCar","observedPt","observedWalk","car","pt","walk","candidateKL","klSatisfied","accepted","currentKL","bestKL","bestAcceptedKL","matsimSeed","matsimRuntimeSeconds","simulationRuntimeSeconds","executionStatus","error")); row(simulations,header);
        header=new ArrayList<>(List.of("proposalId","simulationId"));
        for(String p:CalibrationConfig.PARAMETERS) header.add("proposed."+p);
        for(String p:CalibrationConfig.PARAMETERS) header.add("current."+p);
        header.addAll(List.of("candidateKL","currentKL","accepted","rejectionReason","simulationCount")); row(chain,header);
        row(archives,List.of("simulationId","archiveStatus","error"));
    }
    static Object matsimRuntime(ABCMCMC.Attempt attempt) throws IOException {
        if(attempt.directory()==null || attempt.status().equals("REUSED_INITIAL")) return "";
        Path file=attempt.directory().resolve("runtime.csv");
        return Files.exists(file) ? Files.readAllLines(file).get(1).split(",",-1)[0] : "";
    }
    static Object kl(ABCMCMC.State state) { return state==null ? "" : state.evaluation().kl(); }
    static void values(List<Object> row,double[] values) { if(values==null) for(int i=0;i<6;i++) row.add(""); else for(double value:values) row.add(value); }
    void simulation(ABCMCMC run,double[] parameters,int proposal,ABCMCMC.Attempt attempt,CalibrationMetrics.Evaluation e,boolean accept) throws IOException {
        List<Object> cells=new ArrayList<>(List.of(config.repetition,run.simulations,proposal)); values(cells,parameters);
        cells.addAll(List.of(config.observed.car(),config.observed.pt(),config.observed.walk()));
        if(e==null) for(int i=0;i<5;i++) cells.add("");
        else cells.addAll(List.of(e.shares().car(),e.shares().pt(),e.shares().walk(),e.kl(),e.klSatisfied()));
        cells.addAll(List.of(accept,kl(run.current),kl(run.best),kl(run.bestAccepted),config.matsimSeed,matsimRuntime(attempt),proposal==0 ? "" : attempt.runtime(),attempt.status(),attempt.error())); row(simulations,cells);
        if(proposal>0 && attempt.directory()!=null && Files.isDirectory(attempt.directory())) {
            Object matsim=matsimRuntime(attempt);
            Files.writeString(attempt.directory().resolve("runtime.csv"),"matsimRuntimeSeconds,simulationRuntimeSeconds\n"+matsim+","+attempt.runtime()+"\n");
        }
    }
    void chain(ABCMCMC run,double[] proposed,Integer simulation,CalibrationMetrics.Evaluation evaluation,boolean accept,String reason) throws IOException {
        List<Object> cells=new ArrayList<>(List.of(run.proposals,simulation==null ? "" : simulation)); values(cells,proposed); values(cells,run.current==null ? null : run.current.parameters());
        cells.addAll(List.of(evaluation==null ? "" : evaluation.kl(),kl(run.current),accept,reason,run.simulations)); row(chain,cells);
    }
    void archive(int simulation,ABCMCMC.Attempt attempt) throws IOException {
        if(attempt.shares()==null) { row(archives,List.of(simulation,"PRESERVED_FAILURE",attempt.error())); return; }
        if(attempt.status().equals("REUSED_INITIAL")) {
            try {
                OutputManager.archiveInitial(attempt.directory(),config.output.resolve("simulation-001"));
                OutputReader.summarizeTrips(OutputReader.trips(config.output.resolve("simulation-001/archive")),delimiter,config.output.resolve("simulation-001/mode_share_by_distance.csv"));
                row(archives,List.of(simulation,"IMPORTED_SOURCE_PRESERVED",""));
            } catch(Exception e) {
                archiveFailures++; row(archives,List.of(simulation,"INITIAL_ARCHIVE_FAILED",e.toString()));
                throw new IOException("Initial output archiving failed; source preserved",e);
            }
            return;
        }
        if(attempt.directory()==null) { row(archives,List.of(simulation,"MOCK","")); return; }
        try { OutputManager.archive(attempt.directory(),delimiter,finalIteration); row(archives,List.of(simulation,"ARCHIVED","")); }
        catch(Exception e) { archiveFailures++; row(archives,List.of(simulation,"ARCHIVE_FAILED",e.toString())); System.err.println("Archive failed; retained outputs: "+e); }
    }
    void finish(ABCMCMC run,String status,double runtime) throws IOException {
        try(var out=Files.newBufferedWriter(config.output.resolve("best_parameters.csv"))) {
            List<Object> header=new ArrayList<>(List.of("kind","simulationId")); header.addAll(CalibrationConfig.PARAMETERS); header.addAll(List.of("car","pt","walk","KL","accepted")); row(out,header);
            best(out,"bestOverall",run.best); best(out,"bestAccepted",run.bestAccepted); best(out,"finalCurrent",run.current);
        }
        try(var out=Files.newBufferedWriter(config.output.resolve("run_summary.csv"))) {
            row(out,List.of("repetitionId","simulationAttempts","successfulSimulations","totalProposals","outOfBounds","evaluatedCandidates","acceptedProposals","rejectedProposals","proposalAcceptanceRate","evaluatedAcceptanceRate","finalCurrentKL","minimumKL","bestAcceptedKL","calibrationSuccess","firstAcceptedSimulation","simulationRuntimeSeconds","workflowRuntimeSeconds","status","archiveFailures","newSimulationAttempts","reusedSimulations"));
            row(out,List.of(config.repetition,run.simulations,run.successful,run.proposals,run.outOfBounds,run.evaluated,run.accepted,run.proposals-run.accepted,rate(run.accepted,run.proposals),rate(run.accepted,run.evaluated),kl(run.current),kl(run.best),kl(run.bestAccepted),run.bestAccepted!=null,run.firstAccepted==0 ? "" : run.firstAccepted,run.simulationRuntime,runtime,status,archiveFailures,run.newExecutions,run.reusedSimulations));
        }
        if(status.equals("COMPLETED")) {
            try {
                CalibrationPlots.generate(config.output,config.observed,config.repetition);
                Files.writeString(config.output.resolve("plot_status.txt"),"SUCCESS\n");
            } catch(Exception e) {
                Files.writeString(config.output.resolve("plot_status.txt"),"FAILED: "+e+"\n");
                throw new IOException("Calibration results saved, but plot generation failed",e);
            }
        }
    }
    private static Object rate(int numerator,int denominator) { return denominator==0 ? "" : (double)numerator/denominator; }
    private static void best(BufferedWriter out,String kind,ABCMCMC.State state) throws IOException {
        if(state==null) return;
        List<Object> cells=new ArrayList<>(List.of(kind,state.simulationId())); values(cells,state.parameters()); var e=state.evaluation();
        cells.addAll(List.of(e.shares().car(),e.shares().pt(),e.shares().walk(),e.kl(),e.accepted())); row(out,cells);
    }
    static void row(BufferedWriter out,List<?> cells) throws IOException {
        for(int i=0;i<cells.size();i++) { if(i>0) out.write(','); out.write('"'); out.write(cells.get(i).toString().replace("\"","\"\"")); out.write('"'); } out.newLine(); out.flush();
    }
    @Override public void close() throws IOException { try { simulations.close(); } finally { try { chain.close(); } finally { archives.close(); } } }
}
