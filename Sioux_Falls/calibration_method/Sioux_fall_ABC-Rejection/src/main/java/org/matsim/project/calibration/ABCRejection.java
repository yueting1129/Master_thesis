package org.matsim.project.calibration;
import java.util.*;
public final class ABCRejection {
    static double[][] lhs(double[] lower,double[] upper,int n,Random random) {
        double[][] samples=new double[n][lower.length];
        for(int j=0;j<lower.length;j++) {
            List<Integer> strata=new ArrayList<>();
            for(int i=0;i<n;i++) strata.add(i);
            Collections.shuffle(strata,random);
            for(int i=0;i<n;i++) samples[i][j]=lower[j]+(upper[j]-lower[j])*(strata.get(i)+random.nextDouble())/n;
        }
        Collections.shuffle(Arrays.asList(samples),random);
        return samples;
    }
}
