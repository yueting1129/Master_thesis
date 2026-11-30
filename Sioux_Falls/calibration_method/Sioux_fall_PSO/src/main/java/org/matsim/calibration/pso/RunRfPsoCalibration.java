package org.matsim.calibration.pso;
import java.nio.file.*;
import java.util.*;
import org.matsim.surrogate.SurrogateEvaluator;
public final class RunRfPsoCalibration {
 public static void main(String[] args) throws Exception {
  Path rf=Path.of(args[0]), root=Path.of(args[1]);
  Files.createDirectory(root);
  long start=System.nanoTime();
  var evaluator=SurrogateEvaluator.load(rf.resolve("model/final_forest.ser"),rf.resolve("metadata/calibration_contract.properties"));
  Properties c=new Properties();try(var reader=Files.newBufferedReader(rf.resolve("metadata/calibration_contract.properties"))){c.load(reader);}
  Map<String,Double> observed=new LinkedHashMap<>();for(String mode:List.of("car","pt","walk"))observed.put(mode,Double.parseDouble(c.getProperty("observed."+mode)));
  Files.writeString(root.resolve("settings.txt"),"evaluator=Random Forest surrogate\nkl_limit=0.015\nshare_error_limit=0.02\nbudget=40\nrepetitions=9\nseeds=1001..1009\nmodel="+rf.toAbsolutePath()+"\n");
  Files.writeString(root.resolve("runtime.csv"),"repetition,seed,evaluations,seconds,best_predicted_kl\n");
  for(int r=1;r<=9;r++){
   Path dir=root.resolve("repetition_"+r);var output=new PsoOutput(dir,r,observed);
   var result=Pso.run(r,observed,dir,(x,path)->{var p=evaluator.evaluate(new SurrogateEvaluator.Parameters(x[0],x[1],x[2],x[3],x[4],x[5]));return Map.of("car",p.car(),"pt",p.pt(),"walk",p.walk());},output,.015);
   output.finish(result);
   if(result.attempts().size()!=40 || result.attempts().stream().anyMatch(a->!a.failure().isEmpty()))throw new IllegalStateException("Incomplete RF evaluations");
   Files.writeString(root.resolve("runtime.csv"),r+","+(1000+r)+",40,"+result.seconds()+","+result.best().loss()+"\n",StandardOpenOption.APPEND);
  }
  Files.writeString(root.resolve("status.txt"),"COMPLETED: 9 x 40 RF predictions; total_seconds="+(System.nanoTime()-start)/1e9+"\n");
 }
}
