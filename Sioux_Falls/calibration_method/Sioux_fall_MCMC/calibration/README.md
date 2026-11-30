# ABC-MCMC calibration

Build with Java 25 and the existing Maven project (MATSim 2026.0). Original application entry points and model inputs are unchanged. The calibration runner changes the six scoring parameters, fixed seed, output path and output-only settings.

## Run

1. `mvn -Dtest=CalibrationTest test`
2. `mvn -DskipTests package` (rebuild the shaded JAR before running).
3. Copy `calibration.properties.example` and supply the bounds, initial values, proposal scale, observations, seeds, repetition ID, paths and reference trips. Paths resolve relative to the properties file; use forward slashes on Windows.
4. `java -cp matsim-example-project-0.0.1-SNAPSHOT.jar org.matsim.project.calibration.ABCMCMC calibration/run.properties`

The existing `java -jar ... run --config ...` entry point does not run calibration. Use the explicit ABCMCMC entry point above.

`javaExecutable=java` uses PATH; an absolute executable path is also supported. `jvmMaxHeap=auto` leaves sizing to the JVM; e.g. `6g` explicitly passes `-Xmx6g`. The run-level properties record this policy. Deploy the same JAR, Java/MATSim versions, inputs, bounds, observations, seed and proposal settings across repetitions; vary only repetition ID and calibration seed. Each repetition requires a new output directory.

## Acceptance and initialization

Acceptance is **KL(observed || simulated) <= 0.015 only**. Mode-share percentage deviations are not acceptance conditions. A worse candidate is still accepted if its KL passes. Zero simulated probability with positive observed probability produces Infinity and is rejected.

There are 40 budget slots: simulation 1 reuses `initialOutputDirectory`, followed by 39 new attempts. Out-of-bounds proposals do not consume slots. No early success stopping, adaptation, burn-in, thinning or distance-based acceptance is added.

Initial import checks the six parameters, MATSim seed, last iteration, innovation cutoff, final mode shares and complete trips. It must pass KL acceptance before proposals begin. Its original source is never modified. Imported files retain their original compression. Unknown original runtimes remain blank, not zero. For read-only validation use `org.matsim.project.calibration.InitialSimulation` with the properties path as its sole argument.

## Compact output

Each successful simulation retains:

- `archive/modestats.csv`: the complete iteration history of mode shares.
- `archive/output_trips.csv[.zst|.gz]`: **all rows and columns**, byte-for-byte unchanged. No filtering, rounding, rebinning or recompression is applied to this file.
- `archive/scorestats.csv`, `archive/stopwatch.txt` (or CSV), and their standard PNGs when emitted by MATSim.
- `mode_share_by_distance.csv`: counts, bin totals and within-bin proportions by `main_mode`, using `traveled_distance` in metres. Default half-open bins are [0,1000), [1000,2000), [2000,5000), [5000,10000), [10000,20000), [20000,Infinity). Empty bins have blank shares. All modes found in the trips participate in the denominator. Original trips remain available for any later binning.
- `runtime.csv`: MATSim child-process elapsed seconds (including JVM startup/shutdown) and total simulation handling seconds (launch, validation, distance aggregation, evaluation and archive cleanup; excludes the final end-of-run plots and its own history write).
- `output_figure/`: observed-versus-simulation mode share and distance-bin grouped bars, generated during final reporting. Observed is dark blue; simulation output is light blue.

For imported simulation 1, optional score/stopwatch/PNG files are copied only when available; `import_source.txt` records provenance. No runtime is fabricated.

Events, iterative plans, experienced plans and snapshots are disabled. The shutdown exporter writes only the applied config for verification and moves final trips out of the iteration folder. It avoids full final population, network, facilities, transit, vehicles and other scenario dumps. Successful cleanup removes the applied config after verifying the parameters against the proposed set. The base config is retained once per run; exact parameters and seed remain in the history. Duplicate generated configs and per-attempt command/JVM-properties files are no longer written.

MATSim's built-in trips writer still generates legs/activities alongside trips, and some standard diagnostics remain coupled to its listeners. These transient files are removed after success. Their listeners are left intact to preserve scoring and experienced-trip semantics. The original graph interval is preserved. Successful logs are discarded; failed runs preserve diagnostic output.

New-run archives use filesystem moves, avoiding archive copies, recompression and repeated full-trip scans. Trip validation and distance aggregation share one streaming pass. Imported/reference files are copied with checksum verification because their sources must remain untouched. Symlinks/escaping paths are rejected before cleanup; only the new simulation's raw tree is eligible for deletion. Archive failures are recorded and do not change acceptance.

## Run-level records and figures

`simulation_history.csv` records every parameter set, output mode shares, KL, acceptance, seed, both runtimes and failures. `chain_history.csv` records proposals and current states, including out-of-bounds proposals. `archive_history.csv` records archive status. `best_parameters.csv`, `run_summary.csv`, `calibration_config.properties` and one `base_config.xml` retain the experiment records. `reference/` contains complete observed trips in their original compression plus the distance summary. Overall observed shares come from `observed.car/pt/walk`; observed distance shares come from `referenceTrips`.

After all 40 slots, `plots/` retains the original car/pt/walk time-series plots and KL plot, 1200x700, with each evaluated candidate (including rejected candidates and reused simulation 1). The original mode-share +/-0.02 bands remain visual guides only. The KL line is now 0.015. Failed results and infinite KL retain their original gap/annotation treatment. Three additional `*_comparison_bars.png` plots compare observed shares with every simulation. Per-simulation `output_figure/` contains the paired mode-share and distance figures. `plot_status.txt` records final plot success/failure. Failed/aborted workflows retain histories and diagnostics; final comparison plots are generated only on completion.

`simulationRuntimeSeconds` in the summary totals new simulations only. Workflow timing includes setup and archive handling, but excludes final report/plot generation. Imported runtime is unknown. These calibration runs do not establish posterior convergence.

## RF calibration

Copy rf.properties.example and fill repetitionId and calibrationSeed. Set randomForestPackage to an existing trained package. Run org.matsim.project.calibration.RandomForestCalibration with the properties path.

RF predicts mode shares; MCMC proposes parameters using shared bounds, initialization and Gaussian proposals. Nine chains evaluate 40 candidates each. Acceptance is KL <= 0.015. No MATSim validation is run.

Only rf_history.csv, rf_chain.csv, rf_best.csv, rf_runtime.csv and rf_config.properties are written. Training and packaging belong to the separate Random_Forest project.
