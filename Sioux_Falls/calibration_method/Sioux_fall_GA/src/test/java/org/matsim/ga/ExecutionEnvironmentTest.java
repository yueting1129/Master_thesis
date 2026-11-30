package org.matsim.ga;

import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class ExecutionEnvironmentTest {
    @TempDir Path temp;
    @Test void heapSettingIsSeparateFromExperiment() {
        assertEquals(List.of("-Djava.awt.headless=true"),ExecutionEnvironment.workerJvmArguments(Map.of()));
        assertEquals(List.of("-Djava.awt.headless=true","-Xmx8g"),ExecutionEnvironment.workerJvmArguments(Map.of("GA_WORKER_XMX","8g")));
        for(String invalid:List.of("0g","-1g","8GB","8g -Dfoo=bar","8g\n-cp","1.5g"))assertThrows(IllegalArgumentException.class,()->ExecutionEnvironment.workerJvmArguments(Map.of("GA_WORKER_XMX",invalid)));
        assertEquals("8",Settings.fixed().get("qsimThreads"));assertEquals("40",Settings.fixed().get("budget"));
    }
    @Test void recordsEnvironmentWithoutOverwriting() throws Exception {
        Path file=temp.resolve("runtime_environment.properties");ExecutionEnvironment.record(file);
        var p=new Properties();try(var r=Files.newBufferedReader(file)){p.load(r);}
        assertEquals("8",p.getProperty("qsimThreads"));assertTrue(Long.parseLong(p.getProperty("jvmMaxHeapBytes"))>0);
        assertThrows(FileAlreadyExistsException.class,()->ExecutionEnvironment.record(file));
    }
}
