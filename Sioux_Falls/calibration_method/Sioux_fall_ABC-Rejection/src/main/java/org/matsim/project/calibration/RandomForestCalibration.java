package org.matsim.project.calibration;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
/** Nine independent RF Rejection repetitions with 40 LHS candidates each. */
public final class RandomForestCalibration {
 static final int REPETITIONS=9;
    @FunctionalInterface interface Job<T> { T run(int index) throws Exception; }

    // Completion order detects faults promptly. Returned results retain repetition order.
    static <T> List<T> parallel(int count, Job<T> job) throws Exception {
        ExecutorService pool=Executors.newFixedThreadPool(count);
        Thread shutdown=new Thread(pool::shutdownNow,"calibration-shutdown");
        Runtime.getRuntime().addShutdownHook(shutdown);
        List<Future<Map.Entry<Integer,T>>> futures=new ArrayList<>();
        try {
            var completed=new ExecutorCompletionService<Map.Entry<Integer,T>>(pool);
            for(int i=0;i<count;i++) {
                int index=i;
                futures.add(completed.submit(()->new AbstractMap.SimpleImmutableEntry<>(index,job.run(index))));
            }
            List<T> results=new ArrayList<>(Collections.nCopies(count,null));
            for(int i=0;i<count;i++) {
                var entry=completed.take().get(); results.set(entry.getKey(),entry.getValue());
            }
            return results;
        } catch(ExecutionException e) {
            if(e.getCause() instanceof Exception cause) throw cause;
            throw new RuntimeException(e.getCause());
        } finally {
            for(var f:futures) f.cancel(true);
            pool.shutdownNow();
            // Do not close the shared RF class loader while worker tasks still use it.
            boolean interrupted=Thread.interrupted();
            try {
                boolean terminated=false;
                while(!terminated) {
                    try { terminated=pool.awaitTermination(1,TimeUnit.SECONDS); }
                    catch(InterruptedException e) { interrupted=true; }
                }
            } finally {
                try { Runtime.getRuntime().removeShutdownHook(shutdown); } catch(IllegalStateException ignored) { }
                if(interrupted) Thread.currentThread().interrupt();
            }
        }
    }

 static String values(double[] x) { return Arrays.stream(x).mapToObj(Double::toString).collect(java.util.stream.Collectors.joining(",")); }
 static void row(Writer w,String line) throws IOException { w.write(line+"\n"); w.flush(); }
 public static void main(String[] args) throws Exception {
  if(args.length!=1) throw new IllegalArgumentException("Usage: java -jar target/rf-rejection-1.0.0.jar calibration/random_forest.properties");
  run(Path.of(args[0]));
 }
 static void run(Path settings) throws Exception {
  CalibrationConfig c=new CalibrationConfig(settings);
  try(var forest=new RandomForestRunner(c.model,c.observed)) {
   Files.createDirectories(c.output.getParent()); Files.createDirectory(c.output);
   String parameters=String.join(",",CalibrationConfig.PARAMETERS);
   List<String> selected=parallel(REPETITIONS,index->{
    int repetition=index+1; long seed=c.seed+index;
    double[][] samples=ABCRejection.lhs(c.lower,c.upper,CalibrationConfig.BUDGET,new Random(seed));
    String best=null; double bestKL=Double.POSITIVE_INFINITY;
    try(var writer=Files.newBufferedWriter(c.output.resolve("repetition_"+repetition+".csv"))) {
     row(writer,"evaluation,"+parameters+",car,pt,walk,KL,carDeviation,ptDeviation,walkDeviation,accepted");
     for(int i=0;i<samples.length;i++) {
      if(Thread.currentThread().isInterrupted()) throw new InterruptedException();
      var shares=forest.predict(samples[i]); var result=CalibrationMetrics.evaluate(c.observed,shares);
      String candidate=values(samples[i])+","+values(shares.values())+","+result.kl();
      row(writer,(i+1)+","+candidate+","+result.carDeviation()+","+result.ptDeviation()+","+result.walkDeviation()+","+result.accepted());
      if(best==null || result.kl()<bestKL) { bestKL=result.kl(); best=repetition+","+seed+","+candidate+","+result.accepted(); }
     }
    }
    return best;
   });
   try(var writer=Files.newBufferedWriter(c.output.resolve("selected_parameters.csv"))) {
    row(writer,"repetition,calibrationSeed,"+parameters+",car,pt,walk,KL,accepted");
    for(String candidate:selected) row(writer,candidate);
   }
  }
 }
}
