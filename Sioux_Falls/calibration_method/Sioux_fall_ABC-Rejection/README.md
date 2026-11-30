# RF Rejection

Build with Java 21 or later:

```powershell
./mvnw.cmd package
```

Run:

```powershell
java -jar target/rf-rejection-1.0.0.jar calibration/random_forest.properties
```

Paths in the configuration are relative to the properties file. Keep the RF model package unchanged.

Each of nine repetitions tests 40 parameter sets drawn by randomized Latin hypercube sampling. Seeds run from calibrationSeed to calibrationSeed+8. RF predicts car, pt, and walk mode shares.

A sample is accepted when KL(observed || predicted) <= 0.015 and the absolute share difference is <= 0.02 for every mode. KL uses natural logarithms without smoothing. RF shares are not normalized again.

Only ten result files are written:
- repetition_1.csv through repetition_9.csv contain all parameters, predicted shares, KL, share differences, and acceptance flags.
- selected_parameters.csv contains the lowest-KL sample from each repetition. Check its accepted flag: the selected sample may not pass the thresholds. Ties keep the first sample.

The output directory must not exist before a run. A failed run keeps partial results. Remove that directory before starting again.

initial_data is empty and is not used by RF Rejection. reference_data is reserved for comparison data; see its README.

