package org.matsim.surrogate;

import java.nio.file.*;
import java.util.*;

final class Pipeline {
    record Metrics(double[] mae,double[] rmse,double kl,int n){double meanMae(){return Arrays.stream(mae).average().orElseThrow();}double meanRmse(){return Arrays.stream(rmse).average().orElseThrow();}}
    static void run(List<Data.Sample> all,Path input,Path out)throws Exception {
        run(all,input,out,Path.of("calibration.properties"));
    }
    static void run(List<Data.Sample> all,Path input,Path out,Path contract)throws Exception {
        long start=System.nanoTime();CalibrationKl kl=CalibrationKl.read(contract);
        // Validate against every recorded KL, allowing scientific notation/CSV rounding.
        List<List<?>> klAudit=new ArrayList<>();klAudit.add(List.of("id","recorded_kl","recomputed_kl","absolute_difference","within_5e-7"));boolean mismatch=false;
        for(var s:all){double actual=kl.value(s.y()),difference=Math.abs(actual-s.recordedKl());boolean match=difference<=5e-7;klAudit.add(List.of(s.id(),s.recordedKl(),actual,difference,match));mismatch|=!match;}
        Csv.write(out.resolve("kl_validation.csv"),klAudit);if(mismatch)throw new IllegalStateException("KL contract does not match existing calibration values; see kl_validation.csv");
        List<Data.Sample> train=new ArrayList<>(),test=new ArrayList<>();split(all,train,test,out);
        Data.write(out.resolve("training_data.csv"),train);Data.write(out.resolve("testing_data.csv"),test);
        Files.copy(contract,out.resolve("calibration_contract.properties"),StandardCopyOption.REPLACE_EXISTING);
        List<List<?>> times=new ArrayList<>();times.add(List.of("stage","seconds","available_processors","java_version"));
        long t=System.nanoTime();var fit=Forest.fit(train);time(times,"evaluation_model_training",t);
        fit.model().validateLeaves();fit.model().save(out.resolve("evaluation_forest.ser"));
        Forest restored=Forest.load(out.resolve("evaluation_forest.ser"));
        double[][] predictions=new double[test.size()][3],baseline=new double[test.size()][3];double[] mean=new double[3];
        for(var s:train)for(int j=0;j<3;j++)mean[j]+=s.y()[j]/train.size();
        for(int i=0;i<test.size();i++){predictions[i]=fit.model().predict(test.get(i).x());baseline[i]=mean.clone();if(!Arrays.equals(predictions[i],restored.predict(test.get(i).x())))throw new AssertionError("Serialization roundtrip mismatch");}
        t=System.nanoTime();Metrics rf=exportPredictions(out.resolve("test_predictions.csv"),test,predictions,null,kl);
        Metrics bp=exportPredictions(out.resolve("baseline_predictions.csv"),test,baseline,null,kl);
        Metrics oob=exportPredictions(out.resolve("oob_predictions.csv"),train,fit.oob(),fit.votes(),kl);
        List<List<?>> metrics=new ArrayList<>();metrics.add(List.of("model","subset","mode","n","mae_pp","rmse_pp","kl_prediction_mae_nats"));
        metricRows(metrics,"RandomForest","held_out",rf);metricRows(metrics,"MeanPredictor","held_out",bp);metricRows(metrics,"RandomForest","training_OOB_supplementary",oob);Csv.write(out.resolve("evaluation_metrics.csv"),metrics);
        List<List<?>> comparison=new ArrayList<>();comparison.add(List.of("mode","rf_mae_pp","baseline_mae_pp","mae_reduction_percent","rf_rmse_pp","baseline_rmse_pp","rmse_reduction_percent"));
        for(int j=0;j<4;j++){double a=j==3?rf.meanMae():rf.mae[j],b=j==3?bp.meanMae():bp.mae[j],c=j==3?rf.meanRmse():rf.rmse[j],d=j==3?bp.meanRmse():bp.rmse[j];comparison.add(List.of(j==3?"macro_mean":Data.MODES[j],a,b,reduction(a,b),c,d,reduction(c,d)));}Csv.write(out.resolve("model_comparison.csv"),comparison);
        time(times,"evaluation_and_prediction_export",t);
        t=System.nanoTime();var finalFit=Forest.fit(all);time(times,"final_model_training",t);finalFit.model().validateLeaves();finalFit.model().save(out.resolve("final_forest.ser"));
        // Final OOB is separately labelled; held-out metrics above belong ONLY to evaluation_forest.
        exportPredictions(out.resolve("final_oob_predictions.csv"),all,finalFit.oob(),finalFit.votes(),kl);
        List<List<?>> importance=new ArrayList<>();importance.add(List.of("feature","evaluation_mdi","final_mdi","method"));
        for(int j=0;j<6;j++)importance.add(List.of(Data.FEATURES[j],fit.model().importance[j],finalFit.model().importance[j],"Normalized mean decrease in joint squared error; training only; biased toward more split opportunities"));Csv.write(out.resolve("feature_importance.csv"),importance);
        t=System.nanoTime();Plots.write(out,test,predictions,rf,bp,fit.model().importance);time(times,"visualizations",t);
        Files.writeString(out.resolve("model_settings.json"),settings(train.size(),test.size(),all.size()));
        time(times,"pipeline_after_data_audit_total",start);Csv.write(out.resolve("runtime_summary.csv"),times);
        System.out.printf(Locale.ROOT,"Train=%d test=%d final=%d; RF MAE=%.6f pp RMSE=%.6f pp; baseline MAE=%.6f pp RMSE=%.6f pp%n",train.size(),test.size(),all.size(),rf.meanMae(),rf.meanRmse(),bp.meanMae(),bp.meanRmse());
    }
    static void split(List<Data.Sample> all,List<Data.Sample> train,List<Data.Sample> test,Path out)throws Exception {
        split(all,train,test,out,42);
    }
    static void split(List<Data.Sample> all,List<Data.Sample> train,List<Data.Sample> test,Path out,long splitSeed)throws Exception {
        Random random=new Random(splitSeed);Map<String,Set<Integer>> selected=new LinkedHashMap<>();List<List<?>> rows=new ArrayList<>();rows.add(List.of("method","repetition","subset","retained_samples"));
        for(String method:Data.METHODS){List<Integer> reps=new ArrayList<>(List.of(1,2,3,4,5,6,7,8,9));Collections.shuffle(reps,random);selected.put(method,new HashSet<>(reps.subList(0,7)));}
        Set<String> keys=new HashSet<>();for(var s:all){if(!keys.add(s.key()))throw new AssertionError("Duplicate parameter key");(selected.get(s.method()).contains(s.repetition())?train:test).add(s);}
        for(String method:Data.METHODS)for(int r=1;r<=9;r++){int rep=r;rows.add(List.of(method,r,selected.get(method).contains(r)?"training":"testing",all.stream().filter(s->s.method().equals(method)&&s.repetition()==rep).count()));}if(out!=null)Csv.write(out.resolve("split_repetitions.csv"),rows);
        if(train.isEmpty()||test.isEmpty())throw new IllegalArgumentException("Empty split");
    }
    static Metrics exportPredictions(Path file,List<Data.Sample> samples,double[][] predictions,int[] votes,CalibrationKl kl)throws Exception {
        List<List<?>> rows=new ArrayList<>();List<Object> header=new ArrayList<>(List.of("method","repetition","simulation","all_source_ids","oob_trees"));for(String m:Data.MODES)header.addAll(List.of(m+"_actual",m+"_predicted",m+"_error_pp",m+"_absolute_error_pp",m+"_squared_error_pp2"));header.addAll(List.of("actual_kl","predicted_kl","kl_absolute_error","recorded_kl"));rows.add(header);
        double[] mae=new double[3],rmse=new double[3];double klError=0;int count=0;
        for(int i=0;i<samples.size();i++){var s=samples.get(i);double[] p=predictions[i];List<Object> row=new ArrayList<>(List.of(s.method(),s.repetition(),s.simulation(),String.join(";",s.provenance()),votes==null?"":votes[i]));
            if(votes!=null&&votes[i]==0){for(int j=0;j<3;j++)row.addAll(List.of(s.y()[j],"NA","NA","NA","NA"));row.addAll(List.of(kl.value(s.y()),"NA","NA",s.recordedKl()));rows.add(row);continue;}
            if(Math.abs(Arrays.stream(p).sum()-1)>Data.SUM_TOL)throw new AssertionError("Prediction sum constraint failed");
            for(int j=0;j<3;j++){if(!Double.isFinite(p[j])||p[j]<0||p[j]>1)throw new AssertionError("Invalid prediction");double e=100*(p[j]-s.y()[j]);mae[j]+=Math.abs(e);rmse[j]+=e*e;row.addAll(List.of(s.y()[j],p[j],e,Math.abs(e),e*e));}
            double actualKl=kl.value(s.y()),predKl=kl.value(p),ke=Math.abs(actualKl-predKl);
            if(!Double.isFinite(ke))throw new IllegalStateException("Nonfinite KL prediction error for "+s.id()+" under original calibration zero rules; no smoothing applied");
            klError+=ke;row.addAll(List.of(actualKl,predKl,ke,s.recordedKl()));rows.add(row);count++;
        }
        if(count==0)throw new IllegalArgumentException("No evaluable predictions");for(int j=0;j<3;j++){mae[j]/=count;rmse[j]=Math.sqrt(rmse[j]/count);}if(file!=null)Csv.write(file,rows);return new Metrics(mae,rmse,klError/count,count);
    }
    static void metricRows(List<List<?>> rows,String model,String subset,Metrics m){for(int j=0;j<3;j++)rows.add(List.of(model,subset,Data.MODES[j],m.n,m.mae[j],m.rmse[j],""));rows.add(List.of(model,subset,"macro_mean",m.n,m.meanMae(),m.meanRmse(),m.kl));}
    static Object reduction(double rf,double mean){return mean==0?"NA":100*(mean-rf)/mean;}
    static void time(List<List<?>> rows,String stage,long start){rows.add(List.of(stage,(System.nanoTime()-start)/1e9,Runtime.getRuntime().availableProcessors(),System.getProperty("java.version")));}
    static String settings(int train,int test,int all){return """
        {
          "implementation": "joint-cart-java-1.0.0",
          "external_ml_library": null,
          "library_deviation": "Tribuo 4.3.2 minChildWeight does not enforce minimum leaf size; project-local joint CART used",
          "trees": 1000, "candidate_features_per_split": 2, "min_leaf_size": 5,
          "min_leaf_semantics": "bootstrap draw count including multiplicity",
          "criterion": "arithmetic mean of three output squared errors",
          "max_depth": null, "min_samples_split": 2, "effective_min_samples_split": 10,
          "bootstrap": true, "bootstrap_fraction": 1.0, "replacement": true,
          "max_leaf_nodes": null, "min_impurity_decrease": 0, "pruning": false,
          "seed": 42, "split_seed": 42, "rng": "java.util.Random",
          "split_method_order": ["MCMC", "Rejection", "PSO", "GA"],
          "split_algorithm": "shuffle sorted repetitions with one seeded RNG; first seven train",
          "duplicate_policy": "retain first numeric-exact feature tuple in method/repetition/simulation order; retain all source IDs",
          "output_conflict_tolerance": 2e-9, "share_sum_tolerance": 2e-8,
          "normalization": false, "leaf_prediction": "three arithmetic means sharing one leaf",
          "oob": true, "oob_is_independent_test": false,
          "hyperparameter_tuning": false, "cross_validation": false,
          "importance": "per-tree normalized joint SSE decrease, averaged then normalized; training MDI",
          "serialization": "Java ObjectOutputStream; Forest serialVersionUID=1; trusted files only",
          "held_out_metrics_apply_to": "evaluation_forest.ser only",
          "final_model_has_independent_test": false,
          "parallel_cores": %d, "training_samples": %d, "testing_samples": %d, "final_samples": %d,
          "java_version": "%s"
        }
        """.formatted(Runtime.getRuntime().availableProcessors(),train,test,all,System.getProperty("java.version"));}
}
