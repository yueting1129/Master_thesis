package org.matsim.surrogate;

import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;

/** Repeated grouped holdout; only consolidated results are persisted. */
public final class GroupValidation {
    static final long[] SPLIT_SEEDS={43,44,45,46,47,48,49,50,51,52};
    static double[] stats(double[] values) {
        double mean=Arrays.stream(values).average().orElseThrow(),ss=0;
        for(double v:values)ss+=(v-mean)*(v-mean);
        return new double[]{mean,Math.sqrt(ss/(values.length-1)),Arrays.stream(values).min().orElseThrow(),Arrays.stream(values).max().orElseThrow()};
    }
    public static void main(String[] args)throws Exception {
        Path input=Path.of(args.length>0?args[0]:"output_summary"),out=Path.of(args.length>1?args[1]:"surrogate_output/group_validation");
        if(out.toAbsolutePath().normalize().startsWith(input.toAbsolutePath().normalize()))throw new IllegalArgumentException("Output must be outside input");
        Files.createDirectories(out);Files.writeString(out.resolve("run_status.txt"),"STARTED grouped validation\n");
        try { run(input,out);Files.writeString(out.resolve("run_status.txt"),"COMPLETED grouped validation "+java.time.Instant.now()+"\n"); }
        catch(Exception e){Files.writeString(out.resolve("run_status.txt"),"FAILED: "+e+"\nDo not use stale summary files.\n");throw e;}
    }
    static void run(Path input,Path out)throws Exception {
        if(Forest.SEED!=42)throw new IllegalStateException("Forest seed must remain 42");
        var audit=Data.audit(input,null);if(audit.conflicts()!=0)throw new IllegalStateException("Conflicting duplicate outputs");
        var all=audit.unique();CalibrationKl kl=CalibrationKl.read(Path.of("calibration.properties"));
        for(var s:all)if(!(Math.abs(kl.value(s.y())-s.recordedKl())<=5e-7))throw new IllegalStateException("KL mismatch: "+s.id());
        List<List<?>> rounds=new ArrayList<>();rounds.add(List.of("split_seed","forest_seed","training_n","testing_n","test_repetitions","model","mode","mae_pp","rmse_pp","kl_prediction_mae_nats"));
        Map<String,List<Double>> collected=new LinkedHashMap<>();
        for(long seed:SPLIT_SEEDS) {
            List<Data.Sample> train=new ArrayList<>(),test=new ArrayList<>();Pipeline.split(all,train,test,null,seed);
            Set<String> trainGroups=new HashSet<>();for(var s:train)trainGroups.add(s.method()+":"+s.repetition());
            StringJoiner groups=new StringJoiner("; ");
            for(String method:Data.METHODS){var reps=new TreeSet<Integer>();for(var s:test)if(s.method().equals(method))reps.add(s.repetition());if(reps.size()!=2)throw new IllegalStateException("Expected two held-out repetitions");groups.add(method+":"+reps);}
            for(var s:test)if(trainGroups.contains(s.method()+":"+s.repetition()))throw new IllegalStateException("Group leakage");
            var fit=Forest.fit(train);fit.model().validateLeaves();
            double[] mean=new double[3];for(var s:train)for(int j=0;j<3;j++)mean[j]+=s.y()[j]/train.size();
            double[][] pred=new double[test.size()][],base=new double[test.size()][];
            for(int i=0;i<test.size();i++){pred[i]=fit.model().predict(test.get(i).x());base[i]=mean.clone();}
            var rf=Pipeline.exportPredictions(null,test,pred,null,kl);var bp=Pipeline.exportPredictions(null,test,base,null,kl);
            for(int model=0;model<2;model++){
                String name=model==0?"RandomForest":"MeanPredictor";var m=model==0?rf:bp;
                for(int j=0;j<4;j++){
                    String mode=j==3?"macro_mean":Data.MODES[j];double mae=j==3?m.meanMae():m.mae()[j],rmse=j==3?m.meanRmse():m.rmse()[j];
                    rounds.add(List.of(seed,Forest.SEED,train.size(),test.size(),groups.toString(),name,mode,mae,rmse,j==3?m.kl():""));
                    add(collected,name,mode,"mae_pp",mae);add(collected,name,mode,"rmse_pp",rmse);if(j==3)add(collected,name,mode,"kl_prediction_mae_nats",m.kl());
                    if(model==0){double bm=j==3?bp.meanMae():bp.mae()[j],br=j==3?bp.meanRmse():bp.rmse()[j];if(bm>0)add(collected,"RF_vs_baseline",mode,"mae_reduction_percent",100*(bm-mae)/bm);if(br>0)add(collected,"RF_vs_baseline",mode,"rmse_reduction_percent",100*(br-rmse)/br);}
                }
            }
            System.out.printf(Locale.ROOT,"Split seed %d: train=%d test=%d MAE=%.6f RMSE=%.6f KL=%.6f%n",seed,train.size(),test.size(),rf.meanMae(),rf.meanRmse(),rf.kl());
        }
        List<List<?>> summary=new ArrayList<>();summary.add(List.of("model","mode","metric","rounds","mean","sample_stddev","min","max"));
        for(var e:collected.entrySet()){String[] key=e.getKey().split("\\|");double[] s=stats(e.getValue().stream().mapToDouble(Double::doubleValue).toArray());summary.add(List.of(key[0],key[1],key[2],e.getValue().size(),s[0],s[1],s[2],s[3]));}
        Csv.write(out.resolve("round_metrics.csv"),rounds);Csv.write(out.resolve("summary_metrics.csv"),summary);
        StringBuilder settings=new StringBuilder("validation=repeated_grouped_holdout\nsplit_seeds="+Arrays.toString(SPLIT_SEEDS)+"\nforest_seed="+Forest.SEED+"\ntrees="+Forest.TREES+"\ncandidate_features=2\nmin_leaf_bootstrap_draws=5\nunique_samples="+all.size()+"\ntrain_repetitions_per_method=7\ntest_repetitions_per_method=2\nmethod_order="+Arrays.toString(Data.METHODS)+"\nrng=java.util.Random\naggregation=equal weight per round; sample standard deviation (n-1); macro RMSE is mean of mode RMSEs\nlimitations=overlapping holdouts; variation is not a confidence interval; final model is not evaluated\ndeduplication=retain first exact parameter tuple; group follows retained source\njava_version="+System.getProperty("java.version")+"\nimplementation="+Forest.VERSION+"\n");
        for(String file:Data.FILES)settings.append("sha256.").append(file).append('=').append(hash(input.resolve(file))).append('\n');
        settings.append("calibration_contract:\n").append(Files.readString(Path.of("calibration.properties")));
        Files.writeString(out.resolve("validation_settings.txt"),settings);
    }
    static void add(Map<String,List<Double>> values,String model,String mode,String metric,double value){values.computeIfAbsent(model+"|"+mode+"|"+metric,k->new ArrayList<>()).add(value);}
    static String hash(Path path)throws Exception{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path)));}
}
