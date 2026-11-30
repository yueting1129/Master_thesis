package org.matsim.surrogate;

import java.io.*;
import java.math.BigDecimal;
import java.nio.file.*;
import java.security.*;
import java.util.*;

final class Data {
    static final String[] FEATURES={"waitingPt","constant.car","marginalUtilityOfTraveling_util_hr.car","marginalUtilityOfTraveling_util_hr.pt","constant.pt","marginalUtilityOfTraveling_util_hr.walk"};
    static final String[] MODES={"car","pt","walk"};
    static final String[] METHODS={"MCMC","Rejection","PSO","GA"};
    static final String[] FILES={"MCMC.csv","Rejction_result.csv","PSO_result.csv","GA_result.csv"};
    static final double SUM_TOL=2e-8, OUTPUT_TOL=2e-9;
    record Sample(String method,int repetition,String simulation,String source,double[] x,double[] y,double recordedKl,String key,List<String> provenance) {
        String id(){return method+":"+repetition+":"+simulation;}
    }
    record Audit(List<Sample> unique,int conflicts) {}
    static Audit audit(Path input,Path out) throws Exception {
        if(out!=null)Files.createDirectories(out);
        List<List<?>> excluded=new ArrayList<>(),duplicates=new ArrayList<>(),summary=new ArrayList<>(),hashes=new ArrayList<>();
        excluded.add(List.of("method","repetition","simulation","reason"));
        duplicates.add(List.of("retained_id","duplicate_id","outputs_conflict","max_output_difference","retained_outputs","duplicate_outputs"));
        summary.add(List.of("method","repetition","expected","valid","excluded","duplicates","retained_unique","conflicting_duplicates"));
        hashes.add(List.of("source","sha256"));
        Map<String,Sample> unique=new LinkedHashMap<>(); int conflicts=0;
        for(int m=0;m<METHODS.length;m++) {
            Path file=input.resolve(FILES[m]);
            hashes.add(List.of(file.toString(),HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file)))));
            var rows=Csv.read(file); var header=rows.get(0); List<Integer> columns=new ArrayList<>();
            for(int c=0;c<header.length;c++)if(header[c].matches("sim_[0-9]+"))columns.add(c);
            if(columns.size()!=40)throw new IOException(file+": expected 40 simulation columns");
            Map<Integer,Map<String,String[]>> runs=new TreeMap<>();
            for(int r=1;r<rows.size();r++) {var row=rows.get(r);if(!Csv.at(row,1).matches("[1-9]"))continue;
                int rep=Integer.parseInt(row[1]); String label=Csv.at(row,2);if(label.equals("KL"))label="kl";
                if(runs.computeIfAbsent(rep,k->new HashMap<>()).putIfAbsent(label,row)!=null)throw new IOException("Duplicate parameter row: "+file+" / "+rep+" / "+label);
            }
            for(int rep=1;rep<=9;rep++) {
                var fields=runs.getOrDefault(rep,Map.of()); int valid=0,bad=0,dups=0,kept=0,conf=0;
                for(int c:columns) {
                    try {
                        double[] x=new double[6],y=new double[3];StringJoiner key=new StringJoiner("|");
                        for(int j=0;j<6;j++){String value=cell(fields,FEATURES[j],c);x[j]=number(value);key.add(new BigDecimal(value).stripTrailingZeros().toPlainString());}
                        for(int j=0;j<3;j++){y[j]=number(cell(fields,MODES[j],c));if(y[j]<0 || y[j]>1)throw new IllegalArgumentException("Mode share outside [0,1]");}
                        if(Math.abs(Arrays.stream(y).sum()-1)>SUM_TOL)throw new IllegalArgumentException("Mode shares do not sum to 1: "+Arrays.stream(y).sum());
                        double kl=number(cell(fields,"kl",c));if(kl<0)throw new IllegalArgumentException("Negative recorded KL");
                        double runtime=number(cell(fields,"runtime_seconds",c));if(runtime<=0)throw new IllegalArgumentException("Missing/nonpositive runtime");
                        Sample s=new Sample(METHODS[m],rep,header[c],file.toString(),x,y,kl,key.toString(),new ArrayList<>());s.provenance.add(s.id());valid++;
                        Sample old=unique.get(s.key);
                        if(old==null){unique.put(s.key,s);kept++;}else {
                            dups++;double diff=0;for(int j=0;j<3;j++)diff=Math.max(diff,Math.abs(old.y[j]-y[j]));
                            boolean conflict=diff>OUTPUT_TOL;if(conflict){conflicts++;conf++;}
                            duplicates.add(List.of(old.id(),s.id(),conflict,diff,Arrays.toString(old.y),Arrays.toString(y)));old.provenance.add(s.id());
                        }
                    } catch(IllegalArgumentException e){bad++;excluded.add(List.of(METHODS[m],rep,header[c],e.getMessage()));}
                }
                summary.add(List.of(METHODS[m],rep,40,valid,bad,dups,kept,conf));
            }
        }
        if(out!=null){Csv.write(out.resolve("data_summary.csv"),summary);Csv.write(out.resolve("excluded_records.csv"),excluded);
        Csv.write(out.resolve("duplicate_audit.csv"),duplicates);Csv.write(out.resolve("input_checksums.csv"),hashes);
        // Conflicting groups are never silently resolved or exported as cleaned data.
        if(conflicts==0)write(out.resolve("dataset_cleaned.csv"),new ArrayList<>(unique.values()));}
        return new Audit(new ArrayList<>(unique.values()),conflicts);
    }
    static String cell(Map<String,String[]> fields,String name,int c){if(!fields.containsKey(name))throw new IllegalArgumentException("Missing field "+name);return Csv.at(fields.get(name),c);}
    static double number(String value){double d=Double.parseDouble(value);if(!Double.isFinite(d))throw new IllegalArgumentException("Nonfinite number");return d;}
    static void write(Path p,List<Sample> samples)throws IOException {
        List<List<?>> rows=new ArrayList<>();List<Object> header=new ArrayList<>(List.of("method","repetition","simulation","source","all_source_ids"));header.addAll(List.of(FEATURES));header.addAll(List.of(MODES));header.add("recorded_kl");rows.add(header);
        for(var s:samples){List<Object> row=new ArrayList<>(List.of(s.method,s.repetition,s.simulation,s.source,String.join(";",s.provenance)));for(double v:s.x)row.add(v);for(double v:s.y)row.add(v);row.add(s.recordedKl);rows.add(row);}Csv.write(p,rows);
    }
}
