package org.matsim.surrogate;

import java.nio.file.*;
import java.util.*;

/** Cross-check available per-repetition MATSim statistics without assigning them to all 40 runs. */
final class SourceAudit {
    static void write(Path input,Path out)throws Exception {
        List<List<?>> report=new ArrayList<>();report.add(List.of("method","repetition","source","iteration400_present","matching_summary_simulations","status"));
        for(int m=0;m<Data.METHODS.length;m++) {
            var summary=Csv.read(input.resolve(Data.FILES[m]));Map<Integer,Map<String,String[]>> runs=new HashMap<>();
            for(var row:summary)if(Csv.at(row,1).matches("[1-9]")&&List.of(Data.MODES).contains(Csv.at(row,2)))runs.computeIfAbsent(Integer.parseInt(row[1]),r->new HashMap<>()).put(row[2],row);
            for(int rep=1;rep<=9;rep++){
                Path file=input.resolve(Data.METHODS[m]).resolve(String.valueOf(rep)).resolve("modestats.csv");
                if(!Files.exists(file)){report.add(List.of(Data.METHODS[m],rep,file,false,"","missing; summary not independently verified"));continue;}
                var lines=Files.readAllLines(file);String[] headers=lines.get(0).split(";");String[] values=null;for(String line:lines)if(line.startsWith("400;"))values=line.split(";");
                if(values==null){report.add(List.of(Data.METHODS[m],rep,file,false,"","iteration 400 absent"));continue;}
                double[] y=new double[3];for(int j=0;j<3;j++){int index=Arrays.asList(headers).indexOf(Data.MODES[j]);if(index<0)throw new IllegalArgumentException("Missing mode column: "+file);y[j]=Data.number(values[index]);}
                List<String> matches=new ArrayList<>();for(int c=3;c<43;c++){boolean match=true;for(int j=0;j<3;j++)match &= Math.abs(y[j]-Data.number(Csv.at(runs.get(rep).get(Data.MODES[j]),c)))<=Data.OUTPUT_TOL;if(match)matches.add("sim_"+(c-2));}
                report.add(List.of(Data.METHODS[m],rep,file,true,String.join(";",matches),matches.isEmpty()?"no matching summary output; investigate":"matching output only; simulation identity requires original logs"));
            }
        }
        Csv.write(out.resolve("iteration400_source_audit.csv"),report);
    }
}
