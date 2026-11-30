# Initial data

This folder holds the completed MATSim run used as the starting point for MATSim MCMC. It is separate from the observed data in `reference_data/`.

Place these files directly in this folder, all from the same run:

- `output_config.xml`: the config used for the initial run, including its six scoring parameters and random seed.
- `modestats.csv`: mode shares for all iterations, including the final iteration. The columns must be `iteration`, `car`, `pt`, and `walk`.
- `output_trips.csv`, `output_trips.csv.gz`, or `output_trips.csv.zst`: the complete trip output. Keep only one version. It must include `main_mode`, `traveled_distance`, and `trav_time`.

File names with a MATSim run ID prefix, such as `run1.output_config.xml`, are also supported. Keep only one file for each required output.

Set the initial parameter values in `calibration/calibration.properties.example`, or in your copy of that file:

- `waitingPt.initial`
- `constant.car.initial`
- `marginalUtilityOfTraveling_util_hr.car.initial`
- `marginalUtilityOfTraveling_util_hr.pt.initial`
- `constant.pt.initial`
- `marginalUtilityOfTraveling_util_hr.walk.initial`

These values must match `output_config.xml` and stay within the configured bounds. Set `matsimSeed` to the seed used for that run. The final iteration and innovation cutoff must match `baseConfig`.

The config path is `initialOutputDirectory=../initial_data`, relative to the properties file in `calibration/`. MCMC reads this completed run as evaluation 1. It must pass KL <= 0.015 against the observed mode shares before the chain can continue. Source files in this folder are not changed.

RF MCMC does not need these files. It predicts the initial mode shares from the configured initial parameters.
