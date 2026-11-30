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
        "traveldistancestats.csv","scorestats.csv","logfileWarningsErrors.log");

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
        DataFiles.validateTrips(compressed);
        Path log=attempt.resolve("execution.log");
        if(Files.isRegularFile(log)) {
            if(Files.isSymbolicLink(log)||!log.toRealPath().equals(log))throw new IOException("Refusing linked execution log");
            gzipVerified(log,attempt.resolve("execution.log.gz"));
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
        if(Files.exists(log))Files.delete(log); // The verified gzip log replaces its plain original.
        Path manifest=attempt.resolve("retained_outputs.csv");Files.createFile(manifest);
        DataFiles.row(manifest,"relative_path","file_size","sha256");
        long after=0;
        try(var stream=Files.list(output)) {
            for(Path p:stream.sorted().toList()){long bytes=Files.size(p);after+=bytes;DataFiles.row(manifest,"output/"+p.getFileName(),bytes,DataFiles.sha256(p));}
        }
        if(Files.exists(attempt.resolve("execution.log.gz")))DataFiles.row(manifest,"execution.log.gz",Files.size(attempt.resolve("execution.log.gz")),DataFiles.sha256(attempt.resolve("execution.log.gz")));
        var report=new Properties();report.setProperty("status","COMPACTED");report.setProperty("outputBytesBefore",Long.toString(before));report.setProperty("outputBytesAfter",Long.toString(after));
        report.setProperty("deletedFiles",Integer.toString(deleted));report.setProperty("deletedBytes",Long.toString(deletedBytes));report.setProperty("trips","Complete final trip table retained as gzip; no columns or rows removed");
        try(var w=Files.newBufferedWriter(attempt.resolve("retention_report.properties"),StandardOpenOption.CREATE_NEW)){report.store(w,"Post-simulation retention only; fitness and simulation settings unchanged");}
    }
}
