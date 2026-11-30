package org.matsim.surrogate;

import java.nio.file.*;
import java.util.*;

public final class SelfTest {
    static void check(boolean condition,String message){if(!condition)throw new AssertionError(message);}
    public static void main(String[] args)throws Exception {
        Path out=Path.of("target/self-test");Files.createDirectories(out);
        List<Data.Sample> data=new ArrayList<>();Random rng=new Random(17);
        for(int i=0;i<90;i++){double[] x=new double[6];for(int j=0;j<6;j++)x[j]=rng.nextDouble();double a=.1+.5*x[0],b=.1+.2*x[1];data.add(new Data.Sample("MCMC",i%9+1,"sim_"+i,"synthetic",x,new double[]{a,b,1-a-b},0,Arrays.toString(x),new ArrayList<>(List.of("synthetic:"+i))));}
        var a=Forest.fit(data,80,1);var b=Forest.fit(data,80,Math.min(4,Runtime.getRuntime().availableProcessors()));a.model().validateLeaves();b.model().validateLeaves();
        a.model().save(out.resolve("test.ser"));Forest loaded=Forest.load(out.resolve("test.ser"));
        for(int i=0;i<data.size();i++){double[] p=a.model().predict(data.get(i).x());check(Arrays.equals(p,b.model().predict(data.get(i).x())),"Scheduling changes prediction");check(Arrays.equals(p,loaded.predict(data.get(i).x())),"Serialization changes prediction");check(Math.abs(Arrays.stream(p).sum()-1)<1e-12,"Joint predictions do not sum to one");check(Arrays.equals(a.oob()[i],b.oob()[i]),"Scheduling changes OOB");}
        Random seeds=new Random(42);int[] votes=new int[data.size()];for(int t=0;t<80;t++){Random draws=new Random(seeds.nextLong());boolean[] inBag=new boolean[data.size()];for(int i=0;i<data.size();i++)inBag[draws.nextInt(data.size())]=true;for(int i=0;i<data.size();i++)if(!inBag[i])votes[i]++;}check(Arrays.equals(votes,a.votes()),"OOB membership disagrees with independent bootstrap reconstruction");
        List<Data.Sample> constants=new ArrayList<>();for(var s:data)constants.add(new Data.Sample(s.method(),s.repetition(),s.simulation(),s.source(),s.x(),new double[]{.2,.3,.5},0,s.key(),s.provenance()));
        var constantFit=Forest.fit(constants,30,2);double[] cp=constantFit.model().predict(data.get(0).x());for(int j=0;j<3;j++)check(Math.abs(cp[j]-constants.get(0).y()[j])<1e-12,"Constant target prediction is incorrect");
        List<Data.Sample> train=new ArrayList<>(),test=new ArrayList<>();Pipeline.split(data,train,test,out);check(train.size()==70&&test.size()==20,"Group split count");Set<Integer> reps=new HashSet<>();for(var s:train)reps.add(s.repetition());for(var s:test)check(!reps.contains(s.repetition()),"Group leakage");
        Path csv=out.resolve("quoted.csv");Csv.write(csv,List.of(List.of("a,b","a\"b","multiline\nvalue","")));check(Arrays.equals(Csv.read(csv).get(0),new String[]{"a,b","a\"b","multiline\nvalue",""}),"CSV roundtrip");
        double[] stats=GroupValidation.stats(new double[]{1,2,3});check(Arrays.equals(stats,new double[]{2,1,1,3}),"Validation sample standard deviation");
        Set<String> splits=new HashSet<>();for(long seed:GroupValidation.SPLIT_SEEDS){
            List<Data.Sample> tr=new ArrayList<>(),te=new ArrayList<>(),tr2=new ArrayList<>(),te2=new ArrayList<>();
            Pipeline.split(data,tr,te,null,seed);Pipeline.split(data,tr2,te2,null,seed);
            check(te.equals(te2)&&tr.equals(tr2),"Split seed not reproducible");check(tr.size()==70&&te.size()==20,"Repeated split ratio");
            Set<Integer> trainingGroups=new HashSet<>();for(var s:tr)trainingGroups.add(s.repetition());for(var s:te)check(!trainingGroups.contains(s.repetition()),"Repeated group leakage");
            splits.add(te.stream().map(Data.Sample::id).toList().toString());
        }check(splits.size()>1,"Changing split seeds did not change held-out groups");
        Path contract=out.resolve("kl.properties");Files.writeString(contract,"calibration.contract.confirmed=true\nsummary.iteration400.confirmed=true\nobserved.car=0.2\nobserved.pt=0.3\nobserved.walk=0.5\nkl.direction=observed||simulated\nkl.zero.rule=none\nkl.epsilon=0\n");CalibrationKl kl=CalibrationKl.read(contract);check(Math.abs(kl.value(new double[]{.2,.3,.5}))<1e-14,"KL identity");double expected=.2*Math.log(.2/.4)+.3*Math.log(.3/.2)+.5*Math.log(.5/.4);check(Math.abs(kl.value(new double[]{.4,.2,.4})-expected)<1e-14,"KL direction");
        check(kl.value(new double[]{0,.4,.6})==Double.POSITIVE_INFINITY,"Original calibration must return infinity for a zero simulated share with positive observed share");
        double[][] pred=new double[data.size()][];for(int i=0;i<data.size();i++)pred[i]=data.get(i).y().clone();var metric=Pipeline.exportPredictions(out.resolve("perfect.csv"),data,pred,null,kl);check(metric.meanMae()==0&&metric.meanRmse()==0&&metric.kl()==0,"Perfect metrics must be zero");
        for(int i=0;i<data.size();i++){pred[i][0]+=.01;pred[i][1]-=.01;}metric=Pipeline.exportPredictions(out.resolve("known_errors.csv"),data,pred,null,kl);check(Math.abs(metric.meanMae()-2.0/3)<1e-12&&Math.abs(metric.meanRmse()-2.0/3)<1e-12,"Percentage-point metrics incorrect");
        var memoryMetric=Pipeline.exportPredictions(null,data,pred,null,kl);check(Arrays.equals(metric.mae(),memoryMetric.mae())&&Arrays.equals(metric.rmse(),memoryMetric.rmse())&&metric.kl()==memoryMetric.kl(),"In-memory validation metrics differ from exported metrics");
        Plots.write(out,data,pred,metric,metric,a.model().importance);
        List<Data.Sample> integration=new ArrayList<>();for(var s:data)integration.add(new Data.Sample(s.method(),s.repetition(),s.simulation(),s.source(),s.x(),s.y(),kl.value(s.y()),s.key(),s.provenance()));
        Path full=out.resolve("full-pipeline");Files.createDirectories(full);Pipeline.run(integration,out,full,contract);
        for(String file:List.of("training_data.csv","testing_data.csv","model_settings.json","test_predictions.csv","evaluation_metrics.csv","oob_predictions.csv","feature_importance.csv","runtime_summary.csv","baseline_predictions.csv","model_comparison.csv","evaluation_forest.ser","final_forest.ser"))check(Files.size(full.resolve(file))>0,"Missing pipeline output: "+file);
        System.out.println("PASS: joint predictions, strict leaf minimum, scheduling reproducibility, bootstrap/OOB membership, serialization, constant targets, grouped split, CSV, KL, pp metrics, PNG exports.");
    }
}
