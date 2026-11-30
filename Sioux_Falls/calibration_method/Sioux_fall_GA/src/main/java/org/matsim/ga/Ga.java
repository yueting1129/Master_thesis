package org.matsim.ga;

import java.util.*;

/** Pure GA operations: no reference parameters or trip data enter this class. */
public final class Ga {
    private Ga() {}
    public static final List<String> NAMES = List.of("waitingPt", "constant.car",
        "marginalUtilityOfTraveling_util_hr.car", "marginalUtilityOfTraveling_util_hr.pt",
        "constant.pt", "marginalUtilityOfTraveling_util_hr.walk");
    public static final List<Double> LOWER = List.of(-0.5, -1., -1., -0.5, -0.5, -1.5);
    public static final List<Double> UPPER = List.of(0., 1., 0., 0., 0.5, 0.);
    public record Genes(List<Double> values) {
        public Genes { values = List.copyOf(values); validate(values); }
    }
    public record Individual(int id, int generation, Genes genes, double fitness) {}
    public static final Comparator<Individual> RANK = Comparator
        .comparingDouble((Individual x) -> Double.isFinite(x.fitness()) ? x.fitness() : Double.POSITIVE_INFINITY)
        .thenComparingInt(Individual::id);
    public static void validate(List<Double> x) {
        if (x.size() != 6) throw new IllegalArgumentException("Expected six genes");
        for (int j=0; j<6; j++) if (!Double.isFinite(x.get(j)) || x.get(j)<LOWER.get(j) || x.get(j)>UPPER.get(j))
            throw new IllegalArgumentException("Invalid gene " + j + ": " + x.get(j));
    }
    public static boolean identical(Genes a, Genes b) {
        for (int j=0;j<6;j++) if (a.values.get(j).doubleValue()!=b.values.get(j).doubleValue()) return false;
        return true; // IEEE positive and negative zero compare equal.
    }
    static boolean duplicate(Genes x, List<Genes> registry) { return registry.stream().anyMatch(y -> identical(x,y)); }
    public static List<Genes> lhs(Random rng) {
        List<List<Double>> columns = new ArrayList<>();
        for (int j=0;j<6;j++) {
            List<Double> c = new ArrayList<>();
            for (int i=0;i<5;i++) c.add(LOWER.get(j)+(i+rng.nextDouble())/5*(UPPER.get(j)-LOWER.get(j)));
            Collections.shuffle(c,rng); columns.add(c);
        }
        List<Genes> design = new ArrayList<>();
        for (int i=0;i<5;i++) { List<Double> row = new ArrayList<>(); for(var c:columns) row.add(c.get(i)); design.add(new Genes(row)); }
        Collections.shuffle(design,rng); verifyLhs(design); return design;
    }
    public static void verifyLhs(List<Genes> design) {
        if(design.size()!=5) throw new IllegalArgumentException("LHS size");
        for(int j=0;j<6;j++) {
            Set<Integer> strata=new HashSet<>();
            for(var x:design) strata.add(Math.min(4,(int)((x.values.get(j)-LOWER.get(j))/(UPPER.get(j)-LOWER.get(j))*5)));
            if(strata.size()!=5) throw new IllegalArgumentException("LHS strata " + j);
        }
        for(int i=0;i<5;i++) for(int k=0;k<i;k++) if(identical(design.get(i),design.get(k))) throw new IllegalArgumentException("LHS duplicate");
    }
    public static List<Individual> best(List<Individual> source,int n) { return source.stream().sorted(RANK).limit(n).toList(); }
    public static List<Genes> cross(Genes a,Genes b,int k) {
        if(k<1 || k>5) throw new IllegalArgumentException("Crossover point");
        List<Double> x=new ArrayList<>(a.values),y=new ArrayList<>(b.values);
        for(int j=k;j<6;j++) { x.set(j,b.values.get(j)); y.set(j,a.values.get(j)); }
        return List.of(new Genes(x),new Genes(y));
    }
    public static class Counters {
        public int offspring,tests,checks,mutatedGenes,mutatedOffspring,boundaryGenes,boundaryOffspring,duplicates,repairs,repairedDuplicates;
        public void add(Counters c) { offspring+=c.offspring; tests+=c.tests; checks+=c.checks; mutatedGenes+=c.mutatedGenes; mutatedOffspring+=c.mutatedOffspring; boundaryGenes+=c.boundaryGenes; boundaryOffspring+=c.boundaryOffspring; duplicates+=c.duplicates; repairs+=c.repairs; repairedDuplicates+=c.repairedDuplicates; }
        public List<Object> fields() { return Arrays.asList(offspring,tests,checks,mutatedGenes,mutatedOffspring,rate(mutatedGenes,tests),rate(mutatedOffspring,offspring),boundaryGenes,boundaryOffspring,rate(boundaryGenes,checks),duplicates,repairs,repairedDuplicates,rate(duplicates,offspring)); }
        static Object rate(int a,int b) { return b==0?"":(double)a/b; }
    }
    public record Child(int parentA,int parentB,int point,int mating,int child,Genes genes,String mutation,String boundary,int duplicateAttempts) {}
    public static Genes repairDuplicate(Genes x,List<Genes> registry,Random rng,Counters c) {
        if(!duplicate(x,registry)) return x;
        c.duplicates++;
        for(int n=0;n<100;n++) {
            List<Double> v=new ArrayList<>(x.values); int j=rng.nextInt(6);
            v.set(j,uniform(j,rng)); x=new Genes(v); c.repairs++;
            if(!duplicate(x,registry)) { c.repairedDuplicates++; return x; }
        }
        throw new IllegalStateException("DUPLICATE_REPAIR_FAILED");
    }
    static double uniform(int j,Random rng) { return LOWER.get(j)+rng.nextDouble()*(UPPER.get(j)-LOWER.get(j)); }
    public static Genes mutateAndBound(Genes raw,Random rng,Counters c,List<String> details) {
        var v=new ArrayList<>(raw.values); StringJoiner mutation=new StringJoiner(";"), boundary=new StringJoiner(";");
        c.offspring++; boolean mutated=false,repaired=false;
        for(int j=0;j<6;j++) { c.tests++; if(rng.nextDouble()<0.15) {
            double delta=0.033*(UPPER.get(j)-LOWER.get(j))*rng.nextGaussian();
            v.set(j,v.get(j)+delta); mutation.add(j+":"+delta); c.mutatedGenes++; mutated=true;
        } }
        for(int j=0;j<6;j++) {
            c.checks++; double value=v.get(j);
            if(!Double.isFinite(value)) throw new IllegalStateException("Non-finite mutation");
            if(value<LOWER.get(j)||value>UPPER.get(j)) {
                v.set(j,uniform(j,rng)); boundary.add(j+":"+value+"->"+v.get(j)); c.boundaryGenes++; repaired=true;
            }
        }
        if(mutated)c.mutatedOffspring++; if(repaired)c.boundaryOffspring++;
        details.add(mutation.toString()); details.add(boundary.toString()); return new Genes(v);
    }
    public static List<Child> offspring(List<Individual> population,List<Genes> submitted,Random rng,Counters counters) {
        return offspring(population,submitted,rng,counters,child -> {});
    }
    public static List<Child> offspring(List<Individual> population,List<Genes> submitted,Random rng,Counters counters,java.util.function.Consumer<Child> finalized) {
        if(population.stream().noneMatch(i->Double.isFinite(i.fitness))) throw new IllegalStateException("NO_VALID_POPULATION");
        var pool=best(population,3); List<Child> raw=new ArrayList<>();
        for(int event=1;event<=3;event++) {
            int a=rng.nextInt(3),b=rng.nextInt(2); if(b>=a)b++;
            // Ordered sampling is uniform over all six ordered distinct pairs.
            int k=1+rng.nextInt(5); var children=cross(pool.get(a).genes,pool.get(b).genes,k);
            int discard=event==3?rng.nextInt(2):-1;
            for(int h=0;h<2;h++) if(h!=discard) raw.add(new Child(pool.get(a).id,pool.get(b).id,k,event,h+1,children.get(h),"","",0));
        }
        var registry=new ArrayList<>(submitted); List<Child> result=new ArrayList<>();
        for(var child:raw) {
            List<String> details=new ArrayList<>(); var g=mutateAndBound(child.genes,rng,counters,details);
            int before=counters.repairs; g=repairDuplicate(g,registry,rng,counters); registry.add(g);
            var completed=new Child(child.parentA,child.parentB,child.point,child.mating,child.child,g,details.get(0),details.get(1),counters.repairs-before);
            result.add(completed);finalized.accept(completed);
        }
        return result;
    }
    public record Shares(double car,double pt,double walk) {
        public Shares {
            for(double v:new double[]{car,pt,walk}) if(!Double.isFinite(v)||v<0||v>1) throw new IllegalArgumentException("Invalid mode share " + v);
            if(Math.abs(car+pt+walk-1)>1e-6) throw new IllegalArgumentException("Mode shares do not sum to one");
        }
        public List<Double> values() { return List.of(car,pt,walk); }
    }
    public static double kl(Shares observed,Shares simulated) {
        double sum=0;
        for(int j=0;j<3;j++) { double p=observed.values().get(j),q=simulated.values().get(j); if(p==0)continue; if(q==0)return Double.POSITIVE_INFINITY; sum+=p*Math.log(p/q); }
        if(sum<0) { if(Math.abs(sum)<=1e-12)return 0; throw new IllegalArgumentException("Invalid negative KL " + sum); }
        return sum;
    }
    public static boolean shareAccepted(Shares p,Shares q) { for(int j=0;j<3;j++)if(Math.abs(p.values().get(j)-q.values().get(j))>0.02)return false; return true; }
}
