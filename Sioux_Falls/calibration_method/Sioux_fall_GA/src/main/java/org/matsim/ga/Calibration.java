package org.matsim.ga;

import java.io.*;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;

/** Fixed-budget synchronous GA; injected objective permits tests without MATSim. */
public final class Calibration {
    public enum Status { SUCCESS, PARAMETER_FAILURE, INVALID_OUTPUT, EXTERNAL_TECHNICAL_FAILURE, UNCLASSIFIED_FAILURE, IMPLEMENTATION_ERROR }
    public record Result(Status status,Ga.Shares shares,Path archive,String reason,String archivalProblem) {}
    @FunctionalInterface public interface Objective { Result execute(int id,int generation,Ga.Genes genes,int attempt,Path directory) throws Exception; }
    public static final String COUNTER_HEADER="retained_offspring,mutation_tests,boundary_checks,mutated_genes,mutated_offspring,gene_mutation_rate,offspring_mutation_rate,boundary_violations,boundary_repaired_offspring,boundary_violation_rate,duplicate_offspring,duplicate_attempts,repaired_duplicates,duplicate_offspring_rate";
    private final Path out; private final Ga.Shares observed;private final Random rng;private final Objective objective;
    private final List<Ga.Genes> submitted=new ArrayList<>();private final List<Ga.Individual> history=new ArrayList<>();
    private final Map<Integer,Path> archives=new HashMap<>();private final Map<Integer,String> archivalProblems=new HashMap<>();
    private final List<List<Object>> childRows=new ArrayList<>();
    private List<Ga.Individual> population=List.of();private Ga.Individual best;
    private final Ga.Counters totals=new Ga.Counters();
    private int attempts,accepted,failures,infinite,externalFailures,unmeasuredAttempts;private double matsimSeconds,executionSeconds;private final long start=System.nanoTime();
    private Integer firstAccepted;private Double firstAcceptedSeconds;
    public Calibration(Path out,Ga.Shares observed,int seed,Objective objective) {this.out=out;this.observed=observed;this.rng=new Random(seed);this.objective=objective;}
    public List<Ga.Individual> history() {return List.copyOf(history);}public Ga.Individual best(){return best;}
    public Ga.Counters counters(){return totals;}
    static List<Object> join(Object... parts) {List<Object> row=new ArrayList<>();for(Object p:parts) {if(p instanceof List<?> l)row.addAll(l);else row.add(p);}return row;}
    static double seconds(long t){return (System.nanoTime()-t)/1e9;}
    private void header(String file,String prefix,String suffix) throws IOException {DataFiles.row(out.resolve(file),join(prefix.isEmpty()?List.of():List.of(prefix.split(",")),Ga.NAMES,suffix.isEmpty()?List.of():List.of(suffix.split(","))));}
    private void log(String text) throws IOException {Files.writeString(out.resolve("calibration.log"),Instant.now()+" "+text+"\n",StandardOpenOption.CREATE,StandardOpenOption.APPEND);}
    private void init() throws IOException {
        header("initial_lhs_samples.csv","evaluation_id","");
        header("simulation_history.csv","evaluation_id,generation","car,pt,walk,error_car,error_pt,error_walk,kl,kl_accepted,shares_accepted,accepted,status,reason,archive,archival_problem,runtime_seconds");
        header("population_history.csv","generation,evaluation_id","kl");header("final_population.csv","evaluation_id,generation","kl");
        header("best_so_far_history.csv","after_evaluation,best_evaluation_id","kl");header("accepted_samples.csv","evaluation_id,generation","kl");header("best_parameters.csv","evaluation_id,generation","kl,archive");
        DataFiles.row(out.resolve("execution_attempts.csv"),"evaluation_id","attempt","status","runtime_seconds","matsim_seconds","archive","reason");
        DataFiles.row(out.resolve("generation_summary.csv"),List.of(("generation,finite_count,min_kl,mean_finite_kl,max_finite_kl,runtime_seconds,"+COUNTER_HEADER).split(",")));
        writeChildren();
    }
    private void writeChildren() throws IOException {
        Path file=out.resolve("offspring_history.csv"),temp=out.resolve("offspring_history.csv.tmp");Files.deleteIfExists(temp);
        DataFiles.row(temp,join(List.of("generation","evaluation_id","parent_a","parent_b","crossover_point","mating_event","child_number","mutation_deltas","boundary_repairs","duplicate_attempts"),Ga.NAMES,List.of("survivor")));
        for(var row:childRows)DataFiles.row(temp,row);
        Files.move(temp,file,StandardCopyOption.REPLACE_EXISTING);
    }
    private Ga.Individual evaluate(int generation,Ga.Genes genes) throws Exception {
        if(Ga.duplicate(genes,submitted))throw new IllegalStateException("Duplicate submitted");submitted.add(genes);
        int id=history.size()+1;long evaluationStart=System.nanoTime();Result result=null;
        for(int attempt=1;attempt<=3;attempt++) {
            Path directory=out.resolve("evaluations/evaluation_%03d/attempt_%02d".formatted(id,attempt));Files.createDirectories(directory);
            attempts++;long t=System.nanoTime();
            try {result=objective.execute(id,generation,genes,attempt,directory);}
            catch(Exception e) {result=new Result(FailureClassifier.classify(e),null,directory,e.toString(),"");}
            double duration=seconds(t);executionSeconds+=duration;Object measured="";
            Path timing=directory.resolve("matsim_runtime_seconds.txt");
            if(Files.exists(timing)) {
                double value=Double.parseDouble(Files.readString(timing));
                if(!Double.isFinite(value)||value<0)throw new IllegalStateException("Invalid MATSim runtime record");
                matsimSeconds+=value;measured=value;
            } else unmeasuredAttempts++;
            DataFiles.row(out.resolve("execution_attempts.csv"),id,attempt,result.status,duration,measured,result.archive,result.reason);
            log("evaluation="+id+" attempt="+attempt+" status="+result.status+" "+result.reason);
            if(result.status!=Status.EXTERNAL_TECHNICAL_FAILURE)break;
            externalFailures++;
            if(attempt==3)throw new IllegalStateException("EXTERNAL_TECHNICAL_FAILURE: attempts exhausted");
        }
        if(result.status==Status.UNCLASSIFIED_FAILURE||result.status==Status.IMPLEMENTATION_ERROR)throw new IllegalStateException(result.status+": "+result.reason);
        double fitness=Double.POSITIVE_INFINITY;boolean klOk=false,sharesOk=false;String status=result.status.toString(),reason=result.reason;
        if(result.status==Status.SUCCESS) {
            try {fitness=Ga.kl(observed,Objects.requireNonNull(result.shares));klOk=Double.isFinite(fitness)&&fitness<=0.015;sharesOk=Ga.shareAccepted(observed,result.shares);if(!Double.isFinite(fitness)){status="VALID_INFINITE_KL";infinite++;}}
            catch(IllegalArgumentException|NullPointerException e) {status="INVALID_OUTPUT";reason=e.toString();failures++;}
        } else failures++;
        boolean accept=klOk&&sharesOk;
        var individual=new Ga.Individual(id,generation,genes,fitness);history.add(individual);archives.put(id,result.archive);archivalProblems.put(id,result.archivalProblem);
        if(Double.isFinite(fitness)&&(best==null||fitness<best.fitness()))best=individual;
        if(accept) {accepted++;if(firstAccepted==null){firstAccepted=id;firstAcceptedSeconds=seconds(start);}DataFiles.row(out.resolve("accepted_samples.csv"),join(id,generation,genes.values(),fitness));}
        List<Object> shares=new ArrayList<>(),errors=new ArrayList<>();for(int j=0;j<3;j++){shares.add(result.shares==null?"":result.shares.values().get(j));errors.add(result.shares==null?"":result.shares.values().get(j)-observed.values().get(j));}
        DataFiles.row(out.resolve("simulation_history.csv"),join(id,generation,genes.values(),shares,errors,fitness,klOk,sharesOk,accept,status,reason,result.archive,result.archivalProblem,seconds(evaluationStart)));
        DataFiles.row(out.resolve("best_so_far_history.csv"),best==null?join(id,"",Collections.nCopies(6,""),""):join(id,best.id(),best.genes().values(),best.fitness()));
        log("counted="+history.size()+" KL="+fitness+" accepted="+accept);return individual;
    }
    private void generation(int g,Ga.Counters c,long since) throws IOException {
        for(var x:population)DataFiles.row(out.resolve("population_history.csv"),join(g,x.id(),x.genes().values(),x.fitness()));
        var finite=population.stream().filter(x->Double.isFinite(x.fitness())).mapToDouble(Ga.Individual::fitness).summaryStatistics();
        DataFiles.row(out.resolve("generation_summary.csv"),join(g,finite.getCount(),finite.getCount()==0?"":finite.getMin(),finite.getCount()==0?"":finite.getAverage(),finite.getCount()==0?"":finite.getMax(),seconds(since),c.fields()));
    }
    public boolean run() throws Exception {
        init();String completion="INCOMPLETE",error="";boolean complete=false;
        int activeGeneration=0;Ga.Counters activeCounters=new Ga.Counters();long activeStart=System.nanoTime();boolean generationRecorded=false;
        try {
            var initial=Ga.lhs(rng);for(int i=0;i<5;i++)DataFiles.row(out.resolve("initial_lhs_samples.csv"),join(i+1,initial.get(i).values()));
            long t=System.nanoTime();var p=new ArrayList<Ga.Individual>();for(var x:initial)p.add(evaluate(0,x));population=Ga.best(p,5);generation(0,new Ga.Counters(),t);generationRecorded=true;
            for(int g=1;g<=7;g++) {
                t=System.nanoTime();var c=new Ga.Counters();List<Ga.Child> children;
                activeGeneration=g;activeCounters=c;activeStart=t;generationRecorded=false;
                int offset=childRows.size();
                int currentGeneration=g;
                try {children=Ga.offspring(population,submitted,rng,c,x -> {
                    childRows.add(join(currentGeneration,history.size()+childRows.size()-offset+1,x.parentA(),x.parentB(),x.point(),x.mating(),x.child(),x.mutation(),x.boundary(),x.duplicateAttempts(),x.genes().values(),"PENDING"));
                    try {writeChildren();}catch(IOException e){throw new UncheckedIOException(e);}
                });}finally{totals.add(c);}
                var combined=new ArrayList<>(population);for(var x:children)combined.add(evaluate(g,x.genes()));
                population=Ga.best(combined,5);var ids=population.stream().map(Ga.Individual::id).toList();
                for(int i=offset;i<childRows.size();i++){var row=childRows.get(i);row.set(row.size()-1,ids.contains((Integer)row.get(1)));}writeChildren();generation(g,c,t);generationRecorded=true;
            }
            if(history.size()!=40||totals.offspring!=35||totals.tests!=210||totals.checks!=210)throw new IllegalStateException("Budget/diagnostic invariant failed");
            complete=true;completion="COMPLETE";
        } catch(Exception e) {error=e.toString();log(error);}
        finally {
            if(!generationRecorded) {
                DataFiles.row(out.resolve("generation_summary.csv"),join(activeGeneration,"","","","",seconds(activeStart),activeCounters.fields()));
            }
            for(var x:population)DataFiles.row(out.resolve("final_population.csv"),join(x.id(),x.generation(),x.genes().values(),x.fitness()));
            if(best!=null)DataFiles.row(out.resolve("best_parameters.csv"),join(best.id(),best.generation(),best.genes().values(),best.fitness(),archives.get(best.id())));
            DataFiles.row(out.resolve("run_summary.csv"),List.of(("completion,error,counted_evaluations,physical_attempts,accepted,acceptance_rate,failed_evaluations,valid_infinite_kl,external_failed_attempts,best_evaluation,best_kl,first_accepted_evaluation,first_accepted_seconds,measured_matsim_seconds,attempt_seconds,attempts_without_matsim_timing,calibration_seconds,"+COUNTER_HEADER).split(",")));
            DataFiles.row(out.resolve("run_summary.csv"),join(completion,error,history.size(),attempts,accepted,Ga.Counters.rate(accepted,history.size()),failures,infinite,externalFailures,best==null?"":best.id(),best==null?"":best.fitness(),firstAccepted,firstAcceptedSeconds,matsimSeconds,executionSeconds,unmeasuredAttempts,seconds(start),totals.fields()));
        }
        return complete;
    }
    public static Objective matsim(Settings settings) {
        var workerOptions=ExecutionEnvironment.workerJvmArguments(System.getenv());
        return (id,generation,genes,attempt,directory)-> {
            List<String> command=new ArrayList<>();command.add(Path.of(System.getProperty("java.home"),"bin","java").toString());command.addAll(workerOptions);command.add("-cp");command.add(System.getProperty("java.class.path"));command.add(MatsimAdapter.class.getName());command.add(settings.base().toString());command.add(directory.toAbsolutePath().toString());for(double v:genes.values())command.add(Double.toString(v));
            // Windows command lines cannot hold a Maven/IDE dependency classpath. Java argfiles can.
            Path arguments=directory.resolve("java_arguments.txt").toAbsolutePath();
            List<String> encoded=command.subList(1,command.size()).stream().map(s->"\""+s.replace("\\","\\\\").replace("\"","\\\"")+"\"").toList();
            Files.write(arguments,encoded);
            var launch=new Properties();launch.setProperty("javaExecutable",command.getFirst());launch.setProperty("argumentsFile",arguments.toString());try(var w=Files.newBufferedWriter(directory.resolve("launch_command.properties"))){launch.store(w,"Worker launch");}
            Process process;
            try {process=new ProcessBuilder(command.getFirst(),"@"+arguments).redirectErrorStream(true).redirectOutput(directory.resolve("simulation.log").toFile()).start();}
            catch(IOException e){return new Result(Status.EXTERNAL_TECHNICAL_FAILURE,null,directory,e.toString(),"");}
            int exit;
            try {exit=process.waitFor();}catch(InterruptedException e){process.destroyForcibly();Thread.currentThread().interrupt();throw e;}
            return readAttempt(directory,exit,genes);
        };
    }
    static Result readAttempt(Path directory,int exit,Ga.Genes genes) throws Exception {
            Path marker=directory.resolve("execution_status.txt"),output=directory.resolve("output");
            String message=Files.exists(marker)?Files.readString(marker):"No worker status; exit="+exit;
            Status status;
            try { status=Status.valueOf(message.lines().findFirst().orElse("")); }
            catch(IllegalArgumentException e){status=Status.UNCLASSIFIED_FAILURE;}
            if(status!=Status.SUCCESS)return new Result(status,null,output,message,"");
            if(exit!=0)return new Result(Status.UNCLASSIFIED_FAILURE,null,output,"SUCCESS marker contradicts exit="+exit,"");
            org.matsim.core.config.Config effective;
            try { DataFiles.configXml(output.resolve("output_config.xml"));effective=org.matsim.core.config.ConfigUtils.loadConfig(output.resolve("output_config.xml").toString()); }
            catch(Exception e){return new Result(Status.INVALID_OUTPUT,null,output,e.toString(),"");}
            try {MatsimAdapter.verify(effective,genes);}
            catch(FailureClassifier.MappingFailure e){return new Result(Status.IMPLEMENTATION_ERROR,null,output,e.toString(),"");}
            Ga.Shares shares;
            try {shares=DataFiles.shares(output.resolve("modestats.csv"));}catch(Exception e){return new Result(Status.INVALID_OUTPUT,null,output,e.toString(),"");}
            String archival=Files.exists(directory.resolve("archival_problem.txt"))?Files.readString(directory.resolve("archival_problem.txt")):"";
            try {DataFiles.validateTrips(DataFiles.trips(output));}catch(Exception e){archival+=e.toString();}
            if(archival.isEmpty()) {
                try {OutputRetention.compact(directory);}
                catch(Exception e){archival="RETENTION_FAILED: "+e;}
            }
            return new Result(Status.SUCCESS,shares,output,"",archival);
    }
}

