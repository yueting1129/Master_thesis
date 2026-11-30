package org.matsim.project.calibration;

import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.zip.GZIPOutputStream;

public final class OutputManager {
    private OutputManager() { }
    static void copyVerified(Path source,Path target,boolean compress) throws Exception {
        try(InputStream in=sourceStream(source,compress); OutputStream out=compress ? new GZIPOutputStream(Files.newOutputStream(target,StandardOpenOption.CREATE_NEW)) : Files.newOutputStream(target,StandardOpenOption.CREATE_NEW)) { in.transferTo(out); }
        MessageDigest a=MessageDigest.getInstance("SHA-256"),b=MessageDigest.getInstance("SHA-256");
        try(InputStream in=sourceStream(source,compress); InputStream check=compress ? new java.util.zip.GZIPInputStream(Files.newInputStream(target)) : Files.newInputStream(target)) {
            digest(in,a); digest(check,b);
        }
        if(!Arrays.equals(a.digest(),b.digest())) throw new IOException("Archive verification failed: "+source);
    }
    private static InputStream sourceStream(Path source,boolean decompressZstd) throws IOException {
        InputStream input=Files.newInputStream(source);
        try { return decompressZstd && source.toString().endsWith(".zst") ? new com.github.luben.zstd.ZstdInputStream(input) : input; }
        catch(IOException e) { input.close(); throw e; }
    }
    private static void digest(InputStream in,MessageDigest md) throws IOException { byte[] buffer=new byte[65536]; int n; while((n=in.read(buffer))!=-1) md.update(buffer,0,n); }
    public static void archiveInitial(Path source,Path destination) throws Exception {
        Files.createDirectory(destination);
        Path archive=Files.createDirectory(destination.resolve("archive"));
        for(Path input:List.of(OutputReader.find(source,"modestats.csv"),OutputReader.find(source,"output_config.xml"),OutputReader.trips(source))) {
            String name=input.getFileName().toString();
            boolean compress=name.endsWith("trips.csv") || name.endsWith("trips.csv.zst");
            if(name.endsWith(".zst")) name=name.substring(0,name.length()-4);
            copyVerified(input,archive.resolve(name+(compress?".gz":"")),compress);
        }
        Files.writeString(destination.resolve("import_source.txt"),source.toAbsolutePath()+System.lineSeparator(),StandardOpenOption.CREATE_NEW);
        // This path intentionally has no cleanup: the source belongs to the user.
    }
    public static void archive(Path simulation,char delimiter,int finalIteration) throws Exception {
        Path raw=simulation.resolve("raw"), archive=simulation.resolve("archive");
        if(Files.isSymbolicLink(raw) || !raw.toRealPath().startsWith(simulation.toRealPath())) throw new IOException("Unsafe output path");
        // Reject all links before copying or deleting; never traverse shared resources.
        Path realRaw=raw.toRealPath();
        try(var paths=Files.walk(raw)) { for(Path p:paths.toList()) if(Files.isSymbolicLink(p) || !p.toRealPath().startsWith(realRaw)) throw new IOException("Link or escaping path in output: "+p); }
        List<Path> retained=new ArrayList<>(List.of(OutputReader.find(raw,"modestats.csv"),OutputReader.trips(raw),OutputReader.find(raw,"output_config.xml")));
        try(var paths=Files.list(raw)) {
            paths.filter(Files::isRegularFile).filter(p->p.getFileName().toString().matches("(?:.*\\.)?(scorestats\\.csv|traveldistancestats\\.csv|stopwatch\\.(?:txt|csv)|.*\\.log|.*log.*\\.txt(?:\\.gz)?)")).forEach(retained::add);
        }
        Files.createDirectory(archive);
        for(Path source:retained) {
            String name=source.getFileName().toString(); boolean compress=!name.endsWith(".gz") && !name.endsWith("modestats.csv") && !name.endsWith("config.xml");
            if(name.endsWith(".zst")) name=name.substring(0,name.length()-4);
            copyVerified(source,archive.resolve(name+(compress?".gz":"")),compress);
        }
        copyVerified(simulation.resolve("simulation.log"),archive.resolve("simulation.log.gz"),true);
        OutputReader.read(OutputReader.find(archive,"modestats.csv"),delimiter,finalIteration);
        OutputReader.validateTrips(OutputReader.trips(archive),delimiter);
        // Only this newly created simulation's raw tree is eligible for deletion.
        try(var paths=Files.walk(raw)) { for(Path path:paths.sorted(Comparator.reverseOrder()).toList()) Files.delete(path); }
        Files.delete(simulation.resolve("simulation.log"));
    }
}
