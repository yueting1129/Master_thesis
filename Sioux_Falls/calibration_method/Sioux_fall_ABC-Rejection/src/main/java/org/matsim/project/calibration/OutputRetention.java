package org.matsim.project.calibration;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.apache.commons.csv.*;

/** Validate all required outputs before removing any raw simulation files. */
final class OutputRetention {
    static final double[] EDGES={0,1000,2000,5000,10000,20000,Double.POSITIVE_INFINITY};
    static Path distance(Path trips,char delimiter,Path output) throws IOException {
        long[][] counts=new long[6][3]; long total=0;
        try(var input=OutputReader.reader(trips); var csv=CSVFormat.DEFAULT.builder().setDelimiter(delimiter).setHeader().setSkipHeaderRecord(true).build().parse(input)) {
            if(!csv.getHeaderNames().containsAll(List.of("main_mode","traveled_distance","trav_time"))) throw new IOException("Missing trip columns");
            for(var r:csv) {
                if(!r.isConsistent()) throw new IOException("Malformed trip row");
                int mode=List.of("car","pt","walk").indexOf(r.get("main_mode"));
                double d;
                try { d=Double.parseDouble(r.get("traveled_distance")); } catch(NumberFormatException e) { throw new IOException("Invalid trip distance",e); }
                if(mode<0 || !Double.isFinite(d) || d<0) throw new IOException("Unsupported mode or invalid distance at trip "+r.getRecordNumber());
                int bin=0; while(d>=EDGES[bin+1]) bin++;
                counts[bin][mode]++; total++;
            }
        }
        if(total==0) throw new IOException("Empty trips");
        Path temp=output.resolveSibling(output.getFileName()+".tmp");
        try(var w=Files.newBufferedWriter(temp)) {
            w.write("distance_lower_m,distance_upper_m,car_count,pt_count,walk_count,total_trips,car_share,pt_share,walk_share\n");
            for(int b=0;b<6;b++) {
                long n=Arrays.stream(counts[b]).sum();
                w.write(EDGES[b]+","+(b==5 ? "Infinity" : Double.toString(EDGES[b+1]))+","+counts[b][0]+","+counts[b][1]+","+counts[b][2]+","+n);
                for(long count:counts[b]) w.write(","+(n==0 ? "" : Double.toString((double)count/n)));
                w.write("\n");
            }
        }
        Files.move(temp,output,StandardCopyOption.REPLACE_EXISTING);
        return output;
    }
    static void score(Path file,char delimiter,int lastIteration) throws IOException {
        try(var input=OutputReader.reader(file); var csv=CSVFormat.DEFAULT.builder().setDelimiter(delimiter).setHeader().setSkipHeaderRecord(true).build().parse(input)) {
            if(!csv.getHeaderNames().contains("iteration") || csv.getHeaderNames().size()<2) throw new IOException("Invalid scorestats header");
            int previous=-1;
            for(var r:csv) {
                if(!r.isConsistent()) throw new IOException("Malformed scorestats");
                int iteration=Integer.parseInt(r.get("iteration"));
                if(iteration<=previous) throw new IOException("Unordered scorestats");
                // MATSim may emit NaN for a category without plans; selected/overall scores must still be available.
                boolean finite=false;
                for(String h:csv.getHeaderNames()) if(!h.equals("iteration")) finite|=Double.isFinite(Double.parseDouble(r.get(h)));
                if(!finite) throw new IOException("No finite score at iteration "+iteration);
                previous=iteration;
            }
            if(previous!=lastIteration) throw new IOException("Missing final score iteration");
        }
    }
    static void finish(Path directory,char delimiter,int lastIteration) throws IOException {
        Path raw=directory.resolve("raw");
        Path modes=OutputReader.find(raw,"modestats.csv"), scores=OutputReader.find(raw,"scorestats.csv"), trips=OutputReader.trips(raw), config=OutputReader.find(raw,"output_config.xml");
        OutputReader.read(modes,delimiter,lastIteration); score(scores,delimiter,lastIteration);
        Path distance=distance(trips,delimiter,raw.resolve("mode_share_by_distance.csv"));
        for(String name:List.of("simulation.log","launch_command.properties","actual_jvm_arguments.properties"))
            if(!Files.isRegularFile(directory.resolve(name)) || Files.size(directory.resolve(name))==0) throw new IOException("Missing audit file: "+name);
        Set<Path> keep=Set.of(modes,scores,trips,config,distance);
        // No symlinks are followed; all deletion targets are checked inside this simulation's raw directory.
        Path root=raw.toAbsolutePath().normalize();
        try(var paths=Files.walk(raw)) {
            for(Path p:paths.sorted(Comparator.reverseOrder()).toList()) {
                if(p.equals(raw) || keep.contains(p)) continue;
                if(!p.toAbsolutePath().normalize().startsWith(root)) throw new IOException("Cleanup outside raw directory");
                Files.delete(p);
            }
        }
        Files.deleteIfExists(directory.resolve("generated_config.xml"));
    }
}
