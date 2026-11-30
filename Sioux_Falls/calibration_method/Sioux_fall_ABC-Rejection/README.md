# MATSim ABC-Rejection

Requires Java 25, matching the neighboring MCMC project and MATSim 2026.0.
Each repetition independently draws 40 parameter vectors from the bounded uniform prior.
Every vector launches a fresh MATSim JVM with the fixed matsimSeed. No RF or MCMC proposals are used.
Accept exactly when KL(observed || simulated) <= 0.015, using natural logarithms and no smoothing.
A positive observed share with zero simulated share gives infinite KL and is rejected.
No mode-share difference threshold applies.

Build with Java 25 on JAVA_HOME and PATH:

```powershell
./mvnw.cmd package
java -jar matsim-example-project-0.0.1-SNAPSHOT.jar calibration/rejection.properties
```

Set javaExecutable in calibration/rejection.properties to your Java 25 executable.
Paths resolve relative to the properties file. Set repetitionId and calibrationSeed for each independent repetition.
Output is outputDirectory/repetitionId, which must not already exist.
The scenario iteration count is taken from baseConfig without alteration.

Outputs: evaluations.csv records all 40 attempts, including failures; accepted_parameters.csv contains only accepted samples and may contain only its header.
Each simulation directory retains validated analysis outputs, launch arguments and log according to the retention rules below.
Interrupted runs retain partial results; use a new repetitionId when restarting.
Observed shares are configured explicitly; referenceTrips is validated as in MCMC, not used to recalculate those shares.


Output retention: after complete validation, raw/ retains only modestats.csv,
scorestats.csv, output_trips.csv (including its original compression extension),
output_config.xml and mode_share_by_distance.csv (run-ID prefixes are preserved).
Distance bins in metres: [0,1000), [1000,2000), [2000,5000), [5000,10000),
[10000,20000), [20000,Infinity). Empty bins have blank shares. Unsupported modes
or invalid distances fail validation instead of silently dropping trips.
The distance CSV uses comma delimiters independently of the MATSim delimiter.
Logs and launch/JVM arguments remain outside raw/. The duplicate generated_config.xml
is removed only after validation succeeds. Failed simulations or validation failures
retain their existing files for diagnosis; no cleanup is attempted for those cases.
Successful runs remove images, intermediate iterations and unrelated raw files.
