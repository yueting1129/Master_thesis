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
    private static List<Path> retained(Path source) throws IOException {
        List<Path> files=new ArrayList<>(List.of(OutputReader.find(source,"modestats.csv"),OutputReader.trips(source)));
        try(var paths=Files.list(source)) {
            paths.filter(Files::isRegularFile).filter(p->p.getFileName().toString().matches("(?:.*\\.)?(scorestats\\.csv|stopwatch\\.(?:txt|csv)|(?:modestats|scorestats|stopwatch)\\.png)")).forEach(files::add);
        }
        return files;
    }
    public static void archiveInitial(Path source,Path destination) throws Exception {
        Files.createDirectory(destination);
        Path archive=Files.createDirectory(destination.resolve("archive"));
        for(Path input:retained(source)) copyVerified(input,archive.resolve(input.getFileName()),false);
        Files.writeString(destination.resolve("import_source.txt"),source.toAbsolutePath()+System.lineSeparator(),StandardOpenOption.CREATE_NEW);
    }
    public static void archive(Path simulation,char delimiter,int finalIteration) throws Exception {
        Path raw=simulation.resolve("raw"), archive=simulation.resolve("archive");
        if(Files.isSymbolicLink(raw) || !raw.toRealPath().startsWith(simulation.toRealPath())) throw new IOException("Unsafe output path");
        Path realRaw=raw.toRealPath();
        try(var paths=Files.walk(raw)) { for(Path p:paths.toList()) if(Files.isSymbolicLink(p) || !p.toRealPath().startsWith(realRaw)) throw new IOException("Link or escaping path in output: "+p); }
        // Validate before moving. Renames preserve every byte without compression or duplicate reads.
        OutputReader.read(OutputReader.find(raw,"modestats.csv"),delimiter,finalIteration);
        List<Path> retained=retained(raw);
        Files.createDirectory(archive);
        for(Path source:retained) Files.move(source,archive.resolve(source.getFileName()));
        try(var paths=Files.walk(raw)) { for(Path path:paths.sorted(Comparator.reverseOrder()).toList()) Files.delete(path); }
        Files.deleteIfExists(simulation.resolve("simulation.log"));
    }
}