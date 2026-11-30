# RF model package

This folder contains the files needed for RF prediction:

- lib/random-forest-surrogate-1.0.0.jar: Java classes that load the model and predict mode shares.
- model/final_forest.ser: the trained Random Forest model.
- metadata/calibration_contract.properties: observed mode shares and the KL definition required by the model loader.

Keep the JAR, model, and contract together. Java serialization needs the model classes in this JAR.

Rejection draws the parameter sets. RF predicts the car, pt, and walk shares for each set. The project applies the Rejection acceptance rules: KL <= 0.015 and an absolute share difference <= 0.02 for each mode.

Search bounds, sampling seed, and output path are in ../calibration/random_forest.properties. This folder is read-only during a run. It does not receive run results.

Start the workflow from the project root using the command in ../README.md.
