package org.matsim.ga;

import java.io.*;
import java.nio.file.*;
import java.util.*;

public record Settings(Path source,Properties values,Path base,Path observed,Path output,int repetition,int seed) {
    public static Map<String,String> fixed() {
        Map<String,String> p=new LinkedHashMap<>();
        p.put("initialSampling","randomizedLHS");p.put("encoding","real");p.put("genes","6");
        p.put("populationSize","5");p.put("selection","truncation");p.put("parentPoolSize","3");p.put("truncationProportion","0.6");
        p.put("matingEvents","3");p.put("offspringSize","5");p.put("crossover","onePoint");p.put("crossoverProbability","1.0");p.put("crossoverPoints","1,2,3,4,5");
        p.put("mutation","gaussian");p.put("mutationProbability","0.15");p.put("mutationDeviationCoefficient","0.033");p.put("mutationSchedule","constant");
        p.put("boundaryHandling","uniformResampling");p.put("duplicateHandling","singleGeneUniformResampling");p.put("duplicateAttempts","100");
        p.put("replacement","elitism");p.put("populationUpdate","synchronous");p.put("generations","7");p.put("budget","40");p.put("earlyStopping","false");p.put("finalSolution","bestSoFar");
        p.put("firstIteration","0");p.put("lastIteration","400");p.put("mobsim","qsim");p.put("qsimThreads","8");p.put("innovationFraction","0.8");p.put("matsimSeed","4711");
        p.put("klDirection","observedToSimulated");p.put("klThreshold","0.015");p.put("shareThreshold","0.02");p.put("sumTolerance","1e-6");p.put("observedTolerance","1e-10");p.put("negativeKlTolerance","1e-12");p.put("maxExecutionAttempts","3");
        p.put("expectedShares","0.39394840090357863,0.39007252407561527,0.2159790750208061");
        p.put("parameterOrder",String.join(",",Ga.NAMES));
        for(int j=0;j<6;j++) {p.put("lower."+Ga.NAMES.get(j),Ga.LOWER.get(j).toString());p.put("upper."+Ga.NAMES.get(j),Ga.UPPER.get(j).toString());}
        return p;
    }
    public static Settings load(Path source) throws IOException {
        source=source.toAbsolutePath().normalize();Properties p=new Properties();try(var r=Files.newBufferedReader(source)){p.load(r);}
        for(var e:fixed().entrySet())if(!e.getValue().equals(p.getProperty(e.getKey())))throw new IOException("Setting conflict: "+e.getKey()+" expected "+e.getValue());
        Set<String> allowed=new HashSet<>(fixed().keySet());allowed.addAll(List.of("baseConfig","observedDirectory","outputDirectory","repetition","calibrationSeed"));
        if(!p.stringPropertyNames().equals(allowed))throw new IOException("Unknown or missing configuration keys");
        int rep=Integer.parseInt(p.getProperty("repetition")),seed=Integer.parseInt(p.getProperty("calibrationSeed"));
        if(rep<1||rep>9||seed!=100+rep)throw new IOException("Repetition/seed conflict");
        Path parent=source.getParent(),base=parent.resolve(p.getProperty("baseConfig")).normalize().toAbsolutePath(),observed=parent.resolve(p.getProperty("observedDirectory")).normalize().toAbsolutePath(),out=parent.resolve(p.getProperty("outputDirectory")).normalize().toAbsolutePath();
        if(!p.getProperty("baseConfig").equals("../scenarios/siouxfalls-2014/config_default.xml"))throw new IOException("Unexpected base scenario");
        if(!observed.getFileName().toString().equals("observed_data"))throw new IOException("Reference directory must be observed_data");
        if(!out.getFileName().toString().equals("repetition_%02d".formatted(rep))||!out.getParent().getFileName().toString().equals("ga_results"))throw new IOException("Output directory conflict");
        if(out.startsWith(observed)||observed.startsWith(out))throw new IOException("Observed/output overlap");
        Path physicalOut=physical(out),physicalObserved=physical(observed);
        if(physicalOut.startsWith(physicalObserved)||physicalObserved.startsWith(physicalOut))throw new IOException("Observed/output physical path overlap");
        if(!Files.isRegularFile(base))throw new IOException("Base config missing: "+base);
        return new Settings(source,p,base,observed,out,rep,seed);
    }
    private static Path physical(Path path) throws IOException {
        if(Files.exists(path))return path.toRealPath();
        return physical(path.getParent()).resolve(path.getFileName()).normalize();
    }
}
