package org.matsim.ga;

import java.nio.file.*;
import java.util.*;
import java.util.zip.GZIPInputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class OutputRetentionTest {
    @TempDir Path temp;
    static final String TRIPS="person;trip_number;trav_time;traveled_distance;euclidean_distance;main_mode;extra\n1;1;00:01:00;100;80;car;retain me\n2;1;00:02:00;200;160;walk;retain also\n";
    Path fixture(Path attempt) throws Exception {
        Path output=Files.createDirectories(attempt.resolve("output"));
        Files.writeString(attempt.resolve("launch_command.properties"),"command=java");Files.writeString(attempt.resolve("actual_jvm_arguments.properties"),"arguments=test");
        Files.writeString(attempt.resolve("generated_config.xml"),"<config/>");Files.writeString(attempt.resolve("execution_status.txt"),"SUCCESS");
        Files.writeString(attempt.resolve("execution.log"),"execution details\n");
        Files.writeString(output.resolve("output_config.xml"),"<config><module name=\"controller\"><param name=\"lastIteration\" value=\"400\"/></module></config>");
        Files.writeString(output.resolve("modestats.csv"),"iteration;car;pt;walk\n0;0.5;0.3;0.2\n400;0.4;0.4;0.2\n");
        Files.writeString(output.resolve("output_trips.csv"),TRIPS);Files.writeString(output.resolve("scorestats.csv"),"iteration;avg\n0;1\n400;2\n");
        Files.writeString(output.resolve("output_plans.xml.zst"),"unneeded plans");
        Files.writeString(output.resolve("output_network.xml.zst"),"duplicate network");
        Files.writeString(Files.createDirectories(output.resolve("ITERS/it.400")).resolve("400.events.xml.zst"),"large intermediate artifact");
        return attempt;
    }
    @Test void keepsFinalAnalysisDataAndRemovesIntermediates() throws Exception {
        Path attempt=fixture(temp.resolve("attempt")),output=attempt.resolve("output");
        String configHash=DataFiles.sha256(output.resolve("output_config.xml")),modeHash=DataFiles.sha256(output.resolve("modestats.csv"));
        OutputRetention.compact(attempt);
        try(var stream=Files.list(output)){assertEquals(Set.of("output_config.xml","modestats.csv","scorestats.csv","output_trips.csv.gz","mode_share_by_distance.csv"),new HashSet<>(stream.map(p->p.getFileName().toString()).toList()));}
        assertEquals(configHash,DataFiles.sha256(output.resolve("output_config.xml")));assertEquals(modeHash,DataFiles.sha256(output.resolve("modestats.csv")));
        try(var in=new GZIPInputStream(Files.newInputStream(output.resolve("output_trips.csv.gz")))){assertEquals(TRIPS,new String(in.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8));}
        try(var in=new GZIPInputStream(Files.newInputStream(attempt.resolve("simulation.log.gz")))){assertEquals("execution details\n",new String(in.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8));}
        assertFalse(Files.exists(attempt.resolve("execution.log")));assertFalse(Files.exists(attempt.resolve("generated_config.xml")));assertTrue(Files.exists(attempt.resolve("retention_report.properties")));
    }
    @Test void missingRequiredOutputPreventsDeletion() throws Exception {
        Path attempt=fixture(temp.resolve("attempt"));Files.delete(attempt.resolve("output/output_trips.csv"));
        assertThrows(Exception.class,()->OutputRetention.compact(attempt));assertTrue(Files.exists(attempt.resolve("output/ITERS/it.400/400.events.xml.zst")));assertTrue(Files.exists(attempt.resolve("execution.log")));
    }
    @Test void failedAttemptAndObservedDirectoryAreNeverPruned() throws Exception {
        Path attempt=fixture(temp.resolve("attempt"));Files.writeString(attempt.resolve("execution_status.txt"),"UNCLASSIFIED_FAILURE");
        assertThrows(Exception.class,()->OutputRetention.compact(attempt));assertTrue(Files.exists(attempt.resolve("output/output_plans.xml.zst")));
        Path observed=fixture(temp.resolve("observed_data/attempt"));assertThrows(Exception.class,()->OutputRetention.compact(observed));assertTrue(Files.exists(observed.resolve("output/output_plans.xml.zst")));
    }
    @Test void binsUseTraveledDistanceAndIncludeLowerBoundary() throws Exception {
        Path trips=temp.resolve("trips.csv"),target=temp.resolve("shares.csv");
        Files.writeString(trips,"traveled_distance,main_mode\n0,car\n999,pt\n1000,walk\n2000,car\n5000,pt\n10000,walk\n20000,car\n");
        OutputRetention.distanceShares(trips,target);
        try(var csv=new DataFiles.Csv(target,',')) {
            assertEquals(9,csv.next().size());var first=csv.next();assertEquals("2",first.get(5));assertEquals("0.5",first.get(6));
            for(String mode:List.of("walk","car","pt","walk","car")){var row=csv.next();assertEquals("1",row.get(5));assertEquals("1.0",row.get(6+List.of("car","pt","walk").indexOf(mode)));}
            assertNull(csv.next());
        }
    }
    @Test void invalidScoresOrDistancesPreventPruning() throws Exception {
        Path a=fixture(temp.resolve("scores"));Files.writeString(a.resolve("output/scorestats.csv"),"iteration;avg\n0;1\n");
        assertThrows(Exception.class,()->OutputRetention.compact(a));assertTrue(Files.exists(a.resolve("output/output_plans.xml.zst")));
        Path b=fixture(temp.resolve("distance"));Files.writeString(b.resolve("output/output_trips.csv"),TRIPS.replace("100;80;car","NaN;80;car"));
        assertThrows(Exception.class,()->OutputRetention.compact(b));assertTrue(Files.exists(b.resolve("generated_config.xml")));assertTrue(Files.exists(b.resolve("output/output_plans.xml.zst")));
    }
    @Test void zstdTripsAreRetainedWithoutConversion() throws Exception {
        Path a=fixture(temp.resolve("zstd")),out=a.resolve("output");
        Files.delete(out.resolve("output_trips.csv"));
        try(var w=org.matsim.core.utils.io.IOUtils.getBufferedWriter(out.resolve("output_trips.csv.zst").toString())){w.write(TRIPS);}
        String hash=DataFiles.sha256(out.resolve("output_trips.csv.zst"));
        OutputRetention.compact(a);
        assertEquals(hash,DataFiles.sha256(out.resolve("output_trips.csv.zst")));assertFalse(Files.exists(out.resolve("output_trips.csv.gz")));
    }
    @Test void outputFrequencyOverridesDoNotChangeScientificSettings() throws Exception {
        var settings=Settings.load(Path.of("calibration/ga_1.properties"));
        var config=MatsimAdapter.prepare(settings.base(),temp.resolve("output"),GaIntegrationTest.GENES);
        MatsimAdapter.verify(config,GaIntegrationTest.GENES);
        assertEquals(0,config.controller().getWriteEventsInterval());assertEquals(0,config.controller().getWritePlansInterval());
        assertEquals(0,config.controller().getWriteSnapshotsInterval());assertEquals(0,config.controller().getCreateGraphsInterval());assertEquals(400,config.controller().getWriteTripsInterval());
    }
}



