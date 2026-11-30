package org.matsim.project.calibration;
import java.io.*;
import java.nio.file.*;
import java.util.*;
public final class ABCRejection {
 public record Attempt(CalibrationMetrics.Shares shares,double runtime,String status,String error,Path directory) { }
 @FunctionalInterface public interface Simulator { Attempt run(int id,double[] parameters); }
 static String values(double[] x) { return Arrays.stream(x).mapToObj(Double::toString).collect(java.util.stream.Collectors.joining(",")); }
 static void row(Writer w,String s) throws IOException { w.write(s+"\n"); w.flush(); }
 static String quote(String s) { return "\""+s.replace("\"","\"\"").replace('\n',' ').replace('\r',' ')+"\""; }
 public static void run(CalibrationConfig c,Simulator simulator) throws Exception {
  Files.createDirectories(c.output.getParent()); Files.createDirectory(c.output);
  try(var w=Files.newBufferedWriter(c.output.resolve("settings.properties"))) { c.properties.store(w,"ABC Rejection"); }
  Random random=new Random(c.calibrationSeed);
  String header="simulation,"+String.join(",",CalibrationConfig.PARAMETERS)+",car,pt,walk,KL,accepted,runtimeSeconds,status,error";
  try(var all=Files.newBufferedWriter(c.output.resolve("evaluations.csv")); var accepted=Files.newBufferedWriter(c.output.resolve("accepted_parameters.csv"))) {
   row(all,header); row(accepted,header);
   for(int id=1;id<=CalibrationConfig.BUDGET;id++) {
    if(Thread.currentThread().isInterrupted()) throw new InterruptedException();
    double[] x=new double[6];
    for(int j=0;j<6;j++) x[j]=c.lower[j]+random.nextDouble()*(c.upper[j]-c.lower[j]);
    Attempt a=simulator.run(id,x.clone());
    var e=a.shares()==null ? null : CalibrationMetrics.evaluate(c.observed,a.shares());
    boolean accept=e!=null && e.accepted();
    String line=id+","+values(x)+","+(e==null ? ",,," : values(e.shares().values())+","+e.kl())+","+accept+","+a.runtime()+","+quote(a.status())+","+quote(a.error());
    row(all,line); if(accept) row(accepted,line);
   }
  }
 }
 public static void main(String[] args) throws Exception {
  if(args.length!=1) throw new IllegalArgumentException("Usage: ABCRejection calibration/rejection.properties");
  CalibrationConfig c=new CalibrationConfig(Path.of(args[0]));
  MATSimRunner runner=new MATSimRunner(c);
  OutputReader.validateTrips(c.reference,runner.delimiter);
  run(c,runner);
 }
}
