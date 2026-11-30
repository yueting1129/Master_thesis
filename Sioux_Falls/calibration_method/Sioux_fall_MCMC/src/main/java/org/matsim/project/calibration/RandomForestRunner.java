package org.matsim.project.calibration;

import java.lang.reflect.*;
import java.net.URLClassLoader;
import java.nio.file.*;
import java.util.*;

/** Optional, isolated RF package: ordinary calibration needs no RF dependency. */
final class RandomForestRunner implements ABCMCMC.Simulator, AutoCloseable {
    private final URLClassLoader loader;
    private final Object evaluator;
    private final Constructor<?> parameters;
    private final Method evaluate, shares;

    RandomForestRunner(Path root, CalibrationMetrics.Shares observed) throws Exception {
        Path contract=root.resolve("metadata/calibration_contract.properties");
        Properties p=new Properties();
        try(var r=Files.newBufferedReader(contract)) { p.load(r); }
        String[] modes={"car","pt","walk"};
        for(int i=0;i<3;i++) if(Double.compare(observed.values()[i],Double.parseDouble(p.getProperty("observed."+modes[i])))!=0)
            throw new IllegalArgumentException("RF observed target mismatch: "+modes[i]);
        if(!"observed||simulated".equals(p.getProperty("kl.direction")) || !"none".equals(p.getProperty("kl.zero.rule"))
                || Double.parseDouble(p.getProperty("kl.epsilon"))!=0)
            throw new IllegalArgumentException("RF KL contract mismatch");
        loader=new URLClassLoader(new java.net.URL[]{root.resolve("lib/random-forest-surrogate-1.0.0.jar").toUri().toURL()},getClass().getClassLoader());
        try {
            Class<?> type=loader.loadClass("org.matsim.surrogate.SurrogateEvaluator");
            evaluator=type.getMethod("load",Path.class,Path.class).invoke(null,root.resolve("model/final_forest.ser"),contract);
            Class<?> input=loader.loadClass(type.getName()+"$Parameters");
            parameters=input.getConstructor(double.class,double.class,double.class,double.class,double.class,double.class);
            evaluate=type.getMethod("evaluate",input);
            shares=loader.loadClass(type.getName()+"$Prediction").getMethod("shares");
            if(!Arrays.equals(CalibrationConfig.PARAMETERS.toArray(String[]::new),(String[])type.getMethod("featureNames").invoke(evaluator))
                    || !Arrays.equals(modes,(String[])type.getMethod("outputNames").invoke(evaluator)))
                throw new IllegalArgumentException("RF feature/output order mismatch");
        } catch(Exception e) { loader.close(); throw e; }
    }
    public ABCMCMC.Attempt run(int id,double[] x) {
        long started=System.nanoTime();
        try {
            Object prediction=evaluate.invoke(evaluator,parameters.newInstance(x[0],x[1],x[2],x[3],x[4],x[5]));
            double[] q=(double[])shares.invoke(prediction);
            var result=new CalibrationMetrics.Shares(q[0],q[1],q[2],2e-8);
            return new ABCMCMC.Attempt(result,MATSimRunner.seconds(started),"SUCCESS","",null);
        } catch(ReflectiveOperationException | IllegalArgumentException e) {
            // An adapter/model fault is fatal, not an endlessly retried infrastructure failure.
            throw new IllegalStateException("RF prediction failed for evaluation "+id,e);
        }
    }
    public void close() throws java.io.IOException { loader.close(); }
}
