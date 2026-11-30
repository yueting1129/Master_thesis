# Sioux Falls PSO calibration

Java package: `org.matsim.calibration.pso`.

Run results and build files are not included. Build the JAR before running calibration.

## Required reference data

The `observed_data/` folder contains only a README. Add synthetic reference data before running calibration. Choose files from the observed data based on the target or mode you want to compare.
Successful attempts, including rejected candidates, retain only `modestats.csv`,
`scorestats.csv`, compressed or plain `output_trips.csv`, `output_config.xml`, and
`mode_share_by_distance.csv` inside their `output/` directory. Cleanup runs only
after final iteration statistics, configuration and the complete trips stream pass
validation. Failed simulations and validation failures keep all files. Files outside
`output/`, including `simulation.log`, launch/JVM properties and fallback configuration,
are never removed. No existing simulation directories are retroactively cleaned.
Distance bins are [0,1000), [1000,2000), [2000,5000), [5000,10000),
[10000,20000), [20000,Infinity) metres. Counts and denominators include only car,
pt and walk; empty bins have blank shares. The same calculation produces
`observed_mode_share_by_distance.csv` in each repetition without modifying inputs.

Supply `modestats.csv`, `output_trips.csv`, and `output_config.xml` under the repository's
`observed_data/` directory; also include `traveldistancestats.csv` and `scorestats.csv`
if available. `observedDirectory` in `pso.properties` selects this read-only input directory.
No reference values are invented and no reference simulation is run. Use the reference experiment generated with
`[-0.18, -0.562, 0.0, -0.18, -0.124, -1.14]` in the parameter order below.
These parameter values are documentation only; the optimiser never reads them.

The target is exclusively row 400 of observed `modestats.csv`:
`iteration;car;pt;walk` (actual mode names may differ). Comma, semicolon and tab
delimiters are supported. All required files are structurally validated before any
simulation or repetition output is created. Trip CSV headers must include `main_mode`,
`trav_time`, `traveled_distance`; optional statistics need an `iteration` column.
XML must contain MATSim config modules; external DTD/entity loading is disabled.
SHA-256 fingerprints are checked before and after each repetition. All nine repetitions
share one target distribution loaded before the first attempt. Calibration never writes
into observed_data or changes its permissions. See [the data README](../../observed_data/README.md) for file examples.
Trip indicators and reference config values are reserved exclusively for post-calibration
comparisons/parameter recovery, never used in fitness or PSO decisions.

Mode names must be unique and match the simulation categories exactly. Missing or
additional categories fail the evaluation; they are not silently discarded or
converted to zeros. Distributions must sum to 1 within 1e-6; only discrepancies
within that tolerance are normalised. Zero observed probabilities contribute zero;
positive observed probability against zero simulated probability gives infinite KL
and a failed evaluation. No smoothing is used.

## Build and validation (PowerShell, from repository root)

Requires JDK 25 and Maven 3.9+. Set `JAVA_HOME` to your JDK 25 folder. For example:

```powershell
$env:JAVA_HOME = "$env:USERPROFILE\.jdks\openjdk-25.0.2"
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
mvn -o '-Dtest=org.matsim.calibration.pso.*Test' test
mvn -o -DskipTests package
```

Remove `-o` if dependencies are not cached. Alternatively use `./mvnw.cmd` instead
of `mvn` (the wrapper may need to download Maven). The targeted test command runs
deterministic mocks and loads configuration only: it consumes **zero MATSim simulations**.
It deliberately excludes the repository's existing simulation integration test.
Packaging retains the original JAR main class. Use `-cp` and the explicit PSO entry
point below, not the original `java -jar ...` entry point.

## Start experiments manually

Build the JAR and add all three required reference files first:

```powershell
# All nine repetitions, sequentially: exactly 360 attempts.
java -cp matsim-example-project-0.0.1-SNAPSHOT.jar org.matsim.calibration.pso.RunPsoCalibration calibration/pso/pso.properties

# Or just repetition 1: exactly 40 attempts.
java -cp matsim-example-project-0.0.1-SNAPSHOT.jar org.matsim.calibration.pso.RunPsoCalibration calibration/pso/repetition_1.properties
```

Use `repetition_2.properties` through `repetition_9.properties` for individual repetitions.
Do not run the full configuration after running a subset into the same output root:
existing repetition directories are refused, even if empty. Select the remaining
repetition files or choose a new `outputRoot`. There is no automatic resume or overwrite.
An interruption preserves completed CSV rows, but an unfinished experiment is not a
completed fixed-budget result. File-write failures abort rather than silently lose records.

## Configuration and algorithm

`pso.properties` provides `baseConfig`, `observedDirectory`, `outputRoot`, and `repetitions`.
All paths are relative to the properties file directory. Per-repetition files include
the common file and select one ID. Unknown settings are rejected. Numerical experiment
settings are fixed in source to prevent accidental budget or algorithm changes:

* Five particles; six dimensions; randomised LHS; zero initial velocities.
* Seven rounds, particles 1–5 sequentially; 5 + 7 × 5 = 40 attempts per repetition.
* Seeds 1001–1009, fresh `java.util.Random` and independent state for each repetition.
* `c1=c2=2`; `w(t)=0.9-(0.9-0.4)*(t-1)/6`, full precision, t=1…7.
* Separate r1 and r2 draws per coordinate; latest global best used immediately.
* Only violating coordinates are uniformly resampled. Calculated velocity is retained,
  with no clipping, cap, reset, reflection or damping.
* KL alone updates historical bests using strict improvement; ties retain the old best.
  Worse or failed candidates remain current positions. Success does not stop or accept moves.
* Both MATSim PSO and RF PSO use KL ≤ 0.015. Both also require all absolute share errors ≤ 0.02.
* Failed initial particles keep temporary personal bests at their initial positions
  with infinite loss. Global best is first assigned after all five initial attempts.
  No finite initial best means no social component until a finite result is available.
* No retries, replacement simulations, reference generation or final validation simulation.

Parameter order and bounds (also the order in each vector's output columns):

| Parameter | Lower | Upper |
|---|---:|---:|
| waitingPt | -0.5 | 0.0 |
| constant.car | -1.0 | 1.0 |
| marginalUtilityOfTraveling_util_hr.car | -1.0 | 0.0 |
| marginalUtilityOfTraveling_util_hr.pt | -0.5 | 0.0 |
| constant.pt | -0.5 | 0.5 |
| marginalUtilityOfTraveling_util_hr.walk | -1.5 | 0.0 |

Every attempt launches a fresh JVM using the same Java installation and classpath.
It loads the base configuration independently, sets iterations 0–400, innovation
disable fraction 0.8, seed 4711, the six scoring values and a unique output directory.
All other inputs/QSim settings are retained. The original input plans are loaded every
time. There is no subprocess timeout or hidden retry. Each attempt has `console.log`,
`actual_config.xml`, `actual_config_context.txt`, and MATSim's `output/` directory.
The saved config retains the original relative input paths: when reloading it, restore
its original MATSim context URL from `actual_config_context.txt` via `Config.setContext`
before loading the scenario. This preserves the precise configuration without modifying
base input paths. Output of prior attempts is never an input to later attempts.

## Output definitions

MATSim PSO creates results under `calibration_results/repetition_N/`. These result folders are not included and are created when you run calibration.

MATSim PSO output files:

| File | Contents |
|---|---|
| initial_samples.csv | Five LHS vectors, repetition and particle IDs |
| calibration_history.csv | One row per attempt: stage, round, particle, inertia, parameters, named simulated/observed shares and errors, KL, best-so-far, update flags, success, repairs, runtime, status and reason |
| particle_history.csv | Previous position/velocity, all random draws, calculated velocity, raw and repaired position, personal best after evaluation, global best before/after |
| boundary_violations.csv | One row per violating coordinate, bounds, raw/repaired value and retained velocity |
| boundary_summary.csv | 35 updates, 210 coordinates, violation and repaired-update counts, percent rate |
| best_parameters.csv | Final finite global best, source IDs, mode shares, errors and success flag; header only if all fail |
| accepted_samples.csv | Every threshold-satisfying evaluation; this is a diagnostic, not PSO acceptance |
| best_successful_parameters.csv | Additional explicit best threshold-satisfying solution; never substitutes for global best |
| repetition_summary.csv | Seeds, status, budget, valid/failed/success counts, initial/final best, source/first-success IDs, runtime and boundary diagnostics |
| simulations/simulation_001 … simulation_040 | Independent attempt directories |
| observed_manifest.sha256, experiment.properties | Shared observed dataset location, file hashes and experiment settings |
| best_simulation_outputs.txt | Existing final-global-best trip output location and availability; no additional simulation |

`Infinity` denotes failed or unavailable fitness. Missing mode/best data use empty cells.
Round 0 is initialisation, with inertia/random coefficients/velocity recorded as zero.
Global-best fields stay empty until initialisation completes; history's best-so-far KL
still reports the lowest finite loss observed to that point. Each attempt's CSV records
are flushed by closing the files before the next attempt. Summaries are written only
after all 40 attempts. Boundary diagnostics exclude initialisation even on failures.

## Validation coverage

`PsoTest` checks LHS strata/size, seeds and state independence, zero velocities, exact
round/particle order and budget, inertia endpoints, independent draws, asynchronous
best access, full uncapped velocity equation, coordinate repair with retained velocity,
worse/failed moves, monotone bests and ties, failed initialisation/all-failed runs,
multi-coordinate boundary counts, success without early stopping, KL-only final
selection, defensive best copies, 360 unique mock paths, incremental CSVs, overwrite
refusal, zero/invalid shares, named iteration-400 extraction, and actual configuration
overrides with unchanged inputs/QSim. No production experiment is automatically launched.

## Literature

Vlad, Romanyukha & Sannikova (2024), [Parameter Tuning of Agent-Based Models:
Metaheuristic Algorithms](https://doi.org/10.3390/math12142208), Mathematics 12(14), 2208.
[Original Julia source](https://github.com/Firkhraag/JuliaABM/blob/master/src/swarm.jl).
Chu, Gao & Sorooshian (2011), [Handling boundary constraints for particle swarm
optimization in high-dimensional search space](https://doi.org/10.1016/j.ins.2010.11.030).
This implementation follows the requested inertia/global-best structure and uniform
boundary repair. Five particles, seven rounds, 40 attempts, nine repetitions, the
endpoint schedule and diagnostics are experiment-specific choices, not claimed to
be optimal according to these papers. The explicit experiment specification governs
any differences from the original implementation.

