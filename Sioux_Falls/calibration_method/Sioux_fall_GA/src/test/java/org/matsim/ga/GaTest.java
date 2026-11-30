package org.matsim.ga;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class GaTest {
    @TempDir Path temp;
    final Ga.Shares observed=new Ga.Shares(0.39394840090357863,0.39007252407561527,0.2159790750208061);
    Ga.Genes middle(){return new Ga.Genes(List.of(-0.25,0.,-0.5,-0.25,0.,-0.75));}
    Calibration.Result success(Ga.Shares shares,Path dir){return new Calibration.Result(Calibration.Status.SUCCESS,shares,dir,"","");}
    @Test void lhsStrataAndReproducibility(){for(int seed=101;seed<=109;seed++){var a=Ga.lhs(new Random(seed));Ga.verifyLhs(a);assertEquals(a,Ga.lhs(new Random(seed)));}assertNotEquals(Ga.lhs(new Random(101)),Ga.lhs(new Random(102)));}
    @Test void crossoverAllPointsAndParentsUnchanged(){var a=new Ga.Genes(Ga.LOWER);var b=new Ga.Genes(Ga.UPPER);for(int k=1;k<6;k++){var c=Ga.cross(a,b,k);for(int j=0;j<6;j++){assertEquals((j<k?a:b).values().get(j),c.get(0).values().get(j));assertEquals((j<k?b:a).values().get(j),c.get(1).values().get(j));}}assertEquals(Ga.LOWER,a.values());}
    @Test void tiesAndNonFiniteRanking(){var g=middle();var list=List.of(new Ga.Individual(4,0,g,Double.NaN),new Ga.Individual(3,0,g,0.1),new Ga.Individual(2,0,g,0.1),new Ga.Individual(1,0,g,Double.POSITIVE_INFINITY));assertEquals(List.of(2,3,1,4),Ga.best(list,4).stream().map(Ga.Individual::id).toList());}
    @Test void mutationNoForcedChange(){Random rng=new Random(){public double nextDouble(){return 0.9;}};var c=new Ga.Counters();assertEquals(middle(),Ga.mutateAndBound(middle(),rng,c,new ArrayList<>()));assertEquals(6,c.tests);assertEquals(6,c.checks);assertEquals(0,c.mutatedGenes);}
    @Test void gaussianUsesSpecifiedSigma(){Random rng=new Random(){public double nextDouble(){return 0.1;}public double nextGaussian(){return 1.;}};var c=new Ga.Counters();var result=Ga.mutateAndBound(middle(),rng,c,new ArrayList<>());for(int j=0;j<6;j++)assertEquals(middle().values().get(j)+0.033*(Ga.UPPER.get(j)-Ga.LOWER.get(j)),result.values().get(j));assertEquals(6,c.mutatedGenes);assertEquals(1,c.mutatedOffspring);assertEquals(0,c.boundaryGenes);}
    @Test void boundaryResamplesOnlyViolatedGenes(){Random rng=new Random(){int calls;public double nextDouble(){return calls++<6?0.1:0.5;}public double nextGaussian(){return 100.;}};var c=new Ga.Counters();assertEquals(middle(),Ga.mutateAndBound(middle(),rng,c,new ArrayList<>()));assertEquals(6,c.boundaryGenes);assertEquals(1,c.boundaryOffspring);assertEquals(6,c.checks);}
    @Test void nonfiniteMutationIsImplementationError(){Random rng=new Random(){public double nextDouble(){return 0.;}public double nextGaussian(){return Double.NaN;}};assertThrows(IllegalStateException.class,()->Ga.mutateAndBound(middle(),rng,new Ga.Counters(),new ArrayList<>()));}
    @Test void duplicateHundredthAttemptCanSucceed(){Random rng=new Random(){int calls;public int nextInt(int n){return 0;}public double nextDouble(){return ++calls==100?0.6:0.5;}};var c=new Ga.Counters();var g=Ga.repairDuplicate(middle(),List.of(middle()),rng,c);assertNotEquals(middle(),g);assertEquals(100,c.repairs);assertEquals(1,c.duplicates);assertEquals(1,c.repairedDuplicates);assertEquals(middle().values().subList(1,6),g.values().subList(1,6));}
    @Test void duplicateFailureAndSignedZero(){Random rng=new Random(){public int nextInt(int n){return 0;}public double nextDouble(){return 0.5;}};var c=new Ga.Counters();assertThrows(IllegalStateException.class,()->Ga.repairDuplicate(middle(),List.of(middle()),rng,c));assertEquals(100,c.repairs);var values=new ArrayList<>(middle().values());values.set(1,-0.0);assertTrue(Ga.identical(middle(),new Ga.Genes(values)));}
    @Test void klDirectionZeroAndAcceptance(){assertEquals(0.,Ga.kl(observed,observed));assertEquals(Double.POSITIVE_INFINITY,Ga.kl(observed,new Ga.Shares(0,0.5,0.5)));assertEquals(0,Ga.kl(new Ga.Shares(0,1,0),new Ga.Shares(0,1,0)));var q=new Ga.Shares(0.4,0.4,0.2);double expected=observed.car()*Math.log(observed.car()/0.4)+observed.pt()*Math.log(observed.pt()/0.4)+observed.walk()*Math.log(observed.walk()/0.2);assertEquals(expected,Ga.kl(observed,q));assertTrue(Ga.shareAccepted(observed,q));assertFalse(Ga.shareAccepted(observed,new Ga.Shares(0.5,0.3,0.2)));assertThrows(IllegalArgumentException.class,()->new Ga.Shares(0.4,0.4,0.4));assertThrows(IllegalArgumentException.class,()->new Ga.Shares(Double.NaN,0,1));}
    @Test void fullBudgetNoReevaluationAndReproducible() throws Exception {
        List<List<Ga.Genes>> runs=new ArrayList<>();
        for(int n=0;n<2;n++){Path dir=Files.createDirectory(temp.resolve("run"+n));List<Ga.Genes> submitted=new ArrayList<>();var run=new Calibration(dir,observed,101,(id,g,genes,a,d)->{assertEquals(1,a);assertTrue(submitted.stream().noneMatch(x->Ga.identical(x,genes)));submitted.add(genes);return success(observed,d);});assertTrue(run.run());assertEquals(40,run.history().size());assertEquals(35,run.history().stream().filter(i->i.generation()>0).count());assertEquals(1,run.best().id());assertEquals(210,run.counters().tests);assertEquals(210,run.counters().checks);assertEquals(35,run.counters().offspring);runs.add(submitted);}
        assertEquals(runs.get(0),runs.get(1));
    }
    @Test void parentPoolAndFiveOffspring(){var population=new ArrayList<Ga.Individual>();var design=Ga.lhs(new Random(101));for(int i=0;i<5;i++)population.add(new Ga.Individual(i+1,0,design.get(i),i));var c=new Ga.Counters();var children=Ga.offspring(population,design,new Random(42),c);assertEquals(5,children.size());assertEquals(2,children.stream().filter(x->x.mating()==1).count());assertEquals(2,children.stream().filter(x->x.mating()==2).count());assertEquals(1,children.stream().filter(x->x.mating()==3).count());for(var child:children){assertTrue(child.parentA()<=3);assertTrue(child.parentB()<=3);assertNotEquals(child.parentA(),child.parentB());}assertEquals(30,c.tests);}
    @Test void externalRetryDoesNotChangeRngOrBudget() throws Exception {
        List<Ga.Genes> baseline=new ArrayList<>(),retried=new ArrayList<>();
        var a=new Calibration(Files.createDirectory(temp.resolve("a")),observed,101,(id,g,x,n,d)->{baseline.add(x);return success(observed,d);});assertTrue(a.run());
        AtomicInteger attempts=new AtomicInteger();var b=new Calibration(Files.createDirectory(temp.resolve("b")),observed,101,(id,g,x,n,d)->{attempts.incrementAndGet();if(n==1){retried.add(x);return new Calibration.Result(Calibration.Status.EXTERNAL_TECHNICAL_FAILURE,null,d,"mock outage","");}assertEquals(retried.get(id-1),x);return success(observed,d);});assertTrue(b.run());assertEquals(baseline,retried);assertEquals(80,attempts.get());assertEquals(40,b.history().size());
    }
    @Test void failuresCountButNoValidPopulationStops() throws Exception {var run=new Calibration(temp,observed,101,(id,g,x,n,d)->new Calibration.Result(Calibration.Status.PARAMETER_FAILURE,null,d,"confirmed mock parameter failure",""));assertFalse(run.run());assertEquals(5,run.history().size());assertNull(run.best());assertTrue(Files.readString(temp.resolve("calibration.log")).contains("NO_VALID_POPULATION"));}
    @Test void retriesExhaustAtThree() throws Exception {AtomicInteger count=new AtomicInteger();var run=new Calibration(temp,observed,101,(id,g,x,n,d)->{count.incrementAndGet();return new Calibration.Result(Calibration.Status.EXTERNAL_TECHNICAL_FAILURE,null,d,"outage","");});assertFalse(run.run());assertEquals(3,count.get());assertEquals(0,run.history().size());}
    @Test void missingAuxiliaryDoesNotChangeFitness() throws Exception {var run=new Calibration(temp,observed,101,(id,g,x,n,d)->new Calibration.Result(Calibration.Status.SUCCESS,observed,d,"","trip missing"));assertTrue(run.run());assertEquals(0,run.best().fitness());}
    @Test void modestatsRejectsDuplicateIterationAndExtraModes() throws Exception {Path file=temp.resolve("m.csv");String h="iteration;car;pt;walk\n",row="400;0.39394840090357863;0.39007252407561527;0.2159790750208061\n";Files.writeString(file,h+row);assertEquals(observed,DataFiles.shares(file));Files.writeString(file,h+row+row);assertThrows(Exception.class,()->DataFiles.shares(file));Files.writeString(file,"iteration;car;pt;walk;bike\n400;0.4;0.4;0.2;0\n");assertThrows(Exception.class,()->DataFiles.shares(file));}
    @Test void settingsAllNineAndMappingRoundtrip() throws Exception {for(int i=1;i<=9;i++){var s=Settings.load(Path.of("calibration/ga_"+i+".properties"));assertEquals(100+i,s.seed());var c=MatsimAdapter.prepare(s.base(),temp.resolve("unused"),middle());Path generated=temp.resolve("generated"+i+".xml");new org.matsim.core.config.ConfigWriter(c).write(generated.toString());MatsimAdapter.verify(org.matsim.core.config.ConfigUtils.loadConfig(generated.toString()),middle());}}
    Path referenceFixture() throws Exception {
        Path dir=Files.createDirectory(temp.resolve("observed_data"));
        Files.writeString(dir.resolve("modestats.csv"),"iteration;car;pt;walk\n400;0.39394840090357863;0.39007252407561527;0.2159790750208061\n");
        Files.writeString(dir.resolve("output_trips.csv"),"person;trip_number;trav_time;traveled_distance;main_mode\n1;1;00:01:00;100;walk\n");
        Files.writeString(dir.resolve("output_config.xml"),"<?xml version=\"1.0\"?><config><module name=\"controller\"><param name=\"lastIteration\" value=\"400\"/></module></config>");return dir;
    }
    @Test void referenceOptionalAndManifestTamper() throws Exception {
        Path dir=referenceFixture();var r=DataFiles.reference(dir);assertEquals(observed,r.target());assertEquals(2,r.manifest().stream().filter(e->e.get(5).equals("UNAVAILABLE")).count());
        Path manifest=temp.resolve("manifest.csv");r.writeManifest(manifest);DataFiles.reference(dir).verify(manifest);
        Files.writeString(dir.resolve("output_trips.csv"),"2;1;00:01:00;100;walk\n",StandardOpenOption.APPEND);
        assertThrows(Exception.class,()->DataFiles.reference(dir).verify(manifest));
    }
    @Test void referenceRejectsMissingBadTargetAndBadXml() throws Exception {
        Path dir=referenceFixture();Files.writeString(dir.resolve("modestats.csv"),"iteration;car;pt;walk\n400;0.4;0.4;0.2\n");assertThrows(Exception.class,()->DataFiles.reference(dir));
        Files.writeString(dir.resolve("modestats.csv"),"iteration;car;pt;walk\n400;0.39394840090357863;0.39007252407561527;0.2159790750208061\n");
        Files.writeString(dir.resolve("output_config.xml"),"<config><bad/></config>");assertThrows(Exception.class,()->DataFiles.reference(dir));
        Files.delete(dir.resolve("output_trips.csv"));assertThrows(Exception.class,()->DataFiles.reference(dir));
    }
    @Test void plainTripsPreferredOverGzip() throws Exception {Path dir=referenceFixture();Files.writeString(dir.resolve("output_trips.csv.gz"),"invalid gzip ignored when CSV exists");assertEquals(dir.resolve("output_trips.csv"),DataFiles.trips(dir));assertDoesNotThrow(()->DataFiles.reference(dir));}
    @Test void mixedFailuresKeepFortyAndBestEarlier() throws Exception {var run=new Calibration(temp,observed,101,(id,g,x,n,d)->id%2==0?new Calibration.Result(Calibration.Status.INVALID_OUTPUT,null,d,"bad output",""):success(id==1?observed:new Ga.Shares(0.4,0.4,0.2),d));assertTrue(run.run());assertEquals(40,run.history().size());assertEquals(1,run.best().id());assertEquals(20,run.history().stream().filter(x->!Double.isFinite(x.fitness())).count());}
    @Test void allOffspringFinalizedBeforeAnyEvaluation() throws Exception {
        var run=new Calibration(temp,observed,101,(id,g,x,n,d)-> {
            if(g>0)try(var csv=new DataFiles.Csv(temp.resolve("offspring_history.csv"),',')) {
                csv.next();List<String> row;List<List<String>> current=new ArrayList<>();
                while((row=csv.next())!=null)if(Integer.parseInt(row.get(0))==g)current.add(row);
                assertEquals(5,current.size());assertTrue(current.stream().allMatch(r->r.getLast().equals("PENDING")));
            }
            return success(observed,d);
        });assertTrue(run.run());
    }
    @Test void singleBoundaryViolationPreservesOtherGenes() {
        Random rng=new Random(){int calls;public double nextDouble(){return calls++==0?0.:0.5;}public double nextGaussian(){return 100.;}};
        var c=new Ga.Counters();var result=Ga.mutateAndBound(middle(),rng,c,new ArrayList<>());
        assertEquals(middle().values().subList(1,6),result.values().subList(1,6));assertEquals(1,c.mutatedGenes);assertEquals(1,c.boundaryGenes);assertEquals(1,c.boundaryOffspring);
    }
    @Test void validInfiniteKlIsNotFailedSimulation() throws Exception {
        var run=new Calibration(temp,observed,101,(id,g,x,n,d)->success(new Ga.Shares(0,0.5,0.5),d));assertFalse(run.run());
        try(var csv=new DataFiles.Csv(temp.resolve("run_summary.csv"),',')) {var header=csv.next();var row=csv.next();assertEquals("0",row.get(header.indexOf("failed_evaluations")));assertEquals("5",row.get(header.indexOf("valid_infinite_kl")));}
    }
}
