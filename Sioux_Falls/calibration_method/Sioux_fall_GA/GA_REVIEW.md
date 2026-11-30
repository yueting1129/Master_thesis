# GA implementation review and integration validation

Review scope: the supplied ten-section implementation specification. Production calibration is excluded. Test artifacts are separate from `ga_results/repetition_01` through `repetition_09`.

## Findings fixed in this review

| Finding | Fix and verification |
| --- | --- |
| A Maven/IDE dependency classpath exceeds Windows process command limits | Worker arguments now use a Java argument file. Discovered by the first real subprocess integration test; the subsequent real worker completed. |
| Broad `IllegalStateException` classification incorrectly labelled unknown MATSim failures | Added `FailureClassifier`: explicit mapping errors, evidence-bearing parameter errors, filesystem failures and otherwise unclassified errors. Wrapped causes are traversed safely. |
| Parent accepted any status marker when process exit was zero | Exact status parsing, nonzero-exit/SUCCESS contradiction detection, missing/unknown marker rejection, and explicit parameter-failure support. |
| Effective parameter checking depended entirely on worker behavior | Parent independently validates effective configuration structure and all six parameter mappings/fixed simulation settings before accepting outputs. |
| Optional facilities/transit inputs were dereferenced unconditionally | Resolve optional URLs only when present. Enables valid minimal test scenarios without changing required Sioux Falls inputs. |
| Post-analysis could use reference files changed after search began or an archive with different parameters | Recheck original required hashes, validate selected-row schema/uniqueness, and verify selected parameters against archived effective configuration before analysis. |
| Manifest writing could append to an existing file | Exclusive creation; existing common manifests are verified, not replaced. Header order is validated because rows use positional fields. |
| Lexical output/reference separation missed filesystem aliases | Validate resolved physical paths in addition to lexical paths. |
| Configuration preflight failures did not leave an explicit zero-budget summary | Record `CONFIGURATION_VALIDATION_FAILED`; common-manifest mismatch records `OBSERVED_DATA_VALIDATION_FAILED`. |
| A duplicate-repair failure could lose finalized siblings' records | Persist each finalized child immediately. All five must still finish generation before any simulation starts. |
| Total process duration was labelled MATSim duration | Worker records actual `Controler.run()` duration, including unsuccessful runs via `finally`. Reports now separate attempt wall time, measured MATSim time, missing-timing count, calibration wall time and post-analysis time. Unmeasured durations are not invented. |

## Requirement coverage

| Specification | Evidence / limit |
| --- | --- |
| 1. Six ordered real genes and bounds | Strict configuration validation, immutable genes, exact double serialization, lower/upper/interior mapping round trips. No pre-existing calibration module found. |
| 2. Read-only observed target and checksums | File-only reads, Windows read-only attributes, iteration-400 validation, required/optional manifest, checksum mismatch tests, zero-budget entry-point failure test, reference recheck before post-analysis. File attributes do not replace OS access controls. |
| 3. Fresh MATSim settings per evaluation | Separate JVM and fresh base configuration per attempt. Real miniature worker runs iterations 0–400 with seed 4711 and eight QSim threads; generated/effective parameters and gzip trips checked. Actual Sioux Falls inputs are loaded in a separate test without running its controller. |
| 4. KL-only objective and monitoring acceptance | Formula, direction, zero probabilities, finite distributions, ties, infinity status and acceptance tests. Acceptance at the beginning does not shorten the budget. |
| 5–6. Fixed GA and operations | LHS strata, ordered distinct pairs, one-point crossover, final-pair discard, independent Gaussian mutation, selective uniform boundary repair, signed-zero duplicates, inclusive 100th repair, synchronous elitism tests. |
| 7. Failures / best-so-far | Confirmed failures count, valid infinity is distinct, exact technical retry parameters/IDs, three-attempt cap, unclassified failures stop, no-finite-population stop, early-best archive selected. No arbitrary real MATSim error is claimed to be parameter-caused. |
| 8. Nine repetitions | Nine mock repetitions use seeds 101–109 and complete 40 evaluations each; trajectories are distinct and archived. These 360 mock calls are not production simulations. |
| 9. Records and diagnostics | History/report CSV widths checked; five children saved before evaluation; counters and denominators tested; attempts, archives and runtimes separate. Best evaluation 2 is used in post-analysis despite 40 evaluations completing. |
| 10. Build, tests, documentation | Nine property files, main implementation, unit/integration tests, `GA.md`, this review, exact build/launch commands. Production runs remain unstarted. |

## Reproduce validation

From the repository root using JDK 25 and Maven (explicit workstation tool paths are in `GA.md`):

```powershell
& $maven '-Dtest=org.matsim.ga.*Test' package
& $java -cp matsim-example-project-0.0.1-SNAPSHOT.jar org.matsim.ga.RunGa --prepare calibration
```

The test suite now includes a real **three-person fixture**, with car, teleported pt and walk, a three-link network, a 300-second QSim day and iterations 0–400. It is a worker/IO smoke test, not validation of Sioux Falls transit operations or calibration quality. Test records persist under `target/ga-integration/`. Unsuccessful trial fixtures are retained for diagnosis, with unique directories. One initial trial did not start a JVM because of the Windows command-length defect.

`GaTest` covers pure algorithm and failure-counting behavior. `GaIntegrationTest` covers subprocess execution, archive parsing, nine mock histories with post-analysis, preflight failure and loading real Sioux Falls inputs. The pre-existing unrelated example integration test is not included by the targeted command.

## Outstanding items — explicitly not claimed complete

1. **Production-scale end-to-end validation is not performed.** No actual Sioux Falls 401-iteration candidate, full 40-evaluation real repetition or nine-repetition production experiment has been run. Runtime, memory/disk demand, transit behavior and real convergence/parameter recovery at that scale remain unverified. These require a separately authorized production validation scope.
2. **Trip-level comparisons are deferred by the specification's undefined-convention rule.** Distance bins, distance field, time interpretation, filtering and weighting are not defined. Current post-analysis compares mode shares and reference parameter recovery and preserves trip data. It does not claim to have computed travel-time/distance distributions or mode-by-distance comparisons. No invented defaults enter the GA.
3. **Real parameter-failure taxonomy needs actual evidence.** Explicit typed parameter failures are handled and tested. There is no verified project-specific set of MATSim exception signatures proving a failure is caused by one of these six in-bounds parameters. Unknown exceptions terminate, as specified; the code does not guess a classification from broad exception types or messages. External launch/filesystem and mapping failures have tested classifications.
4. **Bibliography needs precise source identification.** Full Jannoud et al. (2022) and Vlad et al. (2024) citations and a passage for the exact Mitchell odd-offspring rule remain unresolved. These names are marked as requested references, not fabricated citations. Elitism has no assigned reference and is not attributed to Vlad.
5. **The unrelated original integration test is not validated here.** The report is for the GA-targeted Maven suite, not a claim that every pre-existing repository test passed.

No item above is used to alter bounds, stochastic rules, fitness, acceptance, budgets or simulation settings. No production authorization is implied by running this validation suite.

## Subsequent storage-reduction request

The later user request supersedes full MATSim-output retention. `OutputRetention` keeps final trips (lossless gzip), mode statistics, effective configuration and optional small score/distance statistics, together with a compressed execution log and retention hashes. It removes intermediate output only after the worker exits and required files pass validation. Output-only intervals now suppress periodic events/plans/snapshots/graphs; these changes do not change the scientific GA or MATSim settings. Failed/invalid archives are preserved for diagnosis. The real miniature-worker integration test verifies the compact archive, not a full untouched output directory.

Storage regression evidence: the GA-targeted suite passed **38 tests, zero failures/errors/skips**. This includes four retention tests (lossless trip/log compression, required-file failure protection, failed/reference-path protection and output-frequency settings), the real miniature MATSim worker, nine mock repetitions, and figure generation. Log: `target/ga-retention-build.log`. The miniature fixture's `output/` directory decreased from 7,114,582 to 117,138 bytes; this is a test-fixture measurement, not a production storage estimate, and excludes the compressed execution log outside `output/`.

## Final regression evidence (2026-11-26)

- `GaTest`: **25 passed**, zero failures/errors/skips.
- `GaIntegrationTest`: **5 passed**, zero failures/errors/skips. Total: **30 passed**.
- Actual Sioux Falls input loading: **84,110 persons, 334 links, 10 transit lines**. No production controller constructed or executed.
- The real miniature worker completed iterations 0–400 and retained generated/effective configuration, execution log, mode statistics and gzip trips. Actual MATSim duration was positive and verified.
- Nine independent mock calibrations completed **360 mock evaluations**, selected archived evaluation 2 for post-analysis, verified all report CSV widths and left the actual observed dataset's required SHA-256 hashes unchanged.
- Evidence: `target/surefire-reports/org.matsim.ga.GaTest.txt`, `target/surefire-reports/org.matsim.ga.GaIntegrationTest.txt`, `target/ga-review-build.log`, and uniquely named fixture directories in `target/ga-integration/`.
- Production calibration budget consumed remains **0 / 360**. Test-fixture simulation runs are explicitly separate.
- Final Maven `package` completed with `BUILD SUCCESS`. The packaged JAR's zero-budget `--prepare calibration` passed; log: `target/ga-review-prepare.log`, mapping report: `ga_results/validation_1795669292873/`. The common reference manifest was verified without replacement. Existing inherited shaded-dependency warnings remain; no new production dependency was added.
