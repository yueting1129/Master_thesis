package org.matsim.project.calibration;

public final class CalibrationMetrics {
    public static final double KL_LIMIT = 0.015, DEVIATION_LIMIT = 0.02;
    private CalibrationMetrics() { }
    public record Shares(double car, double pt, double walk, double sumTolerance) {
        public Shares(double car, double pt, double walk) { this(car,pt,walk,1e-9); }
        public Shares {
            if (!(sumTolerance==1e-9 || sumTolerance==2e-8)
                    || !Double.isFinite(car) || !Double.isFinite(pt) || !Double.isFinite(walk)
                    || car < 0 || pt < 0 || walk < 0 || car > 1 || pt > 1 || walk > 1
                    || Math.abs(car + pt + walk - 1) > sumTolerance)
                throw new IllegalArgumentException("Mode shares must be a probability distribution: " + car + "," + pt + "," + walk);
        }
        public double[] values() { return new double[]{car, pt, walk}; }
    }
    public record Evaluation(Shares shares, double kl, double carDeviation, double ptDeviation, double walkDeviation) {
        public double maxDeviation() { return Math.max(carDeviation, Math.max(ptDeviation, walkDeviation)); }
        public boolean klSatisfied() { return kl <= KL_LIMIT; }
        public boolean deviationsSatisfied() { return maxDeviation() <= DEVIATION_LIMIT; }
        public boolean accepted() { return klSatisfied() && deviationsSatisfied(); }
    }
    public static Evaluation evaluate(Shares observed, Shares simulated) {
        double kl = 0;
        double[] p = observed.values(), q = simulated.values();
        for (int i = 0; i < 3; i++) if (p[i] > 0) kl += q[i] == 0 ? Double.POSITIVE_INFINITY : p[i] * (Math.log(p[i]) - Math.log(q[i]));
        return new Evaluation(simulated, kl, Math.abs(p[0]-q[0]), Math.abs(p[1]-q[1]), Math.abs(p[2]-q[2]));
    }
}
