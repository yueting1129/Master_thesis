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
        Files.writeString(attempt.resolve("generated_config.xml"),"<config/>");Files.writeString(attempt.resolve("execution_status.txt"),"SUCCESS");
        Files.writeString(attempt.resolve("execution.log"),"execution details\n");
        Files.writeString(output.resolve("output_config.xml"),"<config><module name=\"controller\"><param name=\"lastIteration\" value=\"400\"/></module></config>");
        Files.writeString(output.resolve("modestats.csv"),"iteration;car;pt;walk\n0;0.5;0.3;0.2\n400;0.4;0.4;0.2\n");
        Files.writeString(output.resolve("output_trips.csv"),TRIPS);Files.writeString(output.resolve("scorestats.csv"),"small historical statistics");
        Files.writeString(output.resolve("output_plans.xml.zst"),"unneeded plans");
        Files.writeString(output.resolve("output_network.xml.zst"),"duplicate network");
        Files.writeString(Files.createDirectories(output.resolve("ITERS/it.400")).resolve("400.events.xml.zst"),"large intermediate artifact");
        return attempt;
    }
    @Test void keepsFinalAnalysisDataAndRemovesIntermediates() throws Exception {
        Path attempt=fixture(temp.resolve("attempt")),output=attempt.resolve("output");
        String configHash=DataFiles.sha256(output.resolve("output_config.xml")),modeHash=DataFiles.sha256(output.resolve("modestats.csv"));
        OutputRetention.compact(attempt);
        try(var stream=Files.list(output)){assertEquals(Set.of("output_config.xml","modestats.csv","scorestats.csv","output_trips.csv.gz"),new HashSet<>(stream.map(p->p.getFileName().toString()).toList()));}
        assertEquals(configHash,DataFiles.sha256(output.resolve("output_config.xml")));assertEquals(modeHash,DataFiles.sha256(output.resolve("modestats.csv")));
        try(var in=new GZIPInputStream(Files.newInputStream(output.resolve("output_trips.csv.gz")))){assertEquals(TRIPS,new String(in.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8));}
        try(var in=new GZIPInputStream(Files.newInputStream(attempt.resolve("execution.log.gz")))){assertEquals("execution details\n",new String(in.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8));}
        assertFalse(Files.exists(attempt.resolve("execution.log")));assertTrue(Files.exists(attempt.resolve("generated_config.xml")));assertTrue(Files.exists(attempt.resolve("retention_report.properties")));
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
    @Test void outputFrequencyOverridesDoNotChangeScientificSettings() throws Exception {
        var settings=Settings.load(Path.of("calibration/ga_1.properties"));
        var config=MatsimAdapter.prepare(settings.base(),temp.resolve("output"),GaIntegrationTest.GENES);
        MatsimAdapter.verify(config,GaIntegrationTest.GENES);
        assertEquals(0,config.controller().getWriteEventsInterval());assertEquals(0,config.controller().getWritePlansInterval());
        assertEquals(0,config.controller().getWriteSnapshotsInterval());assertEquals(0,config.controller().getCreateGraphsInterval());assertEquals(400,config.controller().getWriteTripsInterval());
    }
}
