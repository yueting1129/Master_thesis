package org.matsim.ga;

import java.io.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.*;

/** Post-exit compaction of one verified simulation attempt, never of reference/scenario inputs. */
public final class OutputRetention {
    private OutputRetention() {}
    static final Set<String> KEEP=Set.of("modestats.csv","output_config.xml","output_trips.csv.gz",
        "mode_share_by_distance.csv","scorestats.csv","output_trips.csv.zst");

    /** Bins are left-inclusive. Empty bins have undefined (blank) shares. */
    public static void distanceShares(Path trips,Path target) throws IOException {
        long[][] counts=new long[6][3];double[] edges={0,1000,2000,5000,10000,20000,Double.POSITIVE_INFINITY};
        try(var csv=new DataFiles.Csv(trips,DataFiles.delimiter(trips))) {
            var h=csv.next();DataFiles.header(h,Set.of("traveled_distance","main_mode"));List<String> r;
            while((r=csv.next())!=null) {
                if(r.size()!=h.size())throw new IOException("Ragged trips");
                double d;try {d=Double.parseDouble(r.get(h.indexOf("traveled_distance")));}catch(NumberFormatException e){throw new IOException(e);}
                int m=List.of("car","pt","walk").indexOf(r.get(h.indexOf("main_mode")));
                if(!Double.isFinite(d)||d<0||m<0)throw new IOException("Invalid distance or unsupported main_mode");
                int b=0;while(d>=edges[b+1])b++;counts[b][m]++;
            }
        }
        Path tmp=target.resolveSibling(target.getFileName()+".tmp");
        Files.writeString(tmp,"distance_lower_m,distance_upper_m,car_count,pt_count,walk_count,total_trips,car_share,pt_share,walk_share\n");
        for(int b=0;b<6;b++){long[] c=counts[b];long n=c[0]+c[1]+c[2];DataFiles.row(tmp,(long)edges[b],b==5?"Infinity":Long.toString((long)edges[b+1]),c[0],c[1],c[2],n,n==0?"":Double.toString((double)c[0]/n),n==0?"":Double.toString((double)c[1]/n),n==0?"":Double.toString((double)c[2]/n));}
        Files.move(tmp,target,StandardCopyOption.REPLACE_EXISTING);
    }
    private static void validateScores(Path file) throws IOException {
        try(var csv=new DataFiles.Csv(file,DataFiles.delimiter(file))) {
            var h=csv.next();DataFiles.header(h,Set.of("iteration"));boolean complete=false;List<String> r;
            if(h.size()<2)throw new IOException("Missing score columns");
            while((r=csv.next())!=null){
                if(r.size()!=h.size())throw new IOException("Ragged scores");
                for(String value:r)try {if(!Double.isFinite(Double.parseDouble(value)))throw new NumberFormatException();}catch(NumberFormatException e){throw new IOException("Invalid scores",e);}
                if(r.get(h.indexOf("iteration")).equals("400"))complete=true;
            }
            if(!complete)throw new IOException("Missing final scores");
        }
    }
    private static String streamHash(InputStream stream) throws Exception {
        try(stream) {var digest=MessageDigest.getInstance("SHA-256");byte[] buffer=new byte[65536];int n;
            while((n=stream.read(buffer))!=-1)digest.update(buffer,0,n);
            return HexFormat.of().formatHex(digest.digest());}
    }
    private static void gzipVerified(Path source,Path target) throws Exception {
        Path temporary=target.resolveSibling(target.getFileName()+".retention-tmp");
        // Exclusive creation prevents overwriting an interrupted conversion.
        try(var input=Files.newInputStream(source);var output=new GZIPOutputStream(Files.newOutputStream(temporary,StandardOpenOption.CREATE_NEW))) {input.transferTo(output);}
        if(!streamHash(Files.newInputStream(source)).equals(streamHash(new GZIPInputStream(Files.newInputStream(temporary)))))throw new IOException("Gzip content verification failed: "+source);
        Files.move(temporary,target,StandardCopyOption.REPLACE_EXISTING);
    }
    private static List<Path> checkedTree(Path root) throws Exception {
        List<Path> paths;
        try(var stream=Files.walk(root)){paths=stream.toList();}
        // Validate the entire deletion plan before deleting anything. Reject links/junctions.
        for(Path path:paths)if(Files.isSymbolicLink(path)||!path.toRealPath().equals(path.toAbsolutePath().normalize())||!path.toRealPath().startsWith(root))
            throw new IOException("Refusing linked or escaped output path: "+path);
        return paths;
    }
    static void compact(Path attemptPath) throws Exception {
        Path attempt=attemptPath.toRealPath();
        for(Path component:attempt)if(component.toString().equalsIgnoreCase("observed_data"))throw new IOException("Refusing observed reference directory");
        Path output=attempt.resolve("output");
        if(!output.toRealPath().equals(output))throw new IOException("Refusing redirected output directory");
        var originalTree=checkedTree(output);
        if(Files.exists(attempt.resolve("retained_outputs.csv"))||Files.exists(attempt.resolve("retention_report.properties")))throw new IOException("Attempt already compacted; refusing to replace retention records");
        if(!Files.isRegularFile(attempt.resolve("generated_config.xml")))throw new IOException("Missing generated configuration; retention skipped");
        if(!Files.readString(attempt.resolve("execution_status.txt")).strip().equals("SUCCESS"))throw new IOException("Only successful worker attempts may be compacted");
        DataFiles.configXml(output.resolve("output_config.xml"));DataFiles.shares(output.resolve("modestats.csv"));
        Path trips=DataFiles.trips(output);DataFiles.validateTrips(trips);
        long before=0;for(Path p:originalTree)if(Files.isRegularFile(p))before+=Files.size(p);
        // Preserve every byte/column/row of the final trip table, not an aggregate.
        Path compressed=output.resolve("output_trips.csv.gz");
        if(trips.getFileName().toString().equals("output_trips.csv"))gzipVerified(trips,compressed);
        DataFiles.validateTrips(trips.getFileName().toString().equals("output_trips.csv")?compressed:trips);
        validateScores(output.resolve("scorestats.csv"));
        distanceShares(trips,output.resolve("mode_share_by_distance.csv"));
        for(String name:List.of("launch_command.properties","actual_jvm_arguments.properties"))
            if(!Files.isRegularFile(attempt.resolve(name))||Files.size(attempt.resolve(name))==0)throw new IOException("Missing launch record: "+name);
        Path log=attempt.resolve("simulation.log");
        if(!Files.isRegularFile(log))log=attempt.resolve("execution.log");
        if(!Files.isRegularFile(log))throw new IOException("Missing simulation log");
        if(Files.isRegularFile(log)) {
            if(Files.isSymbolicLink(log)||!log.toRealPath().equals(log))throw new IOException("Refusing linked execution log");
            gzipVerified(log,attempt.resolve("simulation.log.gz"));
        }
        // All required data and compressed copies are verified before pruning intermediate output.
        var paths=new ArrayList<>(checkedTree(output));paths.sort(Comparator.reverseOrder());
        int deleted=0;long deletedBytes=0;
        for(Path p:paths) {
            if(p.equals(output))continue;
            if(p.getParent().equals(output)&&KEEP.contains(p.getFileName().toString()))continue;
            if(Files.isRegularFile(p)){deleted++;deletedBytes+=Files.size(p);}
            Files.delete(p);
        }
        Files.delete(attempt.resolve("generated_config.xml")); if(Files.exists(log))Files.delete(log); // The verified gzip log replaces its plain original.
        Path manifest=attempt.resolve("retained_outputs.csv");Files.createFile(manifest);
        DataFiles.row(manifest,"relative_path","file_size","sha256");
        long after=0;
        try(var stream=Files.list(output)) {
            for(Path p:stream.sorted().toList()){long bytes=Files.size(p);after+=bytes;DataFiles.row(manifest,"output/"+p.getFileName(),bytes,DataFiles.sha256(p));}
        }
        if(Files.exists(attempt.resolve("simulation.log.gz")))DataFiles.row(manifest,"simulation.log.gz",Files.size(attempt.resolve("simulation.log.gz")),DataFiles.sha256(attempt.resolve("simulation.log.gz")));
        for(String name:List.of("launch_command.properties","actual_jvm_arguments.properties")){Path record=attempt.resolve(name);DataFiles.row(manifest,name,Files.size(record),DataFiles.sha256(record));}
        var report=new Properties();report.setProperty("status","COMPACTED");report.setProperty("outputBytesBefore",Long.toString(before));report.setProperty("outputBytesAfter",Long.toString(after));
        report.setProperty("deletedFiles",Integer.toString(deleted));report.setProperty("deletedBytes",Long.toString(deletedBytes));report.setProperty("trips","Complete final trip table retained in its compressed format; no columns or rows removed");
        try(var w=Files.newBufferedWriter(attempt.resolve("retention_report.properties"),StandardOpenOption.CREATE_NEW)){report.store(w,"Post-simulation retention only; fitness and simulation settings unchanged");}
    }
}




