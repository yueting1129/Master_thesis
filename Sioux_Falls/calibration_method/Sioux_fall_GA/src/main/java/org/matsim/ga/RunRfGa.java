package org.matsim.ga;
import java.nio.file.*;
import java.util.*;
import org.matsim.surrogate.SurrogateEvaluator;
public class RunRfGa {
 static void row(Path p,Object... a)throws Exception {var s=new ArrayList<String>();for(var v:a)s.add("\""+v.toString().replace("\"","\"\"")+"\"");Files.writeString(p,String.join(",",s)+"\n",StandardOpenOption.CREATE,StandardOpenOption.APPEND);}
 static Ga.Individual evaluate(SurrogateEvaluator rf,Ga.Genes genes,int generation,List<Ga.Individual> history,Path out)throws Exception {
  long t=System.nanoTime();var x=genes.values();var p=rf.evaluate(new SurrogateEvaluator.Parameters(x.get(0),x.get(1),x.get(2),x.get(3),x.get(4),x.get(5)));double seconds=(System.nanoTime()-t)/1e9;
  var q=new Ga.Shares(p.car(),p.pt(),p.walk());var observed=new Ga.Shares(0.39394840090357863,0.39007252407561527,0.2159790750208061);
  var i=new Ga.Individual(history.size()+1,generation,genes,p.predictedKl());history.add(i);
  var fields=new ArrayList<Object>(List.of(i.id(),generation));fields.addAll(x);fields.addAll(List.of(p.car(),p.pt(),p.walk(),p.predictedKl(),p.predictedKl()<=0.015,Ga.shareAccepted(observed,q),p.predictedKl()<=0.015&&Ga.shareAccepted(observed,q),seconds));row(out.resolve("output_parameters.csv"),fields.toArray());return i;
 }
 public static void main(String[] args)throws Exception {
  Path pkg=Path.of(args[0]),root=Path.of(args[1]);Files.createDirectory(root);long load=System.nanoTime();var rf=SurrogateEvaluator.load(pkg.resolve("model/final_forest.ser"),pkg.resolve("metadata/calibration_contract.properties"));Files.writeString(root.resolve("model_load_seconds.txt"),Double.toString((System.nanoTime()-load)/1e9));
  row(root.resolve("runtime_summary.csv"),"run","seed","evaluations","best_predicted_kl","accepted","run_seconds");
  for(int run=1;run<=9;run++) {long start=System.nanoTime();int seed=100+run;var rng=new Random(seed);Path out=root.resolve("repetition_%02d".formatted(run));Files.createDirectory(out);
   row(out.resolve("output_parameters.csv"),"evaluation_id","generation",Ga.NAMES.get(0),Ga.NAMES.get(1),Ga.NAMES.get(2),Ga.NAMES.get(3),Ga.NAMES.get(4),Ga.NAMES.get(5),"predicted_car","predicted_pt","predicted_walk","predicted_kl","kl_accepted","shares_accepted","accepted","prediction_seconds");
   var history=new ArrayList<Ga.Individual>();var submitted=new ArrayList<Ga.Genes>();var pop=new ArrayList<Ga.Individual>();
   for(var x:Ga.lhs(rng)){submitted.add(x);pop.add(evaluate(rf,x,0,history,out));}var population=Ga.best(pop,5);var counters=new Ga.Counters();
   for(int g=1;g<=7;g++){var children=Ga.offspring(population,submitted,rng,counters);var combined=new ArrayList<>(population);for(var child:children){submitted.add(child.genes());combined.add(evaluate(rf,child.genes(),g,history,out));}population=Ga.best(combined,5);}
   if(history.size()!=40||counters.offspring!=35||counters.tests!=210)throw new IllegalStateException("Budget mismatch");
   var best=Ga.best(history,1).getFirst();row(out.resolve("best_parameters.csv"),"evaluation_id","generation","parameters","predicted_kl");row(out.resolve("best_parameters.csv"),best.id(),best.generation(),best.genes().values(),best.fitness());
   long accepted=Files.readAllLines(out.resolve("output_parameters.csv")).stream().skip(1).filter(s->s.contains("\"true\",\"true\",\"true\"")).count();double elapsed=(System.nanoTime()-start)/1e9;row(root.resolve("runtime_summary.csv"),run,seed,history.size(),best.fitness(),accepted,elapsed);System.out.println("run="+run+" seconds="+elapsed+" best="+best.fitness());
  }
 }
}
