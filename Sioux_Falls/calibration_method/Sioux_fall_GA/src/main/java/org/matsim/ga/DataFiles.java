package org.matsim.ga;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.zip.GZIPInputStream;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.*;

/** Read-only reference access and full-precision CSV persistence. */
public final class DataFiles {
    private DataFiles() {}
    public static void row(Path file,Object... fields) throws IOException { row(file,Arrays.asList(fields)); }
    public static synchronized void row(Path file,List<?> fields) throws IOException {
        List<String> cells=new ArrayList<>();
        for(Object x:fields) { String s=x==null?"":x.toString(); cells.add("\""+s.replace("\"","\"\"")+"\""); }
        Files.writeString(file,String.join(",",cells)+"\n",StandardCharsets.UTF_8,StandardOpenOption.CREATE,StandardOpenOption.APPEND);
    }
    public static Reader reader(Path file) throws IOException {
        if(file.toString().endsWith(".zst"))return org.matsim.core.utils.io.IOUtils.getBufferedReader(file.toString());
        InputStream in=Files.newInputStream(file);
        try { if(file.toString().endsWith(".gz"))in=new GZIPInputStream(in); return new BufferedReader(new InputStreamReader(in,StandardCharsets.UTF_8)); }
        catch(IOException e) { in.close(); throw e; }
    }
    public static final class Csv implements AutoCloseable {
        private final PushbackReader in; private final char delimiter;
        public Csv(Path file,char delimiter) throws IOException { in=new PushbackReader(reader(file),1); this.delimiter=delimiter; }
        public List<String> next() throws IOException {
            List<String> row=new ArrayList<>(); StringBuilder cell=new StringBuilder(); boolean quoted=false,started=false,closed=false;
            int ch;
            while((ch=in.read())!=-1) {
                char c=(char)ch; if(!started && row.isEmpty() && cell.isEmpty() && c=='\ufeff')continue; started=true;
                if(quoted) { if(c=='"') { int n=in.read(); if(n=='"')cell.append('"'); else { quoted=false;closed=true;if(n!=-1)in.unread(n); } } else cell.append(c); }
                else if(c==delimiter) { row.add(cell.toString());cell.setLength(0);closed=false; }
                else if(c=='\n'||c=='\r') { if(c=='\r'){int n=in.read();if(n!=-1&&n!='\n')in.unread(n);} row.add(cell.toString());return row; }
                else if(c=='"'&&cell.isEmpty()&&!closed)quoted=true;
                else { if(closed||c=='"')throw new IOException("Malformed CSV quoting"); cell.append(c); }
            }
            if(quoted)throw new IOException("Unterminated CSV quote");
            if(!started)return null; row.add(cell.toString());return row;
        }
        public void close() throws IOException { in.close(); }
    }
    static char delimiter(Path file) throws IOException {
        try(BufferedReader r=new BufferedReader(reader(file))) { String h=r.readLine();if(h==null)throw new IOException("Empty file: "+file);return h.contains(";")?';':','; }
    }
    static void header(List<String> h,Set<String> required) throws IOException {
        if(h==null||new HashSet<>(h).size()!=h.size()||!h.containsAll(required))throw new IOException("Missing or duplicate CSV columns: "+h);
    }
    public static Ga.Shares shares(Path file) throws IOException {
        try(Csv csv=new Csv(file,delimiter(file))) {
            var h=csv.next(); header(h,Set.of("iteration","car","pt","walk"));
            if(h.size()!=4)throw new IOException("Unexpected additional mode columns: "+h);
            Ga.Shares result=null; List<String> row;
            while((row=csv.next())!=null) {
                if(row.size()!=h.size())throw new IOException("Ragged modestats row");
                int iteration=Integer.parseInt(row.get(h.indexOf("iteration")));
                // Validate every row's structure, but only iteration 400 supplies the target.
                for(String mode:List.of("car","pt","walk"))Double.parseDouble(row.get(h.indexOf(mode)));
                if(iteration==400) {
                    if(result!=null)throw new IOException("Iteration 400 occurs more than once");
                    result=new Ga.Shares(Double.parseDouble(row.get(h.indexOf("car"))),Double.parseDouble(row.get(h.indexOf("pt"))),Double.parseDouble(row.get(h.indexOf("walk"))));
                }
            }
            if(result==null)throw new IOException("Iteration 400 missing");return result;
        } catch(IllegalArgumentException e) { throw new IOException("Invalid modestats: "+e.getMessage(),e); }
    }
    public static Path trips(Path dir) throws IOException {
        Path plain=dir.resolve("output_trips.csv");if(Files.exists(plain))return plain;
        Path zstd=dir.resolve("output_trips.csv.zst");if(Files.exists(zstd))return zstd;
        Path gzip=dir.resolve("output_trips.csv.gz");if(Files.exists(gzip))return gzip;
        throw new IOException("Missing output_trips.csv or output_trips.csv.gz in "+dir);
    }
    public static void validateTrips(Path file) throws IOException {
        try(Csv csv=new Csv(file,delimiter(file))) {
            var h=csv.next();header(h,Set.of("person","trip_number","trav_time","traveled_distance","main_mode"));
            List<String> row; int count=0;
            while((row=csv.next())!=null) { if(row.size()!=h.size())throw new IOException("Ragged trip row "+(count+2));count++; }
            if(count==0)throw new IOException("Empty trip data");
        }
    }
    public static Document configXml(Path file) throws Exception {
        var factory=DocumentBuilderFactory.newDefaultInstance();
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING,true);
        factory.setFeature("http://xml.org/sax/features/external-general-entities",false);
        factory.setFeature("http://xml.org/sax/features/external-parameter-entities",false);
        factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd",false);
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD,"");factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA,"");
        var doc=factory.newDocumentBuilder().parse(file.toFile());
        if(!doc.getDocumentElement().getTagName().equals("config"))throw new IOException("Expected MATSim config root");
        Set<String> modules=new HashSet<>();
        for(Node n=doc.getDocumentElement().getFirstChild();n!=null;n=n.getNextSibling())if(n instanceof Element e) {
            if(!e.getTagName().equals("module")||e.getAttribute("name").isBlank()||!modules.add(e.getAttribute("name")))throw new IOException("Invalid/duplicate config module");
            validateConfigChildren(e);
        }
        if(modules.isEmpty())throw new IOException("Empty MATSim configuration");return doc;
    }
    private static void validateConfigChildren(Element parent) throws IOException {
        Set<String> params=new HashSet<>();
        for(Node n=parent.getFirstChild();n!=null;n=n.getNextSibling())if(n instanceof Element e) {
            if(e.getTagName().equals("param")) { if(e.getAttribute("name").isBlank()||!e.hasAttribute("value")||!params.add(e.getAttribute("name")))throw new IOException("Invalid config param"); }
            else if(e.getTagName().equals("parameterset")&&!e.getAttribute("type").isBlank())validateConfigChildren(e);
            else throw new IOException("Invalid MATSim config element: "+e.getTagName());
        }
    }
    public static String sha256(Path file) throws Exception {
        MessageDigest digest=MessageDigest.getInstance("SHA-256");
        try(InputStream in=Files.newInputStream(file)) { byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1)digest.update(b,0,n); }
        return HexFormat.of().formatHex(digest.digest());
    }
    public record Reference(Path directory,Path tripFile,Ga.Shares target,List<List<String>> manifest) {
        public Reference { manifest=manifest.stream().map(List::copyOf).toList(); }
        public void writeManifest(Path file) throws IOException {
            Files.createFile(file);
            row(file,"file_name","relative_file_path","file_size","sha256","status","validation_status");for(var entry:manifest)row(file,entry);
        }
        public void verifyCurrentFiles() throws Exception {
            for(var entry:manifest)if(entry.get(4).equals("required")) {
                Path file=directory.resolve(entry.get(0));
                if(Files.size(file)!=Long.parseLong(entry.get(2))||!sha256(file).equals(entry.get(3)))throw new IOException("Observed file changed after validation: "+file);
            }
        }
        public void verify(Path common) throws IOException {
            try(Csv csv=new Csv(common,',')) {
                if(!List.of("file_name","relative_file_path","file_size","sha256","status","validation_status").equals(csv.next()))throw new IOException("Invalid manifest header/order");
                Map<String,List<String>> expected=new HashMap<>();List<String> row;
                while((row=csv.next())!=null) { if(row.size()!=6||expected.put(row.get(0),row)!=null)throw new IOException("Invalid common manifest"); }
                var required=manifest.stream().filter(x->x.get(4).equals("required")).toList();
                if(expected.values().stream().filter(x->x.get(4).equals("required")).count()!=required.size())throw new IOException("Required manifest mismatch");
                for(var entry:required)if(!entry.equals(expected.get(entry.get(0))))throw new IOException("Observed checksum/manifest changed: "+entry.get(0));
            }
        }
    }
    public static Reference reference(Path directory) throws Exception {
        if(!Files.isDirectory(directory))throw new IOException("Missing observed_data directory");
        Path trip=trips(directory); List<List<String>> entries=new ArrayList<>();
        var required=List.of("modestats.csv",trip.getFileName().toString(),"output_config.xml");
        List<String> names=new ArrayList<>(required);names.addAll(List.of("traveldistancestats.csv","scorestats.csv"));
        for(String name:names) {
            Path file=directory.resolve(name);boolean req=required.contains(name);
            if(!Files.isRegularFile(file)||!Files.isReadable(file)) {
                if(req)throw new IOException("Required file missing/unreadable: "+file);
                entries.add(List.of(name,"observed_data/"+name,"","","optional","UNAVAILABLE"));continue;
            }
            entries.add(List.of(name,"observed_data/"+name,Long.toString(Files.size(file)),sha256(file),req?"required":"optional","VALID"));
        }
        var target=shares(directory.resolve("modestats.csv"));
        var expected=List.of(0.39394840090357863,0.39007252407561527,0.2159790750208061);
        for(int j=0;j<3;j++)if(Math.abs(target.values().get(j)-expected.get(j))>1e-10)throw new IOException("Observed share mismatch: "+List.of("car","pt","walk").get(j));
        validateTrips(trip);configXml(directory.resolve("output_config.xml"));
        // Hash again after validation to reject files changed while they were read.
        for(var e:entries)if(e.get(4).equals("required")&&!sha256(directory.resolve(e.get(0))).equals(e.get(3)))throw new IOException("Observed file changed during validation");
        return new Reference(directory.toRealPath(),trip.toRealPath(),target,entries);
    }
}

