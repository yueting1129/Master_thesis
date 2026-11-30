package org.matsim.ga;

import java.nio.file.*;
import java.util.*;
import org.matsim.core.config.ConfigUtils;

/** Runs only after search. Never calls the simulation adapter or changes a candidate. */
public final class PostAnalysis {
    private PostAnalysis() {}
    public static void run(Path repetition,DataFiles.Reference reference,boolean calibrationComplete) throws Exception {
        long start=System.nanoTime();Path out=repetition.resolve("post_analysis");Files.createDirectory(out);
        String completeness="INCOMPLETE",problem="";
        try {
            reference.verifyCurrentFiles();
            // Resolve the archive from the persisted selected evaluation, never from evaluation 40.
            List<String> selected;
            try(var csv=new DataFiles.Csv(repetition.resolve("best_parameters.csv"),',')) {
                var expected=Calibration.join(List.of("evaluation_id","generation"),Ga.NAMES,List.of("kl","archive"));
                if(!expected.equals(csv.next()))throw new IllegalStateException("Invalid best_parameters header");
                selected=csv.next();if(csv.next()!=null)throw new IllegalStateException("Multiple final best parameters");
            }
            if(selected==null)throw new IllegalStateException("No finite best-so-far individual");
            if(selected.size()!=10)throw new IllegalStateException("Invalid best_parameters row");
            int id=Integer.parseInt(selected.get(0));Path archive=Path.of(selected.get(9));
            List<Double> genes=new ArrayList<>();for(int j=0;j<6;j++)genes.add(Double.parseDouble(selected.get(j+2)));
            MatsimAdapter.verify(ConfigUtils.loadConfig(archive.resolve("output_config.xml").toString()),new Ga.Genes(genes));
            var simulated=DataFiles.shares(archive.resolve("modestats.csv"));
            DataFiles.row(out.resolve("mode_share_comparison.csv"),"evaluation_id","mode","observed","simulated","error");
            for(int j=0;j<3;j++)DataFiles.row(out.resolve("mode_share_comparison.csv"),id,List.of("car","pt","walk").get(j),reference.target().values().get(j),simulated.values().get(j),simulated.values().get(j)-reference.target().values().get(j));
            // First extraction of true reference parameters occurs here, after search has ended.
            var truth=MatsimAdapter.parameters(ConfigUtils.loadConfig(reference.directory().resolve("output_config.xml").toString()));
            DataFiles.row(out.resolve("parameter_recovery.csv"),"parameter","reference","calibrated","signed_error","absolute_error");
            for(int j=0;j<6;j++) {double value=Double.parseDouble(selected.get(j+2)),error=value-truth.get(j);DataFiles.row(out.resolve("parameter_recovery.csv"),Ga.NAMES.get(j),truth.get(j),value,error,Math.abs(error));}
            DataFiles.configXml(archive.resolve("output_config.xml"));DataFiles.validateTrips(DataFiles.trips(archive));
            DataFiles.row(out.resolve("archived_sources.csv"),"role","path");
            DataFiles.row(out.resolve("archived_sources.csv"),"observed_trips",reference.tripFile());DataFiles.row(out.resolve("archived_sources.csv"),"best_simulated_trips",DataFiles.trips(archive));
            DataFiles.row(out.resolve("archived_sources.csv"),"reference_settings",reference.directory().resolve("output_config.xml"));
            for(String optional:List.of("traveldistancestats.csv","scorestats.csv")) {
                DataFiles.row(out.resolve("archived_sources.csv"),"observed_"+optional,Files.exists(reference.directory().resolve(optional))?reference.directory().resolve(optional):"UNAVAILABLE");
                DataFiles.row(out.resolve("archived_sources.csv"),"simulated_"+optional,Files.exists(archive.resolve(optional))?archive.resolve(optional):"UNAVAILABLE");
            }
            completeness="REQUIRED_ARCHIVES_COMPLETE";
        } catch(Exception e) {problem=e.toString();}
        Files.writeString(out.resolve("unresolved_conventions.txt"),"Trip filtering, weights, travel-time interpretation, distance choice, distribution summaries and distance-bin boundaries are not specified. Trip comparisons are deferred; archived data is preserved. No additional MATSim execution is permitted here.\n");
        DataFiles.row(out.resolve("analysis_summary.csv"),"calibration_complete","archive_completeness","trip_analysis","problem","post_analysis_seconds");
        DataFiles.row(out.resolve("analysis_summary.csv"),calibrationComplete,completeness,"DEFERRED_UNDEFINED_CONVENTIONS",problem,Calibration.seconds(start));
    }
}
