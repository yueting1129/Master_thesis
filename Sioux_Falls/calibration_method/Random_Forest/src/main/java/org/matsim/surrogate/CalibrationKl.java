package org.matsim.surrogate;

import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Explicit calibration contract. No inferred targets or default KL direction. */
final class CalibrationKl {
    private final double[] observed;
    private final String direction,rule;
    private final double epsilon;
    private CalibrationKl(double[] observed,String direction,String rule,double epsilon){this.observed=observed;this.direction=direction;this.rule=rule;this.epsilon=epsilon;}
    static CalibrationKl read(Path path)throws IOException {
        Properties p=new Properties();try(var r=Files.newBufferedReader(path)){p.load(r);}
        if(!p.getProperty("calibration.contract.confirmed","false").equals("true"))throw new IllegalArgumentException("Confirm the original calibration KL contract in "+path+"; do not guess it.");
        if(!p.getProperty("summary.iteration400.confirmed","false").equals("true"))throw new IllegalArgumentException("Confirm summary outputs are completed simulation iteration 400 results in "+path);
        double[] obs=new double[3];for(int j=0;j<3;j++)obs[j]=Data.number(p.getProperty("observed."+Data.MODES[j],""));
        for(double v:obs)if(v<0||v>1)throw new IllegalArgumentException("Invalid observed target");
        if(Math.abs(Arrays.stream(obs).sum()-1)>Data.SUM_TOL)throw new IllegalArgumentException("Observed shares must sum to one");
        String direction=p.getProperty("kl.direction","");if(!Set.of("observed||simulated","simulated||observed").contains(direction))throw new IllegalArgumentException("Specify KL direction");
        String rule=p.getProperty("kl.zero.rule","");if(!Set.of("none","clamp","add","clamp-renormalize","add-renormalize").contains(rule))throw new IllegalArgumentException("Unsupported KL rule; adapt CalibrationKl.value to match original code");
        double epsilon=Data.number(p.getProperty("kl.epsilon",""));if(epsilon<0 || (!rule.equals("none")&&epsilon==0))throw new IllegalArgumentException("Invalid epsilon");
        return new CalibrationKl(obs,direction,rule,epsilon);
    }
    double value(double[] simulated) {
        double[] a=adjust(direction.equals("observed||simulated")?observed:simulated),b=adjust(direction.equals("observed||simulated")?simulated:observed);
        // Same arithmetic and zero handling as the supplied CalibrationMetrics.evaluate.
        // Do not clamp, smooth, or replace infinity with a finite penalty.
        double kl=0;for(int j=0;j<3;j++)if(a[j]>0)kl+=b[j]==0?Double.POSITIVE_INFINITY:a[j]*(Math.log(a[j])-Math.log(b[j]));
        return kl;
    }
    private double[] adjust(double[] input){double[] v=input.clone();for(int i=0;i<3;i++){if(rule.startsWith("clamp"))v[i]=Math.max(epsilon,v[i]);else if(rule.startsWith("add"))v[i]+=epsilon;}if(rule.endsWith("renormalize")){double sum=Arrays.stream(v).sum();for(int i=0;i<3;i++)v[i]/=sum;}return v;}
}
