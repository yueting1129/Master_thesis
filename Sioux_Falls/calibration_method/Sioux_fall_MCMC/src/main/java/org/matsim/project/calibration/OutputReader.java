package org.matsim.project.calibration;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.GZIPInputStream;
import org.apache.commons.csv.*;

public final class OutputReader {
    public static Path find(Path directory, String suffix) throws IOException {
        try(var stream=Files.list(directory)) {
            var matches=stream.filter(p->Files.isRegularFile(p) && (p.getFileName().toString().equals(suffix) || p.getFileName().toString().endsWith("."+suffix))).toList();
            if(matches.size()!=1) throw new IOException("Expected exactly one "+suffix+" in "+directory+", found "+matches);
            return matches.getFirst();
        }
    }
    static BufferedReader reader(Path path) throws IOException {
        InputStream input=Files.newInputStream(path);
        try { return new BufferedReader(new InputStreamReader(path.toString().endsWith(".gz") ? new GZIPInputStream(input) : path.toString().endsWith(".zst") ? new com.github.luben.zstd.ZstdInputStream(input) : input, java.nio.charset.StandardCharsets.UTF_8)); }
        catch(IOException e) { input.close(); throw e; }
    }
    public static CalibrationMetrics.Shares read(Path path, char delimiter, int lastIteration) throws IOException {
        try(var input=reader(path); var csv=CSVFormat.DEFAULT.builder().setDelimiter(delimiter).setHeader().setSkipHeaderRecord(true).build().parse(input)) {
            var header=csv.getHeaderNames();
            if(header.size()!=4 || !new HashSet<>(header).equals(Set.of("iteration","car","pt","walk")))
                throw new IOException("Unexpected mode columns (additional modes must be investigated): "+header);
            CSVRecord last=null; int previous=-1;
            for(var row:csv) {
                int iteration=Integer.parseInt(row.get("iteration"));
                if(!row.isConsistent() || iteration<=previous) throw new IOException("Malformed or unordered modestats");
                previous=iteration; last=row;
            }
            if(last==null || previous!=lastIteration) throw new IOException("Missing final iteration "+lastIteration+"; found "+previous);
            return new CalibrationMetrics.Shares(Double.parseDouble(last.get("car")),Double.parseDouble(last.get("pt")),Double.parseDouble(last.get("walk")));
        }
    }
    public static Path trips(Path directory) throws IOException {
        try(var files=Files.list(directory)) {
            var matches=files.filter(Files::isRegularFile).filter(p->p.getFileName().toString().matches("(?:.*\\.)?output_trips\\.csv(?:\\.gz|\\.zst)?")).toList();
            if(matches.size()!=1) throw new IOException("Expected exactly one trip output across all compression formats: "+matches);
            return matches.getFirst();
        }
    }
    public static void validateTrips(Path path, char delimiter) throws IOException {
        summarizeTrips(path,delimiter,null);
    }
    /** Distance in metres; proportions are within each distance bin, across all modes. */
    public static void summarizeTrips(Path path,char delimiter,Path output) throws IOException {
        double[] edges={0,1000,2000,5000,10000,20000,Double.POSITIVE_INFINITY};
        Map<String,long[]> counts=new TreeMap<>();
        try(var input=reader(path); var csv=CSVFormat.DEFAULT.builder().setDelimiter(delimiter).setHeader().setSkipHeaderRecord(true).build().parse(input)) {
            if(!csv.getHeaderNames().containsAll(List.of("main_mode","traveled_distance","trav_time"))) throw new IOException("Missing required trip columns: "+csv.getHeaderNames());
            // Read through EOF: detects truncated GZIP data and malformed records before cleanup.
            long count=0;
            for(var row:csv) {
                if(!row.isConsistent()) throw new IOException("Malformed trip row "+row.getRecordNumber());
                if(output!=null) {
                    double distance=Double.parseDouble(row.get("traveled_distance"));
                    if(!Double.isFinite(distance) || distance<0) throw new IOException("Invalid trip distance at row "+row.getRecordNumber());
                    int bin=0; while(distance>=edges[bin+1]) bin++;
                    counts.computeIfAbsent(row.get("main_mode"),k->new long[edges.length-1])[bin]++;
                }
                count++;
            }
            if(count==0) throw new IOException("Trip output contains no trips: "+path);
        }
        if(output!=null) try(var writer=Files.newBufferedWriter(output)) {
            ResultManager.row(writer,List.of("lowerMetresInclusive","upperMetresExclusive","mode","trips","binTrips","share"));
            for(int bin=0;bin<edges.length-1;bin++) {
                long total=0; for(long[] values:counts.values()) total+=values[bin];
                for(var entry:counts.entrySet()) ResultManager.row(writer,List.of(edges[bin],edges[bin+1],entry.getKey(),entry.getValue()[bin],total,total==0 ? "" : (double)entry.getValue()[bin]/total));
            }
        }
    }
}
