# Calibration
Run org.matsim.project.calibration.ABCMCMC with a calibration properties path using Java 25.
Five fresh Latin hypercube samples cover the configured bounds. The lowest finite KL result initializes the chain even if it exceeds the threshold. All invalid results abort initialization.
Then run 35 MCMC simulation attempts, for 40 total. Out-of-bounds proposals do not consume simulation budget. Failed or rejected attempts retain current state. Accept candidates solely when KL <= 0.015. Deviations and the 2% plot band are diagnostic only. Initialization is excluded from proposal rates. calibrationSeed controls LHS and Gaussian proposals.
Configure bounds, observations, seeds, proposalScale, repetitionId, matsimJar, baseConfig, referenceTrips, outputDirectory and jvmMaxHeap. Fixed initial parameters and initialOutputDirectory are no longer used. Use a new output repetition directory.
