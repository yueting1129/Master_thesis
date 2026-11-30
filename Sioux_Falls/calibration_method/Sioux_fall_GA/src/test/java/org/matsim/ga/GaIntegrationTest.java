package org.matsim.ga;

import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.matsim.core.config.*;
import org.matsim.core.config.groups.ReplanningConfigGroup;
import static org.junit.jupiter.api.Assertions.*;

/** Real miniature MATSim execution plus archive integration. Never runs the Sioux Falls calibration. */
class GaIntegrationTest {
    static final Ga.Genes GENES=new Ga.Genes(List.of(-0.25,0.,-0.5,-0.25,0.,-0.75));
    Path area(String name) throws Exception {return Files.createDirectories(Path.of("target","ga-integration",name+"-"+UUID.randomUUID()).toAbsolutePath());}

    @Test @Timeout(value=240,unit=TimeUnit.SECONDS)
    void realWorkerThroughIteration400() throws Exception {
        Path dir=area("real-worker");
        Files.writeString(dir.resolve("network.xml"),"""
            <?xml version="1.0"?><!DOCTYPE network SYSTEM "http://www.matsim.org/files/dtd/network_v2.dtd">
            <network><nodes><node id="1" x="0" y="0"/><node id="2" x="100" y="0"/><node id="3" x="200" y="0"/></nodes>
            <links><link id="1" from="1" to="2" length="100" freespeed="10" capacity="3600" permlanes="1" modes="car"/>
            <link id="2" from="2" to="3" length="100" freespeed="10" capacity="3600" permlanes="1" modes="car"/>
            <link id="3" from="3" to="1" length="200" freespeed="10" capacity="3600" permlanes="1" modes="car"/></links></network>
            """);
        StringBuilder plans=new StringBuilder("<?xml version=\"1.0\"?><!DOCTYPE population SYSTEM \"http://www.matsim.org/files/dtd/population_v6.dtd\"><population>");
        for(String mode:List.of("car","pt","walk"))plans.append("<person id=\"").append(mode).append("\"><plan selected=\"yes\"><activity type=\"home\" link=\"1\" x=\"0\" y=\"0\" end_time=\"00:00:10\"/><leg mode=\"").append(mode).append("\"/><activity type=\"work\" link=\"3\" x=\"200\" y=\"0\"/></plan></person>");
        Files.writeString(dir.resolve("plans.xml"),plans.append("</population>").toString());
        Config c=ConfigUtils.createConfig();c.network().setInputFile("network.xml");c.plans().setInputFile("plans.xml");
        c.qsim().setStartTime(0);c.qsim().setEndTime(300);c.controller().setCreateGraphs(false);c.controller().setWriteEventsInterval(0);c.controller().setWritePlansInterval(0);c.controller().setWriteTripsInterval(400);
        for(String type:List.of("home","work"))c.scoring().getOrCreateScoringParameters(null).getOrCreateActivityParams(type).setTypicalDuration(3600);
        c.replanning().addStrategySettings(new ReplanningConfigGroup.StrategySettings().setStrategyName("ChangeExpBeta").setWeight(1));
        Path base=dir.resolve("base.xml");new ConfigWriter(c).write(base.toString());String before=DataFiles.sha256(base);
        Path attempt=Files.createDirectory(dir.resolve("attempt"));
        var settings=new Settings(base,new Properties(),base,Path.of("observed_data"),dir,1,101);
        Calibration.Result result=Calibration.matsim(settings).execute(1,0,GENES,1,attempt);
        assertEquals(Calibration.Status.SUCCESS,result.status(),()->result.reason()+"; see "+attempt.resolve("execution.log"));
        assertEquals("",result.archivalProblem());assertEquals(before,DataFiles.sha256(base));
        assertEquals(new Ga.Shares(1./3,1./3,1./3),result.shares());
        assertTrue(Files.exists(result.archive().resolve("output_trips.csv.gz")));
        assertTrue(Files.exists(attempt.resolve("generated_config.xml")));
        assertFalse(Files.exists(result.archive().resolve("ITERS")));
        assertFalse(Files.exists(result.archive().resolve("output_trips.csv.zst")));
        assertTrue(Files.exists(attempt.resolve("execution.log.gz")));
        assertFalse(Files.exists(attempt.resolve("execution.log")));
        assertTrue(Files.exists(attempt.resolve("retained_outputs.csv")));
        MatsimAdapter.verify(ConfigUtils.loadConfig(result.archive().resolve("output_config.xml").toString()),GENES);
        assertTrue(Double.parseDouble(Files.readString(attempt.resolve("matsim_runtime_seconds.txt")))>0);
        Files.writeString(dir.resolve("verification.txt"),"PASS: one real MATSim worker, 3 persons, iterations 0..400, seed 4711, QSim threads 8, gzip trip archive, effective parameters verified. No production calibration executed.\n");
    }

    @Test @Timeout(value=120,unit=TimeUnit.SECONDS)
    void siouxFallsInputsLoadWithoutSimulation() throws Exception {
        var settings=Settings.load(Path.of("calibration/ga_1.properties"));Path dir=area("sioux-input-load");
        String baseHash=DataFiles.sha256(settings.base());
        var config=MatsimAdapter.prepare(settings.base(),dir.resolve("unused-output"),GENES);
        var scenario=org.matsim.core.scenario.ScenarioUtils.loadScenario(config);
        assertFalse(scenario.getPopulation().getPersons().isEmpty());assertFalse(scenario.getNetwork().getLinks().isEmpty());
        assertFalse(scenario.getTransitSchedule().getTransitLines().isEmpty());
        assertEquals(baseHash,DataFiles.sha256(settings.base()));assertFalse(Files.exists(dir.resolve("unused-output")));
        Files.writeString(dir.resolve("verification.txt"),"Loaded actual Sioux Falls scenario: persons="+scenario.getPopulation().getPersons().size()+", links="+scenario.getNetwork().getLinks().size()+", transitLines="+scenario.getTransitSchedule().getTransitLines().size()+". No controller constructed or simulation executed.\n");
    }

    @Test void workerProtocolAndFailureEvidence() throws Exception {
        Path dir=area("protocol");Files.writeString(dir.resolve("execution_status.txt"),"bogus");
        assertEquals(Calibration.Status.UNCLASSIFIED_FAILURE,Calibration.readAttempt(dir,0,GENES).status());
        Files.writeString(dir.resolve("execution_status.txt"),"SUCCESS");
        assertEquals(Calibration.Status.UNCLASSIFIED_FAILURE,Calibration.readAttempt(dir,1,GENES).status());
        assertEquals(Calibration.Status.INVALID_OUTPUT,Calibration.readAttempt(dir,0,GENES).status());
        Files.writeString(dir.resolve("execution_status.txt"),"PARAMETER_FAILURE\nexplicit evidence");
        assertEquals(Calibration.Status.PARAMETER_FAILURE,Calibration.readAttempt(dir,1,GENES).status());
        assertEquals(Calibration.Status.UNCLASSIFIED_FAILURE,FailureClassifier.classify(new IllegalStateException("unknown")));
        assertEquals(Calibration.Status.EXTERNAL_TECHNICAL_FAILURE,FailureClassifier.classify(new RuntimeException(new AccessDeniedException("file"))));
        assertEquals(Calibration.Status.IMPLEMENTATION_ERROR,FailureClassifier.classify(new RuntimeException(new FailureClassifier.MappingFailure("mismatch"))));
        assertEquals(Calibration.Status.PARAMETER_FAILURE,FailureClassifier.classify(new RuntimeException(new FailureClassifier.ParameterFailure("confirmed"))));
    }

    @Test void invalidObservedDataStopsEntryPointWithZeroBudget() throws Exception {
        Path root=area("invalid-reference");Files.createDirectories(root.resolve("calibration"));
        Path scenario=Files.createDirectories(root.resolve("scenarios/siouxfalls-2014"));
        Files.copy(Path.of("scenarios/siouxfalls-2014/config_default.xml"),scenario.resolve("config_default.xml"));
        Files.copy(Path.of("calibration/ga_1.properties"),root.resolve("calibration/ga_1.properties"));
        Files.createDirectory(root.resolve("ga_results"));
        assertThrows(Exception.class,()->RunGa.run(root.resolve("calibration/ga_1.properties")));
        Path out=root.resolve("ga_results/repetition_01");
        try(var csv=new DataFiles.Csv(out.resolve("run_summary.csv"),',')) {csv.next();var row=csv.next();assertEquals("OBSERVED_DATA_VALIDATION_FAILED",row.get(1));assertEquals("0",row.get(2));assertEquals("0",row.get(3));}
        assertFalse(Files.exists(out.resolve("evaluations")));
        assertThrows(Exception.class,()->RunGa.run(root.resolve("calibration/ga_1.properties")));
    }

    @Test void nineMockRunsArchiveBestAndPostAnalysis() throws Exception {
        Path root=area("nine-mock-runs");var reference=DataFiles.reference(Path.of("observed_data"));
        reference.writeManifest(root.resolve("observed_data_manifest.csv"));
        var original=Settings.load(Path.of("calibration/ga_1.properties"));Set<List<Ga.Genes>> trajectories=new HashSet<>();
        for(int rep=1;rep<=9;rep++) {
            reference.verify(root.resolve("observed_data_manifest.csv"));
            Path out=Files.createDirectory(root.resolve("repetition_%02d".formatted(rep)));
            Calibration run=new Calibration(out,reference.target(),100+rep,(id,g,genes,attempt,path)-> {
                Path archive=Files.createDirectory(path.resolve("output"));
                var shares=id==2?reference.target():new Ga.Shares(0.4,0.4,0.2);
                Files.writeString(archive.resolve("modestats.csv"),"iteration;car;pt;walk\n400;"+shares.car()+";"+shares.pt()+";"+shares.walk()+"\n");
                Files.writeString(archive.resolve("output_trips.csv"),"person;trip_number;trav_time;traveled_distance;main_mode\n1;1;00:00:10;100;car\n");
                new ConfigWriter(MatsimAdapter.prepare(original.base(),archive,genes)).write(archive.resolve("output_config.xml").toString());
                return new Calibration.Result(Calibration.Status.SUCCESS,shares,archive,"","");
            });
            assertTrue(run.run());assertEquals(40,run.history().size());assertEquals(2,run.best().id());
            trajectories.add(run.history().stream().map(Ga.Individual::genes).toList());
            PostAnalysis.run(out,reference,true);
            assertTrue(Files.readString(out.resolve("post_analysis/analysis_summary.csv")).contains("REQUIRED_ARCHIVES_COMPLETE"));
            try(var csv=new DataFiles.Csv(out.resolve("post_analysis/mode_share_comparison.csv"),',')){csv.next();assertEquals("2",csv.next().getFirst());}
            // Verify CSV schema consistency for every generated history/report file.
            try(var paths=Files.list(out)) {for(Path path:paths.filter(p->p.toString().endsWith(".csv")).toList())try(var csv=new DataFiles.Csv(path,',')){int width=csv.next().size();List<String> row;while((row=csv.next())!=null)assertEquals(width,row.size(),path.toString());}}
        }
        assertEquals(9,trajectories.size());
        DataFiles.reference(Path.of("observed_data")).verify(root.resolve("observed_data_manifest.csv"));
    }
}
