package org.matsim.ga;

import java.nio.file.*;
import java.util.*;

/** Deployment-only settings. Does not change GA parameters, seeds or QSim threads. */
public final class ExecutionEnvironment {
    private ExecutionEnvironment() {}
    static List<String> workerJvmArguments(Map<String,String> environment) {
        var args=new ArrayList<String>();args.add("-Djava.awt.headless=true");
        String heap=environment.get("GA_WORKER_XMX");
        if(heap!=null&&!heap.isBlank()) {
            if(!heap.matches("[1-9][0-9]*[mMgG]"))throw new IllegalArgumentException("GA_WORKER_XMX must be a positive heap size such as 4096m or 8g");
            args.add("-Xmx"+heap);
        }
        return List.copyOf(args);
    }
    static void record(Path file) throws Exception {
        workerJvmArguments(System.getenv());
        var p=new Properties();
        for(String key:List.of("java.version","java.vendor","java.home","os.name","os.arch"))p.setProperty(key,System.getProperty(key));
        p.setProperty("availableProcessors",Integer.toString(Runtime.getRuntime().availableProcessors()));
        p.setProperty("jvmMaxHeapBytes",Long.toString(Runtime.getRuntime().maxMemory()));
        p.setProperty("configuredWorkerXmx",System.getenv().getOrDefault("GA_WORKER_XMX","JVM_DEFAULT"));
        p.setProperty("qsimThreads","8");p.setProperty("filesystemUsableBytes",Long.toString(Files.getFileStore(file.getParent()).getUsableSpace()));
        try(var w=Files.newBufferedWriter(file,StandardOpenOption.CREATE_NEW)){p.store(w,"Execution environment; experiment settings are unchanged");}
    }
}
