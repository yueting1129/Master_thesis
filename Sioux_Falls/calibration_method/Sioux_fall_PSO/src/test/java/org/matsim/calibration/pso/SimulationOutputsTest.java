package org.matsim.calibration.pso;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import static org.junit.jupiter.api.Assertions.*;

class SimulationOutputsTest {
    @TempDir Path temp;
    Path fixture() throws Exception {
        Path output = Files.createDirectory(temp.resolve("output"));
        Files.writeString(output.resolve("modestats.csv"), "iteration;car;pt;walk\n400;0.5;0.25;0.25\n");
        Files.writeString(output.resolve("scorestats.csv"), "iteration;avg\n400;1\n");
        Files.writeString(output.resolve("output_config.xml"), "<config><module name=\"global\"/></config>");
        Files.writeString(output.resolve("output_trips.csv"), "main_mode;traveled_distance\ncar;0\npt;999\nwalk;1000\ncar;2000\npt;5000\nwalk;10000\ncar;20000\nbike;5\n");
        for (String name : java.util.List.of("simulation.log", "launch_command.properties", "actual_jvm_arguments.properties", "actual_config.xml")) Files.writeString(temp.resolve(name), "keep");
        Files.createDirectories(output.resolve("ITERS/it.0"));
        Files.writeString(output.resolve("ITERS/it.0/events.xml"), "delete");
        Files.writeString(output.resolve("plot.png"), "delete");
        return output;
    }
    @Test void retainsOnlyRequiredOutputsAndNeverTouchesParent() throws Exception {
        Path output = fixture();
        SimulationOutputs.finish(temp);
        assertFalse(Files.exists(output.resolve("ITERS")));
        assertFalse(Files.exists(output.resolve("plot.png")));
        assertEquals("keep", Files.readString(temp.resolve("actual_config.xml")));
        var rows = Files.readAllLines(output.resolve("mode_share_by_distance.csv"));
        assertEquals(7, rows.size());
        assertEquals("0,1000,1,1,0,2,0.5,0.5,0.0", rows.get(1));
        assertEquals("1000,2000,0,0,1,1,0.0,0.0,1.0", rows.get(2));
        assertEquals("20000,Infinity,1,0,0,1,1.0,0.0,0.0", rows.get(6));
        try (var paths = Files.list(output)) { assertEquals(5, paths.count()); }
    }
    @Test void incompleteResultsPreserveEverything() throws Exception {
        Path output = fixture();
        Files.writeString(output.resolve("scorestats.csv"), "iteration;avg\n399;1\n");
        assertThrows(Exception.class, () -> SimulationOutputs.finish(temp));
        assertTrue(Files.exists(output.resolve("plot.png")));
        assertTrue(Files.exists(output.resolve("ITERS/it.0/events.xml")));
    }
    @Test void corruptTripsPreventCleanup() throws Exception {
        Path output = fixture();
        Files.writeString(output.resolve("output_trips.csv"), "main_mode;traveled_distance\ncar;NaN\n");
        assertThrows(Exception.class, () -> SimulationOutputs.finish(temp));
        assertTrue(Files.exists(output.resolve("plot.png")));
    }
}
