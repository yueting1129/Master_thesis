# Sioux Falls GA calibration

This module implements the supplied fixed experiment. It does not change the original MATSim entry points, scenario XML, population, network, facilities or transit inputs. There was no existing calibration implementation or parameter-bound definition in this checkout to reuse or cross-check; the supplied bounds are authoritative. Production simulations are **not** started by compilation, tests or `--prepare`.

## Implementation and parameter mapping

Java package `org.matsim.ga` contains:

| File | Responsibility |
| --- | --- |
| `Ga.java` | Immutable genes, randomized LHS, truncation, crossover, mutation, repairs, ranking and KL |
| `Settings.java` | Strict validation of all nine property files against the fixed experiment |
| `DataFiles.java` | CSV/gzip readers, structural XML validation, target validation, SHA-256 manifest |
| `Calibration.java` | Synchronous fixed-budget search, injected mock objective, retries and durable records |
| `MatsimAdapter.java` | Fresh configuration and independent JVM for each physical MATSim attempt |
| `PostAnalysis.java` | Archived best-evaluation mode shares and parameter recovery, after search |
| `RunGa.java` | Preparation, single repetition and sequential nine-repetition entry points |
| `FailureClassifier.java` | Evidence-bearing failure types and conservative cause-chain classification |
| `PlotGaResults.java` | Four PNG figures for one selected completed repetition, from archived records only |
| `OutputRetention.java` | Verified final-data retention, gzip logs and safe post-exit intermediate-file cleanup |

The six genes retain the following order. MATSim 2026 translates legacy XML names `planCalcScore`, `controler` and `strategy` to `scoring`, `controller` and `replanning`. Parameters map to the **default/null-subpopulation scoring parameter set**; multiple scoring subpopulations are rejected as ambiguous.

| Gene | Bounds | MATSim Java mapping | Gaussian sigma |
| --- | --- | --- | --- |
| waitingPt | [-0.5, 0] | scoring.setMarginalUtlOfWaitingPt_utils_hr | 0.0165 |
| constant.car | [-1, 1] | scoring.getModes().get("car").setConstant | 0.066 |
| marginalUtilityOfTraveling_util_hr.car | [-1, 0] | car.setMarginalUtilityOfTraveling | 0.033 |
| marginalUtilityOfTraveling_util_hr.pt | [-0.5, 0] | pt.setMarginalUtilityOfTraveling | 0.0165 |
| constant.pt | [-0.5, 0.5] | pt.setConstant | 0.033 |
| marginalUtilityOfTraveling_util_hr.walk | [-1.5, 0] | walk.setMarginalUtilityOfTraveling | 0.0495 |

Mapping checks cover lower bounds, upper bounds and interior values after configuration serialization/reloading. Every evaluation verifies its generated and effective configuration. Values are serialized using Java's round-trip double representation, without rounding. Signed zero compares equal for duplicate detection.

The base path in each property file is `../scenarios/siouxfalls-2014/config_default.xml`, resolved relative to that property file. Each physical attempt freshly loads it and applies first iteration 0, last iteration 400, QSim, eight QSim threads, MATSim seed 4711 and innovation fraction 0.8. **The base has innovation fraction 0.9**: this is a documented, explicitly requested runtime override. Input references are resolved to equivalent absolute URLs so archived generated configurations keep their original input meaning. Unique output paths and fail-if-directory-exists prevent overwriting.

Scientific simulation settings are preserved. Following the later storage-reduction request, output-only settings override event, plan, snapshot and graph intervals to zero and the trip interval to 400. This suppresses periodic large dumps without changing routing, scoring, learning, seeds or the number of iterations. MATSim may still create final duplicates and some diagnostic files; these are pruned after successful verification. The base XML itself is not modified.

The base zst compression setting remains unchanged. After MATSim, final `output_trips.csv.zst`, if needed, is converted to `output_trips.csv.gz`. The duplicate zst is deleted only after the final required files pass validation. A plain final trip CSV is compressed losslessly with decompressed SHA-256 verification. No trip rows or columns are aggregated or removed. Auxiliary conversion/retention problems are recorded separately and do not alter KL.

## Reference protection

`observed_data/` contains the existing reference files; only the directory's letter case was normalized, and the files' Windows read-only attributes were enabled. Contents were checked unchanged by SHA-256. The application opens these files only for reading. Read-only attributes are an additional local protection, not an access-control boundary; checksum verification is the experiment's consistency check.

`--prepare` validates all nine configurations and the real dataset, then creates the experiment-wide `ga_results/observed_data_manifest.csv`. Existing manifests are verified, never replaced. An exclusive creation lock prevents competing manifest writers. Each repetition validates the reference again, checks required-file manifest entries against the common manifest and records its own identical required entries before LHS or any MATSim call. Target shares are read once per repetition and held in an immutable record.

The only authoritative target is the unique iteration-400 row of `modestats.csv`. Expected values are validation constants only. Missing/duplicate columns, extra mode columns, missing/duplicate iteration 400, nonfinite/out-of-range shares, sum error above 1e-6 or expected-value disagreement above 1e-10 cause failure. Extra modes are rejected rather than silently dropped. Trips are structurally checked, with CSV preferred over gzip; no trip indicators are calculated during search. Reference configuration XML is structurally inspected without extracting reference parameter values. Optional files are recorded as unavailable without preventing calibration.

Manifest columns are file name, relative file path, size, SHA-256, required/optional status and validation status. Reference failure produces `OBSERVED_DATA_VALIDATION_FAILED` and zero counted/physical evaluations. `--prepare` failures go into a timestamped validation-failure directory; repetition failures go into that repetition's directory. No replacement data is generated.

## Algorithm and failure semantics

Each repetition uses one `java.util.Random` seeded 101 through 109, never reseeded. No reference configuration values, trip statistics, recovery errors or acceptance conditions enter its random operations or ranking.

1. Generate a 5-by-6 randomized LHS, independently shuffle each dimension, then shuffle evaluation order. Validate strata, distinctness and bounds; save before evaluation.
2. Evaluate the five initial individuals. Rank finite KL first, then infinity/invalid; ties prefer smaller evaluation ID.
3. Freeze the best three parents. Uniform sampling of ordered distinct pairs gives each of the six possible ordered pairs equal probability. Perform exactly three mating events, each with a uniform crossover point 1–5. Retain both children from the first two events; discard one of the final two with equal probability before mutation.
4. Independently test each retained gene for Gaussian mutation at probability 0.15, with constant sigma `0.033 * (upper-lower)`. Check every gene once; uniformly resample only violated genes. Nonfinite genes terminate as implementation errors.
5. Compare against all submitted candidates, including failures, and finalized siblings. Repair duplicates by uniformly choosing one gene and uniformly resampling it, up to 100 attempts inclusive. No cached fitness or replacement candidates are used.
6. Finalize **all five** offspring before their sequential evaluations. After all finish, retain the best five of parents plus offspring. Repeat for seven generations.
7. Select the lowest finite KL from all counted evaluations. Strict improvement updates best-so-far; ties retain the earlier evaluation. Acceptance never stops search. Completed repetitions have 40 counted evaluations, 35 retained offspring and 210 mutation tests/boundary checks.

KL is `sum(p_observed * ln(p_observed / p_simulated))`. Observed zero contributes zero. Positive observed probability against simulated zero gives infinity, with no smoothing. Negative KL is clamped only within 1e-12, otherwise invalid. Monitoring records `KL <= 0.015`, all absolute mode errors `<= 0.02`, and their conjunction separately.

Confirmed invalid calibration outputs and parameter-related failures count with infinity; valid infinite KL has its own status. External technical failures retry identical parameters/evaluation ID/MATSim seed, with no GA random draws and at most three physical attempts. Physical attempts and counted evaluations are distinct. Exhausted external retries, unknown failures and mapping errors stop the repetition as incomplete. No finite current individual stops with `NO_VALID_POPULATION`.

The adapter conservatively recognizes process-start IO errors and filesystem exceptions as external failures. It deliberately does **not** infer candidate-related failure from an arbitrary MATSim exception. No existing project-specific confirmed parameter-failure taxonomy was found; unknown runtime errors stop for diagnosis. The orchestration supports confirmed parameter failures and tests their counting behavior. Additional classifications require evidence from an actual failure, not broad exception-message guesses.

## Files and diagnostics

Each repetition has its own `ga_results/repetition_01/` ... `repetition_09/`. Existing repetition directories are rejected, including incomplete ones. There is no automatic resume or deletion.

| File | Contents |
| --- | --- |
| run_settings.properties | Full validated experiment and seed settings |
| observed_data_manifest.csv | Validated reference checksums and optional availability |
| initial_lhs_samples.csv | Exact initial parameters in evaluation order |
| simulation_history.csv | IDs/generation, parameters, shares/errors, KL, separate acceptance flags, status/reason, archive, archival issues and evaluation runtime |
| execution_attempts.csv | Every physical attempt, status, duration and output path |
| offspring_history.csv | Parent IDs, crossover/mating/child identity, mutation deltas, boundary repairs, duplicate-attempt count, final parameters and survivor status |
| population_history.csv | Five retained members after generation 0 and each completed update |
| generation_summary.csv | Finite fitness statistics, diagnostics and wall time; incomplete generation rows leave population statistics empty |
| best_so_far_history.csv | Best ID/parameters/KL after each counted evaluation |
| accepted_samples.csv | All accepted evaluations |
| best_parameters.csv | Best ID/parameters/KL and its archive, even if evaluated early |
| final_population.csv | Last completed synchronous population |
| run_summary.csv | Completion/error, counted/physical budgets, acceptance/failures, first acceptance, best result, runtimes and diagnostic totals |
| calibration.log | Execution status, warnings and reasons |
| configuration_validation/ | Mapping round trips and documented base differences |

Attempts live under `evaluations/evaluation_NNN/attempt_NN/`. Successful verified attempts retain generated config, compressed `execution.log.gz`, status/runtime records and a compact `output/` directory. `retained_outputs.csv` records retained file sizes and SHA-256 hashes; `retention_report.properties` records before/after output bytes and deletion counts. Auxiliary missing trip outputs do not change valid fitness. Finalization does not rerun MATSim. CSV files are closed after each record; offspring records are saved before simulations and refreshed after synchronous survivor selection. `PENDING` survivor states identify interrupted generations.

The compact output directory retains `modestats.csv`, `output_config.xml`, and the **complete final** `output_trips.csv.gz`; also `traveldistancestats.csv`, `scorestats.csv`, and the small warnings/errors log when available. Small statistics CSVs keep their full iteration history, including iteration 400. This supports final mode shares, travel-time/distance comparisons and future mode-share-by-distance analysis using the original trip-level columns.

After the worker has exited and required files are validated, cleanup removes `ITERS/`, temporary directories, intermediate/default graphs, redundant trip formats, plans/events and duplicated network/facilities/vehicle/person/leg/activity outputs. It touches only that attempt's output tree; paths are resolved and links/junctions rejected before deletion. Reference and original scenario data are never cleanup targets. Failed attempts or missing/invalid required files are not pruned automatically, so their diagnostic data is preserved. No claims are made that peak runtime disk usage equals the final compact archive size.

Diagnostics count mutated genes/offspring, boundary violations/repaired offspring and duplicate offspring/attempts/successful repairs. Rates use actual processed genes/offspring for incomplete runs; undefined denominators are empty. Initial LHS and discarded children do not enter these denominators. Duplicate repair is separate from Gaussian mutation and boundary repair. Attempt duration includes process startup, MATSim and archival conversion. Actual `Controler.run()` duration is recorded separately in `matsim_runtime_seconds.txt`; reports distinguish measured MATSim time, total attempt time, missing-timing count and calibration wall time. Missing timings are left unavailable, not estimated.

Post-analysis reads the evaluation ID and archive from `best_parameters.csv`. It compares mode shares and then extracts the six reference values for parameter recovery. It records input archive paths, optional-file availability, required archive completeness and its own runtime. Trip filtering/weighting, time interpretation, distance choice and distance bins have not been specified: trip indicators are **deferred**, with the unresolved conventions recorded. No definitions are invented, no parameters are changed and no simulation is run. Calibration completion and analysis/archive completeness are reported separately.

## Build and validation (no production simulations)

Requires JDK 25 and Maven. From the repository root, with working Maven on PATH:

```powershell
mvn "-Dtest=org.matsim.ga.*Test" package
java -cp matsim-example-project-0.0.1-SNAPSHOT.jar org.matsim.ga.RunGa --prepare calibration
```

On this workstation `mvnw.cmd` has a path-with-spaces startup problem and PATH selects Java 21. The installed tools can be invoked explicitly:

```powershell
$env:JAVA_HOME = "$env:USERPROFILE\.jdks\openjdk-25.0.2"
$maven = "$env:USERPROFILE\.m2\wrapper\dists\apache-maven-3.9.8-bin\4fnp1ql35bgk2a0p7m31ovbgb0\apache-maven-3.9.8\bin\mvn.cmd"
$java = "$env:JAVA_HOME\bin\java.exe"
& $maven '-Dtest=org.matsim.ga.*Test' package
& $java -cp matsim-example-project-0.0.1-SNAPSHOT.jar org.matsim.ga.RunGa --prepare calibration
```

The targeted suite includes mock objectives, configuration/manifest/archive tests, a real three-person MATSim fixture running iterations 0–400, and loading actual Sioux Falls inputs without running its controller. It does not execute production calibration. It intentionally excludes the unrelated pre-existing example integration test. See `GA_REVIEW.md` for the reviewed requirements, fixes, evidence and outstanding validation limits.

## Production commands — require explicit user authorization

After successful package/prepare and explicit authorization, from the repository root with `$java` defined above:

```powershell
& $java -cp matsim-example-project-0.0.1-SNAPSHOT.jar org.matsim.ga.RunGa --run calibration/ga_1.properties
& $java -cp matsim-example-project-0.0.1-SNAPSHOT.jar org.matsim.ga.RunGa --run calibration/ga_2.properties
& $java -cp matsim-example-project-0.0.1-SNAPSHOT.jar org.matsim.ga.RunGa --run calibration/ga_3.properties
& $java -cp matsim-example-project-0.0.1-SNAPSHOT.jar org.matsim.ga.RunGa --run calibration/ga_4.properties
& $java -cp matsim-example-project-0.0.1-SNAPSHOT.jar org.matsim.ga.RunGa --run calibration/ga_5.properties
& $java -cp matsim-example-project-0.0.1-SNAPSHOT.jar org.matsim.ga.RunGa --run calibration/ga_6.properties
& $java -cp matsim-example-project-0.0.1-SNAPSHOT.jar org.matsim.ga.RunGa --run calibration/ga_7.properties
& $java -cp matsim-example-project-0.0.1-SNAPSHOT.jar org.matsim.ga.RunGa --run calibration/ga_8.properties
& $java -cp matsim-example-project-0.0.1-SNAPSHOT.jar org.matsim.ga.RunGa --run calibration/ga_9.properties
```

Alternatively, `--all calibration` runs all nine sequentially and stops if a repetition fails. Do not use it after running individual repetitions: existing result directories are intentionally refused. Each completed repetition uses 40 simulations; the planned total is 360 counted evaluations plus possible technical retry attempts.

## Four figures for one selected repetition

After results are complete, select the repetition to plot (example: repetition 3):

```powershell
& $java -cp matsim-example-project-0.0.1-SNAPSHOT.jar org.matsim.ga.RunGa --plot calibration/ga_3.properties
```

This reads existing results only; it does not launch MATSim or change calibration. It produces exactly four 1600-by-950 PNGs in `ga_results/repetition_03/figures/`:

| Figure | Content |
| --- | --- |
| car_mode_share.png | All 40 candidate car shares versus the observed iteration-400 share |
| pt_mode_share.png | All 40 candidate pt shares versus the observed iteration-400 share |
| walk_mode_share.png | All 40 candidate walk shares versus the observed iteration-400 share |
| kl_divergence.png | Candidate KL and best-so-far KL across counted evaluations 1–40 |

The orange diamond identifies the final calibrated parameter set using its stored best evaluation ID, even when it occurred early. Mode charts use percentage axes and an observed horizontal dashed line. Invalid-output evaluations produce gaps. Valid zero mode shares remain visible; infinite KL is a gap only on the KL chart, with its evaluation ID explicitly listed. No infinity is replaced by an arbitrary finite height. The six parameters corresponding to each point remain available in `simulation_history.csv`.

Plotting requires a completed 40-evaluation repetition, matching reference manifests, consistent history KL and best parameters/archive. It refuses incomplete results or an existing `figures/` directory. `plot_metadata.properties` records the selected repetition, best ID, source checksums and plotting runtime. Results from different repetitions are not combined. No repetition is chosen automatically.

## Methodological references and remaining bibliography work

Numerical settings are literature-informed **experimental choices**, not proven optimal settings for MATSim.

| Method | Reference and attribution status |
| --- | --- |
| LHS | McKay, Beckman & Conover (1979), *A Comparison of Three Methods for Selecting Values of Input Variables in the Analysis of Output from a Computer Code*, [publisher](https://www.tandfonline.com/doi/abs/10.1080/00401706.1979.10489755) |
| Truncation | Jannoud et al. (2022), requested citation: full title/DOI still needed. Jebari & Madiafi (2013), *Selection Methods for Genetic Algorithms*, IJES 3(4), 333–344, [author-hosted paper](https://www.academia.edu/50690398/Selection_Methods_for_Genetic_Algorithms) |
| One-point crossover | Fortin et al. (2012), [DEAP: Evolutionary Algorithms Made Easy](https://www.jmlr.org/papers/v13/fortin12a.html); [DEAP operator documentation](https://deap.readthedocs.io/en/stable/api/tools.html#deap.tools.cxOnePoint) |
| Odd offspring handling | Mitchell (1996), [An Introduction to Genetic Algorithms](https://mitpress.mit.edu/9780262133166/an-introduction-to-genetic-algorithms/), general GA background. The exact final-pair discard rule is the supplied experiment protocol; a supporting page citation was not provided. |
| Gaussian mutation | Deb & Deb (2014), [Analysing mutation schemes for real-parameter genetic algorithms](https://www.inderscience.com/info/inarticle.php?artid=59280). Probability 0.15 and coefficient 0.033 are fixed experiment choices. |
| Uniform boundary resampling | Vlad et al. (2024), requested citation: full title/DOI still needed; exact rule implemented from the supplied specification |
| Duplicate repair | Study-specific single-gene resampling implementation |
| Elitism | Reference not assigned; to be supplied separately. **Not attributed to Vlad et al.** |

Unresolved: full Jannoud/Vlad bibliographic details, exact Mitchell passage for the odd-offspring convention, trip-analysis conventions, and empirical classification of any future unknown MATSim failures. These do not change GA numerical settings. The miniature 401-iteration worker test does not validate production-scale Sioux Falls behavior; production authorization remains separate.

## Verification recorded on 2026-11-26

The original verification below is historical. The subsequent code review expanded validation to **30 passing tests**, including the real miniature worker and actual Sioux Falls input loading. Current evidence and remaining limits are documented in [GA_REVIEW.md](GA_REVIEW.md).

- Maven compilation succeeded with installed OpenJDK 25.0.2 and Maven 3.9.8.
- The targeted `GaTest` suite passed: **22 tests, zero failures/errors/skips**. Report: `target/surefire-reports/org.matsim.ga.GaTest.txt`.
- Maven packaging succeeded after resolving previously uncached test/packaging dependencies. Build log: `target/ga-package.log`. The existing POM emits deprecation and shaded-dependency overlap/module warnings; it was not changed.
- The packaged JAR's `--prepare calibration` succeeded against the real reference dataset and all nine property files. Log: `target/ga-prepare.log`; common manifest: `ga_results/observed_data_manifest.csv`; mapping/configuration report: `ga_results/validation_1795668326923/`.
- Both optional observed statistics files are absent and recorded `UNAVAILABLE`.
- No production MATSim simulations were launched. Counted production budget: **0 / 360**.
