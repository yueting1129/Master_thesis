package org.matsim.project;

import org.matsim.api.core.v01.Id;
import org.matsim.api.core.v01.Scenario;
import org.matsim.api.core.v01.population.Person;
import org.matsim.api.core.v01.population.Population;
import org.matsim.core.config.ConfigUtils;
import org.matsim.core.population.io.PopulationReader;
import org.matsim.core.population.io.PopulationWriter;
import org.matsim.core.scenario.ScenarioUtils;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Random;
import java.util.Set;

public final class SampleSiouxFallsPopulation {
	private static final double SAMPLE_FRACTION = 0.05;
	private static final long RANDOM_SEED = 4711L;
	private static final Path INPUT = Path.of("scenarios", "siouxfalls-2014", "Siouxfalls_population.xml.gz");
	private static final Path OUTPUT = Path.of("scenarios", "siouxfalls-2014", "Siouxfalls_population_5pct.xml.gz");

	private SampleSiouxFallsPopulation() {
	}

	public static void main(String[] args) {
		Scenario scenario = ScenarioUtils.createScenario(ConfigUtils.createConfig());
		new PopulationReader(scenario).readFile(INPUT.toString());
		Population population = scenario.getPopulation();

		int originalPersonCount = population.getPersons().size();
		int sampleSize = (int) Math.round(originalPersonCount * SAMPLE_FRACTION);
		ArrayList<Id<Person>> personIds = new ArrayList<>(population.getPersons().keySet());
		Collections.shuffle(personIds, new Random(RANDOM_SEED));
		Set<Id<Person>> selectedPersonIds = new HashSet<>(personIds.subList(0, sampleSize));

		for (Id<Person> personId : personIds) {
			if (!selectedPersonIds.contains(personId)) {
				population.removePerson(personId);
			}
		}

		new PopulationWriter(population).write(OUTPUT.toString());

		int sampledPersonCount = population.getPersons().size();
		double actualPercentage = originalPersonCount == 0
				? 0.0
				: 100.0 * sampledPersonCount / originalPersonCount;
		System.out.println("Original number of persons: " + originalPersonCount);
		System.out.println("Sampled number of persons: " + sampledPersonCount);
		System.out.printf(Locale.ROOT, "Actual sampling percentage: %.6f%%%n", actualPercentage);
		System.out.println("Output file path: " + OUTPUT.toAbsolutePath().normalize());
	}
}
