package org.matsim.surrogate;

import java.nio.file.Path;
import java.util.Arrays;

/** Read-only calibration adapter. Load once, then share across prediction threads. */
public final class SurrogateEvaluator {
    private final Forest forest;
    private final CalibrationKl kl;
    private SurrogateEvaluator(Forest forest,CalibrationKl kl){this.forest=forest;this.kl=kl;}
    public static SurrogateEvaluator load(Path model,Path contract)throws Exception {
        Forest forest=Forest.load(model);
        if(!Arrays.equals(forest.featureNames(),Data.FEATURES)||!Arrays.equals(forest.outputNames(),Data.MODES))
            throw new IllegalArgumentException("Model feature/output order does not match this adapter");
        return new SurrogateEvaluator(forest,CalibrationKl.read(contract));
    }
    public record Parameters(double waitingPt,double constantCar,double travelCar,double travelPt,double constantPt,double travelWalk) {
        public double[] values(){return new double[]{waitingPt,constantCar,travelCar,travelPt,constantPt,travelWalk};}
    }
    /** predictedKl is a surrogate score, not a MATSim acceptance decision. */
    public record Prediction(double car,double pt,double walk,double predictedKl) {
        public double[] shares(){return new double[]{car,pt,walk};}
    }
    public Prediction evaluate(Parameters parameters){
        double[] shares=forest.predict(parameters.values());
        return new Prediction(shares[0],shares[1],shares[2],kl.value(shares));
    }
    public String[] featureNames(){return forest.featureNames();}
    public String[] outputNames(){return forest.outputNames();}
}
