package org.matsim.calibration.pso;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ObservedDataTest {
    @TempDir Path temp;
    Path fixture() throws Exception {
        Path dir = Files.createDirectory(temp.resolve("observed_data"));
        Files.writeString(dir.resolve("modestats.csv"), "iteration;car;pt\n400;0.6;0.4\n");
        Files.writeString(dir.resolve("output_trips.csv"), "main_mode;trav_time;traveled_distance\ncar;00:15:00;1200\n");
        Files.writeString(dir.resolve("output_config.xml"), "<config><module name=\"scoring\"/></config>");
        return dir;
    }
    @Test void validatesAndFingerprintsWithoutWritingObservedFiles() throws Exception {
        Path dir = fixture();
        var data = new ObservedData(dir);
        assertEquals(Map.of("car", .6, "pt", .4), data.shares);
        data.writeManifest(temp.resolve("manifest")); data.verifyUnchanged();
        Path repetition = Files.createDirectories(temp.resolve("results/repetition_1"));
        data.writeManifest(repetition.resolve("observed_manifest.sha256"));
        data.verifyExistingRepetitions(temp.resolve("results"));
        try (var files = Files.list(dir)) { assertEquals(3, files.count()); }
        Files.writeString(dir.resolve("output_trips.csv"), "changed");
        assertThrows(Exception.class, data::verifyUnchanged);
        Files.writeString(repetition.resolve("observed_manifest.sha256"), "directory\nwrong hash\n");
        assertThrows(Exception.class, () -> data.verifyExistingRepetitions(temp.resolve("results")));
    }
    @Test void rejectsMissingAndMalformedRequiredFilesBeforeAnySimulation() throws Exception {
        Path dir = fixture();
        Files.delete(dir.resolve("output_trips.csv"));
        assertThrows(Exception.class, () -> new ObservedData(dir));
        Files.writeString(dir.resolve("output_trips.csv"), "main_mode;trav_time;traveled_distance\ncar;12;42\n");
        Files.writeString(dir.resolve("modestats.csv"), "iteration;car;pt\n399;0.6;0.4\n");
        assertThrows(Exception.class, () -> new ObservedData(dir));
        Files.writeString(dir.resolve("modestats.csv"), "iteration;car;pt\n400;60;40\n");
        assertThrows(Exception.class, () -> new ObservedData(dir));
        Path config = temp.resolve("experiment.properties");
        Files.writeString(config, "baseConfig=" + Path.of("scenarios/siouxfalls-2014/config_default.xml").toAbsolutePath().toString().replace('\\', '/')
                + "\nobservedDirectory=observed_data\noutputRoot=results\nrepetitions=1,2,3,4,5,6,7,8,9\n");
        assertThrows(Exception.class, () -> RunPsoCalibration.main(new String[]{config.toString()}));
        assertFalse(Files.exists(temp.resolve("results")));
    }
    @Test void rejectsInvalidTripConfigAndOptionalStructures() throws Exception {
        Path dir = fixture();
        Files.writeString(dir.resolve("scorestats.csv"), "wrong;header\n1;2\n");
        assertThrows(Exception.class, () -> new ObservedData(dir));
        Files.delete(dir.resolve("scorestats.csv"));
        Files.writeString(dir.resolve("output_config.xml"), "<other/>");
        assertThrows(Exception.class, () -> new ObservedData(dir));
        Files.writeString(dir.resolve("output_config.xml"), "<config><module name=\"scoring\"/></config>");
        Files.writeString(dir.resolve("output_trips.csv"), "mode,time,distance\ncar,1,2\n");
        assertThrows(Exception.class, () -> new ObservedData(dir));
    }
    @Test void recordsBestTripLocationWithoutRerunningOrChangingIt() throws Exception {
        Path dir = temp.resolve("repetition_1");
        Path output = Pso.simulationDirectory(dir, 3).resolve("output"); Files.createDirectories(output);
        Path trips = output.resolve("output_trips.csv.gz"); Files.writeString(trips, "retained test bytes");
        var best = new Pso.Best(new double[6], 0, 3, 3, Map.of("car", 1.), true);
        var result = new Pso.Result(List.of(), best, best, 0, 0, 0, 0);
        RunPsoCalibration.writeBestTripLocation(dir, result);
        assertEquals("retained test bytes", Files.readString(trips));
        String manifest = Files.readString(dir.resolve("best_simulation_outputs.txt"));
        assertTrue(manifest.contains("simulation_003")); assertTrue(manifest.contains("status=AVAILABLE"));
    }
}
