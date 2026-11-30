package org.matsim.project.calibration;

import java.io.*;
import java.nio.file.*;
import java.util.*;

public final class CalibrationConfig {
    final long workflowStarted=System.nanoTime();
    public static final int BUDGET = 40;
    public static final List<String> PARAMETERS = List.of("waitingPt", "constant.car", "marginalUtilityOfTraveling_util_hr.car", "marginalUtilityOfTraveling_util_hr.pt", "constant.pt", "marginalUtilityOfTraveling_util_hr.walk");
    final Properties properties;
    final double[] lower = new double[6], upper = new double[6], initial = new double[6], sigma = new double[6];
    final String repetition, memory, java;
    final long calibrationSeed, matsimSeed;
    final double proposalScale;
    final Path jar, base, output, reference, initialOutput;
    final CalibrationMetrics.Shares observed;
    public CalibrationConfig(Path file) throws IOException {
        properties = new Properties();
        try (Reader reader = Files.newBufferedReader(file)) { properties.load(reader); }
        repetition = required("repetitionId");
        if (!repetition.matches("[A-Za-z0-9_-]+")) throw new IllegalArgumentException("Invalid repetitionId");
        calibrationSeed = Long.parseLong(required("calibrationSeed")); matsimSeed = Long.parseLong(required("matsimSeed"));
        proposalScale = number("proposalScale");
        if (proposalScale <= 0) throw new IllegalArgumentException("proposalScale must be positive");
        for (int i=0; i<6; i++) {
            String key = PARAMETERS.get(i);
            lower[i]=number(key+".lower"); upper[i]=number(key+".upper"); initial[i]=(lower[i]+upper[i])/2;
            sigma[i]=proposalScale*(upper[i]-lower[i]);
            if (lower[i]>=upper[i] || initial[i]<lower[i] || initial[i]>upper[i] || !Double.isFinite(sigma[i]) || sigma[i]<=0)
                throw new IllegalArgumentException("Invalid bounds, initial value or standard deviation: "+key);
        }
        observed = new CalibrationMetrics.Shares(number("observed.car"),number("observed.pt"),number("observed.walk"));
        Path parent=file.toAbsolutePath().getParent();
        jar=existing(parent,"matsimJar"); base=existing(parent,"baseConfig"); reference=existing(parent,"referenceTrips");
        initialOutput=null;
        String executable=properties.getProperty("javaExecutable","java").trim();
        if(executable.isEmpty()) throw new IllegalArgumentException("javaExecutable must be java or an executable path");
        java=executable.equals("java") ? "java" : existing(parent,"javaExecutable").toString();
        output=parent.resolve(required("outputDirectory")).normalize().toAbsolutePath().resolve(repetition);
        if (Files.exists(output)) throw new IllegalArgumentException("Run directory already exists: "+output);
        memory=required("jvmMaxHeap");
        if (!memory.equals("auto") && !memory.matches("[1-9][0-9]*[mMgG]")) throw new IllegalArgumentException("jvmMaxHeap must be auto or a size such as 6g or 12g");
    }
    List<String> jvmArguments() { return memory.equals("auto") ? List.of() : List.of("-Xmx"+memory); }
    String required(String key) {
        String value=properties.getProperty(key);
        if (value==null || value.isBlank()) throw new IllegalArgumentException("Missing setting: "+key);
        return value.trim();
    }
    double number(String key) { double value=Double.parseDouble(required(key)); if (!Double.isFinite(value)) throw new IllegalArgumentException("Nonfinite "+key); return value; }
    Path existing(Path parent,String key) { Path p=parent.resolve(required(key)).normalize().toAbsolutePath(); if (!Files.isRegularFile(p)) throw new IllegalArgumentException("Missing file: "+p); return p; }
    boolean inBounds(double[] values) { for(int i=0;i<6;i++) if(!Double.isFinite(values[i]) || values[i]<lower[i] || values[i]>upper[i]) return false; return true; }
    double[][] latinHypercube(Random random) {
        double[][] samples=new double[5][6];
        for(int j=0;j<6;j++) {
            List<Integer> strata=new ArrayList<>(List.of(0,1,2,3,4));
            Collections.shuffle(strata,random);
            for(int i=0;i<5;i++) samples[i][j]=lower[j]+(strata.get(i)+random.nextDouble())/5*(upper[j]-lower[j]);
        }
        return samples;
    }
    double[] propose(double[] current, Random random) { double[] result=current.clone(); for(int i=0;i<6;i++) result[i]+=sigma[i]*random.nextGaussian(); return result; }
}
