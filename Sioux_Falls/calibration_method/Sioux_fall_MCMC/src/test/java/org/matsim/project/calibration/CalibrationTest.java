package org.matsim.project.calibration;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.matsim.core.config.ConfigUtils;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class CalibrationTest {
    @TempDir Path temp;
    @Test void compactControllerWritesCompleteTripsWithoutScenarioDumps() throws Exception {
        var config=ConfigUtils.loadConfig("scenarios/equil/config-2026.xml");
        config.network().setInputFile(Path.of("scenarios/equil/network.xml").toAbsolutePath().toString());
        config.plans().setInputFile(Path.of("scenarios/equil/plans100.xml").toAbsolutePath().toString());
        config.controller().setLastIteration(0);
        for(String mode:List.of("car","pt","walk")) config.scoring().getOrCreateModeParams(mode);
        Path base=temp.resolve("smoke.xml"),output=temp.resolve("raw");
        new org.matsim.core.config.ConfigWriter(config).write(base.toString());
        MATSimRunner.main(new String[]{base.toString(),output.toString(),"456","0","0","0","0","0","0"});
        OutputReader.validateTrips(OutputReader.trips(output),';');
        assertTrue(Files.exists(output.resolve("output_config.xml")));
        assertTrue(Files.exists(output.resolve("scorestats.csv")));
        try(var files=Files.list(output)) {
            assertFalse(files.anyMatch(p->p.getFileName().toString().matches("output_(plans|network|vehicles|legs).*")));
        }
    }
    @Test void distanceBinsKeepBoundariesAndOriginalTripColumns() throws Exception {
        Path trips=temp.resolve("output_trips.csv"),summary=temp.resolve("distance.csv");
        String original="main_mode;traveled_distance;trav_time;extra\ncar;999;1;keep\npt;1000;2;all\nwalk;1000;3;columns\ncar;20000;4;yes\n";
        Files.writeString(trips,original);
        OutputReader.summarizeTrips(trips,';',summary);
        assertEquals(original,Files.readString(trips));
        try(var reader=Files.newBufferedReader(summary); var csv=org.apache.commons.csv.CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).build().parse(reader)) {
            for(var row:csv) if(row.get("lowerMetresInclusive").equals("1000.0") && row.get("mode").equals("pt")) {
                assertEquals("1",row.get("trips")); assertEquals("2",row.get("binTrips")); assertEquals("0.5",row.get("share"));
            }
        }
    }
    @Test void plotsPreserveMissingAndInfiniteResults() throws Exception {
        Path preview=Files.createDirectories(Path.of("target/calibration-plot-preview"));
        StringBuilder csv=new StringBuilder("simulationId,car,pt,walk,candidateKL\n");
        for(int i=1;i<=40;i++) {
            if(i==7) csv.append("7,,,,\n");
            else if(i==15) csv.append("15,0,.7,.3,Infinity\n");
            else csv.append(i).append(",").append(.5+.01*Math.sin(i)).append(",").append(.3-.01*Math.sin(i)).append(",.2,").append(.0001+i*.00004).append('\n');
        }
        Files.writeString(preview.resolve("simulation_history.csv"),csv);
        var points=CalibrationPlots.read(preview.resolve("simulation_history.csv"));
        assertEquals(40,points.size()); assertNull(points.get(6).car());
        assertEquals(Double.POSITIVE_INFINITY,points.get(14).kl());
        Path reference=Files.createDirectories(preview.resolve("reference"));
        Path first=Files.createDirectories(preview.resolve("simulation-001"));
        String distances="lowerMetresInclusive,upperMetresExclusive,mode,trips,binTrips,share\n0.0,1000.0,car,1,2,0.5\n0.0,1000.0,pt,1,2,0.5\n1000.0,2000.0,car,0,0,\n";
        Files.writeString(reference.resolve("mode_share_by_distance.csv"),distances);
        Files.writeString(first.resolve("mode_share_by_distance.csv"),distances);
        CalibrationPlots.generate(preview,new CalibrationMetrics.Shares(.5,.3,.2),"test-fixture");
        assertTrue(Files.size(first.resolve("output_figure/mode_share_by_distance.png"))>1000);
        for(String file:List.of("car_mode_share.png","pt_mode_share.png","walk_mode_share.png","kl_divergence.png")) {
            var image=javax.imageio.ImageIO.read(preview.resolve("plots").resolve(file).toFile());
            assertNotNull(image); assertEquals(1200,image.getWidth()); assertEquals(700,image.getHeight());
        }
    }
    CalibrationConfig config() throws Exception {
        Path stub=temp.resolve("stub"); Files.writeString(stub,"main_mode;traveled_distance;trav_time\ncar;100;00:01:00\n");
        Properties p=new Properties();
        for(String key:CalibrationConfig.PARAMETERS) { p.setProperty(key+".lower","-1"); p.setProperty(key+".upper","1"); p.setProperty(key+".initial","0"); }
        p.setProperty("repetitionId","test"); p.setProperty("calibrationSeed","123"); p.setProperty("matsimSeed","456"); p.setProperty("proposalScale","0.1");
        p.setProperty("observed.car","0.5"); p.setProperty("observed.pt","0.3"); p.setProperty("observed.walk","0.2");
        for(String key:List.of("matsimJar","baseConfig","javaExecutable","referenceTrips")) p.setProperty(key,"stub");
        p.setProperty("jvmMaxHeap","1g"); p.setProperty("outputDirectory","runs");
        Path initial=Files.createDirectories(temp.resolve("initial"));
        var initialConfig=ConfigUtils.createConfig();
        for(String mode:List.of("car","pt","walk")) initialConfig.scoring().getOrCreateModeParams(mode);
        initialConfig.controller().setLastIteration(0);
        MATSimRunner.configure(initialConfig,new double[6],456,initial);
        Path base=temp.resolve("base.xml"); new org.matsim.core.config.ConfigWriter(initialConfig).write(base.toString());
        new org.matsim.core.config.ConfigWriter(initialConfig).write(initial.resolve("output_config.xml").toString());
        Files.writeString(initial.resolve("modestats.csv"),"iteration;car;pt;walk\n0;0.5;0.3;0.2\n");
        Files.copy(stub,initial.resolve("output_trips.csv"),StandardCopyOption.REPLACE_EXISTING);
        p.setProperty("baseConfig",base.toString()); p.setProperty("initialOutputDirectory",initial.toString());
        Path file=temp.resolve("test.properties"); try(var writer=Files.newBufferedWriter(file)) { p.store(writer,""); } return new CalibrationConfig(file);
    }
    @Test void rfChainsEvaluate360CandidatesAndKeepBestRejectedOrAccepted() throws Exception {
        CalibrationConfig c=config();
        int[] calls={0};
        var run=new RandomForestCalibration(c,(id,x)->{
            calls[0]++;
            // Initial state accepted, subsequent candidates rejected; proposals must keep starting at initial.
            var shares=calls[0]%40==1 ? c.observed : new CalibrationMetrics.Shares(.9,.05,.05);
            return new ABCMCMC.Attempt(shares,0,"SUCCESS","",null);
        });
        var history=new java.io.StringWriter(); var chain=new java.io.StringWriter();
        try(var h=new java.io.BufferedWriter(history); var ch=new java.io.BufferedWriter(chain)) {
            for(int repetition=1;repetition<=9;repetition++) {
                var selection=run.search(repetition,h,ch);
                assertEquals(1,selection.best().id());
                assertEquals(0,selection.best().evaluation().kl());
                assertArrayEquals(c.initial,selection.best().parameters());
            }
        }
        assertEquals(360,calls[0]);
        assertEquals(360,history.toString().lines().count());
        assertThrows(IllegalArgumentException.class,()->new CalibrationMetrics.Shares(.5,.3,.20000001));
        assertDoesNotThrow(()->new CalibrationMetrics.Shares(.5,.3,.20000001,2e-8));
    }
    @Test void rfPackageUsesSharedContractAndPredictsWithoutNormalization() throws Exception {
        String model=System.getProperty("rfPackage");
        org.junit.jupiter.api.Assumptions.assumeTrue(model!=null,"Optional real model package");
        var observed=new CalibrationMetrics.Shares(.39394840090357863,.39007252407561527,.2159790750208061);
        try(var forest=new RandomForestRunner(Path.of(model),observed)) {
            var result=forest.run(1,new double[]{-.19,-.572,-.1,-.19,-.134,-1.15});
            assertEquals("SUCCESS",result.status());
            assertTrue(Double.isFinite(CalibrationMetrics.evaluate(observed,result.shares()).kl()));
        }
        assertThrows(IllegalArgumentException.class,()->new RandomForestRunner(Path.of(model),new CalibrationMetrics.Shares(.5,.3,.2)));
    }
    @Test void metrics() {
        var p=new CalibrationMetrics.Shares(.5,.3,.2);
        assertEquals(0,CalibrationMetrics.evaluate(p,p).kl());
        var q=new CalibrationMetrics.Shares(.51,.29,.2);
        assertEquals(.5*Math.log(.5/.51)+.3*Math.log(.3/.29),CalibrationMetrics.evaluate(p,q).kl(),1e-15);
        assertTrue(CalibrationMetrics.evaluate(p,q).accepted());
        assertEquals(Double.POSITIVE_INFINITY,CalibrationMetrics.evaluate(p,new CalibrationMetrics.Shares(0,.8,.2)).kl());
        assertEquals(0,CalibrationMetrics.evaluate(new CalibrationMetrics.Shares(0,1,0),new CalibrationMetrics.Shares(0,1,0)).kl());
        assertThrows(IllegalArgumentException.class,()->new CalibrationMetrics.Shares(.5,.3,.3));
        assertThrows(IllegalArgumentException.class,()->new CalibrationMetrics.Shares(Double.NaN,0,1));
        assertFalse(new CalibrationMetrics.Evaluation(p,.0150001,0,0,0).accepted());
        assertTrue(new CalibrationMetrics.Evaluation(p,.001,.021,0,0).accepted());
        assertTrue(new CalibrationMetrics.Evaluation(p,.015,.2,.2,.2).accepted());
        assertTrue(Double.isFinite(CalibrationMetrics.evaluate(new CalibrationMetrics.Shares(1,0,0),new CalibrationMetrics.Shares(Double.MIN_VALUE,1,0)).kl()));
    }
    @Test void ambiguousAndEmptyTripsAreRejected() throws Exception {
        Files.writeString(temp.resolve("output_trips.csv"),"main_mode;traveled_distance;trav_time\n");
        assertThrows(Exception.class,()->OutputReader.validateTrips(temp.resolve("output_trips.csv"),';'));
        Files.writeString(temp.resolve("output_trips.csv.gz"),"duplicate");
        assertThrows(Exception.class,()->OutputReader.trips(temp));
    }
    CalibrationConfig executionConfig(String executable,String heap) throws Exception {
        var original=config();
        if(executable==null) original.properties.remove("javaExecutable");
        else original.properties.setProperty("javaExecutable",executable);
        original.properties.setProperty("jvmMaxHeap",heap);
        try(var writer=Files.newBufferedWriter(temp.resolve("test.properties"))) { original.properties.store(writer,""); }
        return new CalibrationConfig(temp.resolve("test.properties"));
    }
    @Test void defaultJavaAndAutoHeap() throws Exception {
        var c=executionConfig(null,"auto");
        var command=MATSimRunner.command(c,temp.resolve("output with spaces"),c.initial);
        assertEquals("java",command.getFirst()); assertTrue(c.jvmArguments().isEmpty());
        assertFalse(command.stream().anyMatch(s->s.startsWith("-Xmx")));
        assertEquals("-cp",command.get(1));
        assertEquals("456",command.get(6));
        assertEquals(13,command.size());
        try(var results=new ResultManager(c,';',0)) {
            Properties saved=new Properties();
            try(var reader=Files.newBufferedReader(c.output.resolve("calibration_config.properties"))) { saved.load(reader); }
            assertEquals("java",saved.getProperty("javaExecutable"));
            assertEquals("auto",saved.getProperty("jvmMaxHeap"));
            assertEquals("0",saved.getProperty("jvmArgument.count"));
        }
    }
    @Test void manualHeapAbsoluteExecutableAndArgumentAudit() throws Exception {
        Path executable=temp.resolve("Java with spaces.exe"); Files.writeString(executable,"test fixture");
        for(String heap:List.of("6g","12g")) {
            var c=executionConfig(executable.toString(),heap);
            var command=MATSimRunner.command(c,temp.resolve("raw"),c.initial);
            assertEquals(executable.toString(),command.getFirst());
            assertEquals("-Xmx"+heap,command.get(1));
            assertEquals(1,command.stream().filter(s->s.startsWith("-Xmx")).count());
            Path audit=temp.resolve(heap+".properties"); MATSimRunner.writeArguments(audit,"argument",command);
            Properties saved=new Properties(); try(var reader=Files.newBufferedReader(audit)) { saved.load(reader); }
            assertEquals(Integer.toString(command.size()),saved.getProperty("argument.count"));
            for(int i=0;i<command.size();i++) assertEquals(command.get(i),saved.getProperty("argument."+i));
        }
        assertThrows(IllegalArgumentException.class,()->executionConfig("java","0g"));
        assertThrows(IllegalArgumentException.class,()->executionConfig("java","6g -Dextra=true"));
        assertThrows(IllegalArgumentException.class,()->executionConfig(temp.resolve("missing-java").toString(),"auto"));
    }
    @Test void proposalsAndValidation() throws Exception {
        var c=config(); Random a=new Random(10),b=new Random(10);
        double[] candidate=c.propose(c.initial,a);
        for(int i=0;i<6;i++) assertEquals(.2*b.nextGaussian(),candidate[i]);
        assertTrue(c.inBounds(c.initial)); candidate[2]=2; assertFalse(c.inBounds(candidate));
        candidate[2]=Double.NaN; assertFalse(c.inBounds(candidate));
        Files.writeString(temp.resolve("empty.properties"),"");
        assertThrows(IllegalArgumentException.class,()->new CalibrationConfig(temp.resolve("empty.properties")));
    }
    @Test void worseAcceptedAndBestIndependent() throws Exception {
        var c=config(); var run=new ABCMCMC(c,(id,p)->null);
        var initial=new ABCMCMC.State(1,c.initial,CalibrationMetrics.evaluate(c.observed,c.observed)); run.update(initial);
        var worse=new ABCMCMC.State(2,new double[]{.1,0,0,0,0,0},CalibrationMetrics.evaluate(c.observed,new CalibrationMetrics.Shares(.51,.29,.2))); run.update(worse);
        assertSame(worse,run.current); assertSame(initial,run.best); assertSame(initial,run.bestAccepted);
        var independent=new ABCMCMC(c,(id,p)->null);
        var rejectedBest=new ABCMCMC.State(3,c.initial,new CalibrationMetrics.Evaluation(c.observed,.0001,.021,0,0));
        independent.update(worse); independent.update(rejectedBest);
        assertSame(rejectedBest,independent.current); assertSame(rejectedBest,independent.best); assertSame(rejectedBest,independent.bestAccepted);
    }
    @Test void budgetFailuresRepeatedStatesAndRates() throws Exception {
        var c=config(); Random random=new Random() { int calls; @Override public double nextGaussian() { return calls++<6 ? 100 : 0; } };
        var calls=new ArrayList<Integer>();
        var run=new ABCMCMC(c,(id,p)-> { calls.add(id); assertTrue(id>=2); assertArrayEquals(c.initial,p); return id==2 ? new ABCMCMC.Attempt(null,1,"FAILED","mock failure",null) : new ABCMCMC.Attempt(c.observed,1,"SUCCESS","",null); },random);
        try(var results=new ResultManager(c,';',0)) { run.run(results); }
        assertEquals(40,run.simulations); assertEquals(40,run.proposals); assertEquals(1,run.outOfBounds); assertEquals(38,run.accepted); assertEquals(38,run.evaluated); assertEquals(39,run.successful);
        var history=Files.readAllLines(c.output.resolve("chain_history.csv")); assertEquals(42,history.size()); assertTrue(history.get(2).contains("OUT_OF_BOUNDS")); assertTrue(history.get(3).contains("mock failure"));
        assertEquals(41,Files.readAllLines(c.output.resolve("simulation_history.csv")).size());
        assertEquals(39,calls.size()); assertEquals(39,run.newExecutions); assertEquals(1,run.reusedSimulations);
        assertEquals(2,calls.getFirst()); assertEquals(40,calls.getLast());
        assertTrue(Files.readAllLines(c.output.resolve("simulation_history.csv")).get(1).contains("REUSED_INITIAL"));
        assertTrue(Files.exists(c.initialOutput.resolve("output_trips.csv")));
        assertTrue(Files.exists(c.output.resolve("simulation-001/archive/output_trips.csv")));
    }
    @Test void initialFailureStops() throws Exception {
        var c=config(); Files.writeString(c.initialOutput.resolve("modestats.csv"),"iteration;car;pt;walk\n0;.8;.1;.1\n");
        var run=new ABCMCMC(c,(id,p)-> { fail("Initial validation must never launch MATSim"); return null; });
        try(var results=new ResultManager(c,';',0)) { assertThrows(IllegalStateException.class,()->run.run(results)); }
        assertEquals(1,run.simulations); assertEquals(0,run.proposals); assertNull(run.current); assertNotNull(run.best);
        assertEquals(0,run.newExecutions);
    }
    @Test void mismatchedInitialParametersStopWithoutSimulation() throws Exception {
        var c=config();
        var imported=ConfigUtils.loadConfig(c.initialOutput.resolve("output_config.xml").toString());
        imported.scoring().getModes().get("car").setConstant(.1);
        new org.matsim.core.config.ConfigWriter(imported).write(c.initialOutput.resolve("output_config.xml").toString());
        var run=new ABCMCMC(c,(id,p)-> { fail("Import mismatch must not run MATSim"); return null; });
        try(var results=new ResultManager(c,';',0)) { assertThrows(IllegalStateException.class,()->run.run(results)); }
        assertEquals(0,run.newExecutions); assertNull(run.current);
        String history=Files.readString(c.output.resolve("simulation_history.csv"));
        assertTrue(history.contains("INITIAL_IMPORT_FAILED")); assertTrue(history.contains("constant.car"));
    }
    @Test void suppliedInitialOutputPassesReadOnlyValidation() throws Exception {
        Path supplied=Path.of("E:/TUM/Thesis/Sioux falls/simulation_output_400_n=1");
        org.junit.jupiter.api.Assumptions.assumeTrue(Files.isDirectory(supplied),"Local supplied output is optional on other machines");
        Properties p=new Properties();
        try(var reader=Files.newBufferedReader(Path.of("calibration/calibration.properties.example"))) { p.load(reader); }
        p.setProperty("repetitionId","validation"); p.setProperty("calibrationSeed","123");
        p.setProperty("baseConfig",Path.of("scenarios/siouxfalls-2014/config_default.xml").toAbsolutePath().toString());
        p.setProperty("matsimJar",Path.of("matsim-example-project-0.0.1-SNAPSHOT.jar").toAbsolutePath().toString());
        p.setProperty("initialOutputDirectory",supplied.toString());
        p.setProperty("referenceTrips",supplied.resolve("output_trips.csv.zst").toString()); // existence only; no observed-data import
        p.setProperty("outputDirectory",temp.resolve("not-created").toString());
        Path file=temp.resolve("validation.properties"); try(var writer=Files.newBufferedWriter(file)) { p.store(writer,""); }
        var c=new CalibrationConfig(file); var imported=InitialSimulation.read(c);
        assertEquals("REUSED_INITIAL",imported.status(),imported.error());
        assertTrue(CalibrationMetrics.evaluate(c.observed,imported.shares()).accepted());
        assertEquals(.3878611342289858,imported.shares().car());
        assertFalse(Files.exists(c.output));
    }
    @Test void extractionAndVerifiedCleanup() throws Exception {
        Path sim=Files.createDirectory(temp.resolve("sim")),raw=Files.createDirectory(sim.resolve("raw"));
        Files.writeString(raw.resolve("modestats.csv"),"iteration;car;pt;walk\n0;0.4;0.4;0.2\n1;0.5;0.3;0.2\n");
        assertEquals(.5,OutputReader.read(raw.resolve("modestats.csv"),';',1).car());
        assertThrows(Exception.class,()->OutputReader.read(raw.resolve("modestats.csv"),';',2));
        Files.writeString(raw.resolve("output_trips.csv"),"main_mode;traveled_distance;trav_time;wait_time;euclidean_distance\ncar;123;00:01:00;0;100\n");
        Files.writeString(raw.resolve("output_config.xml"),"<config/>"); Files.writeString(sim.resolve("simulation.log"),"finished");
        Files.createDirectory(raw.resolve("ITERS")); Files.writeString(raw.resolve("ITERS/events.xml"),"large");
        OutputManager.archive(sim,';',1);
        assertFalse(Files.exists(raw)); assertTrue(Files.exists(sim.resolve("archive/output_trips.csv")));
        OutputReader.validateTrips(sim.resolve("archive/output_trips.csv"),';');
    }
    @Test void extraModesAndArchiveFailurePreserveRaw() throws Exception {
        Path sim=Files.createDirectory(temp.resolve("sim")),raw=Files.createDirectory(sim.resolve("raw"));
        Files.writeString(raw.resolve("modestats.csv"),"iteration;car;pt;walk;bus\n0;.5;.3;.2;0\n");
        assertThrows(Exception.class,()->OutputReader.read(raw.resolve("modestats.csv"),';',0));
        assertThrows(Exception.class,()->OutputManager.archive(sim,';',0)); assertTrue(Files.exists(raw.resolve("modestats.csv")));
    }
    @Test void zstandardTripsAndUploadedModeStats() throws Exception {
        Path source=temp.resolve("output_trips.csv.zst");
        String csv="main_mode;traveled_distance;trav_time;wait_time;euclidean_distance\npt;100;00:01:00;0;80\n";
        try(var out=new com.github.luben.zstd.ZstdOutputStream(Files.newOutputStream(source))) { out.write(csv.getBytes(java.nio.charset.StandardCharsets.UTF_8)); }
        OutputReader.validateTrips(source,';');
        Path gzip=temp.resolve("output_trips.csv.gz"); OutputManager.copyVerified(source,gzip,true);
        OutputReader.validateTrips(gzip,';');
        try(var reader=OutputReader.reader(gzip)) { assertEquals(csv,reader.lines().collect(java.util.stream.Collectors.joining("\n"))+"\n"); }
        // Optional user-provided fixture is not required on other ECS instances.
        if(Files.exists(Path.of("modestats.csv"))) assertEquals(.39394840090357863,OutputReader.read(Path.of("modestats.csv"),';',400).car());
    }
    @Test void realBaseConfigMappingAndFixedSeed() {
        var base=ConfigUtils.loadConfig("scenarios/siouxfalls-2014/config_default.xml");
        var context=base.getContext(); String network=base.network().getInputFile(); int iterations=base.controller().getLastIteration();
        double[] values={-.3,-.4,-.5,-.6,-.7,-.8};
        MATSimRunner.configure(base,values,789,temp.resolve("first"));
        assertEquals(-.3,base.scoring().getMarginalUtlOfWaitingPt_utils_hr()); assertEquals(-.4,base.scoring().getModes().get("car").getConstant());
        assertEquals(-.5,base.scoring().getModes().get("car").getMarginalUtilityOfTraveling()); assertEquals(-.6,base.scoring().getModes().get("pt").getMarginalUtilityOfTraveling());
        assertEquals(-.7,base.scoring().getModes().get("pt").getConstant()); assertEquals(-.8,base.scoring().getModes().get("walk").getMarginalUtilityOfTraveling());
        assertEquals(789,base.global().getRandomSeed()); MATSimRunner.configure(base,new double[6],789,temp.resolve("second")); assertEquals(789,base.global().getRandomSeed());
        assertEquals(context,base.getContext()); assertEquals(network,base.network().getInputFile()); assertEquals(iterations,base.controller().getLastIteration());
    }
    @Test void controllerAndWrittenConfigUseProposedParameters() throws Exception {
        var settings=config();
        double[][] proposals={{-.19,-.572,-.1,-.19,-.134,-1.15},{-.21,-.6,-.12,-.23,-.16,-1.2}};
        for(int attempt=0;attempt<proposals.length;attempt++) {
            Path output=temp.resolve("simulation-"+attempt);
            var command=MATSimRunner.command(settings,output,proposals[attempt]);
            int entry=command.indexOf(MATSimRunner.class.getName());
            double[] transmitted=new double[6];
            for(int i=0;i<6;i++) transmitted[i]=Double.parseDouble(command.get(entry+4+i));
            assertArrayEquals(proposals[attempt],transmitted);
            var base=ConfigUtils.loadConfig("scenarios/siouxfalls-2014/config_default.xml");
            MATSimRunner.configure(base,transmitted,settings.matsimSeed,output);
            var controller=new org.matsim.core.controler.Controler(base);
            MATSimRunner.verifyAppliedConfig(controller.getConfig(),proposals[attempt],settings.matsimSeed,output);
            assertEquals(.8,controller.getConfig().replanning().getFractionOfIterationsToDisableInnovation());
            Path written=temp.resolve("config-"+attempt+".xml");
            new org.matsim.core.config.ConfigWriter(controller.getConfig()).write(written.toString());
            var read=ConfigUtils.loadConfig(written.toString());
            MATSimRunner.verifyAppliedConfig(read,proposals[attempt],settings.matsimSeed,output);
            double[] wrong=proposals[attempt].clone(); wrong[0]-=.01;
            assertThrows(IllegalStateException.class,()->MATSimRunner.verifyAppliedConfig(read,wrong,settings.matsimSeed,output));
            assertThrows(IllegalStateException.class,()->MATSimRunner.verifyAppliedConfig(read,transmitted,999,output));
        }
    }
}
