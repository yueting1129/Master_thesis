package org.matsim.surrogate;

import java.nio.file.*;
import java.util.*;

/** Reconstruct the lowest macro RMSE round, without replacing the original model. */
public final class BestValidation {
    public static void main(String[] args)throws Exception {
        Path root=Path.of("surrogate_output/group_validation"),out=root.resolve("best_run"),input=Path.of("output_summary");
        if(!Files.readString(root.resolve("run_status.txt")).startsWith("COMPLETED"))throw new IllegalStateException("Validation incomplete");
        var rows=Csv.read(root.resolve("round_metrics.csv"));Map<String,Integer> h=new HashMap<>();for(int i=0;i<rows.get(0).length;i++)h.put(rows.get(0)[i],i);
        var best=rows.stream().skip(1).filter(r->r[h.get("model")].equals("RandomForest")&&r[h.get("mode")].equals("macro_mean")).min(Comparator.comparingDouble(r->Double.parseDouble(r[h.get("rmse_pp")]))).orElseThrow();
        long seed=Long.parseLong(best[h.get("split_seed")]);
        String settings=Files.readString(root.resolve("validation_settings.txt"));for(String file:Data.FILES)if(!settings.contains("sha256."+file+"="+GroupValidation.hash(input.resolve(file))))throw new IllegalStateException("Input changed: "+file);
        Files.createDirectories(out);Files.writeString(out.resolve("run_status.txt"),"STARTED best-round reconstruction\n");
        try {
            var audit=Data.audit(input,null);if(audit.conflicts()!=0)throw new IllegalStateException("Conflicting duplicates");
            var kl=CalibrationKl.read(Path.of("calibration.properties"));for(var s:audit.unique())if(!(Math.abs(kl.value(s.y())-s.recordedKl())<=5e-7))throw new IllegalStateException("KL mismatch");
            List<Data.Sample> train=new ArrayList<>(),test=new ArrayList<>();Pipeline.split(audit.unique(),train,test,out,seed);
            var fit=Forest.fit(train);fit.model().validateLeaves();double[][] p=new double[test.size()][],base=new double[test.size()][];double[] mean=new double[3];
            for(var s:train)for(int j=0;j<3;j++)mean[j]+=s.y()[j]/train.size();for(int i=0;i<test.size();i++){p[i]=fit.model().predict(test.get(i).x());base[i]=mean.clone();}
            var rf=Pipeline.exportPredictions(out.resolve("test_predictions.csv"),test,p,null,kl);var bp=Pipeline.exportPredictions(null,test,base,null,kl);
            if(Math.abs(rf.meanRmse()-Double.parseDouble(best[h.get("rmse_pp")]))>1e-12||Math.abs(rf.meanMae()-Double.parseDouble(best[h.get("mae_pp")]))>1e-12||Math.abs(rf.kl()-Double.parseDouble(best[h.get("kl_prediction_mae_nats")]))>1e-12)throw new IllegalStateException("Reconstructed metrics do not match selected round");
            List<List<?>> metrics=new ArrayList<>();metrics.add(List.of("model","subset","mode","n","mae_pp","rmse_pp","kl_prediction_mae_nats"));Pipeline.metricRows(metrics,"RandomForest","selected_best_of_10",rf);Pipeline.metricRows(metrics,"MeanPredictor","selected_best_of_10",bp);Csv.write(out.resolve("evaluation_metrics.csv"),metrics);
            List<List<?>> corr=new ArrayList<>();corr.add(List.of("mode","pearson_r","r_squared"));List<List<?>> importance=new ArrayList<>();importance.add(List.of("feature","evaluation_mdi"));
            for(int j=0;j<3;j++){double[] c=Plots.correlation(test,p,j);corr.add(List.of(Data.MODES[j],c[0],c[1]));}Csv.write(out.resolve("correlation_metrics.csv"),corr);
            for(int j=0;j<6;j++)importance.add(List.of(Data.FEATURES[j],fit.model().importance[j]));Csv.write(out.resolve("feature_importance.csv"),importance);
            fit.model().save(out.resolve("evaluation_forest.ser"));
            Plots.write(out,test,p,rf,bp,fit.model().importance,"Selected best of 10 by macro RMSE | Split seed "+seed+" | Forest seed 42 | Selection-biased test performance");
            Files.writeString(out.resolve("selection_settings.txt"),"selection_metric=minimum macro RMSE among split seeds 43..52\nselected_split_seed="+seed+"\nforest_seed="+Forest.SEED+"\ntraining_n="+train.size()+"\ntesting_n="+test.size()+"\ncorrelation=Pearson r; R-squared = 1 - SSE/SST; not used for selection\nwarning=Selected using held-out scores; optimistic selection, not independent final assessment. Use ten-round summaries for overall performance.\n"+settings);
            Files.writeString(out.resolve("run_status.txt"),"COMPLETED best-round reconstruction "+java.time.Instant.now()+"\n");
            System.out.printf(Locale.ROOT,"Selected seed %d: MAE=%.9f RMSE=%.9f KL=%.9f; saved 9 plots to %s%n",seed,rf.meanMae(),rf.meanRmse(),rf.kl(),out.resolve("plots"));
        }catch(Exception e){Files.writeString(out.resolve("run_status.txt"),"FAILED "+e+"\n");throw e;}
    }
}
