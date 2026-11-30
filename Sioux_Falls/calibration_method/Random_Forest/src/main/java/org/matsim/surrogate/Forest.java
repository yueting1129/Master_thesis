package org.matsim.surrogate;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

/** Joint-output CART ensemble. No output-specific trees and no post-prediction normalization. */
public final class Forest implements Serializable {
    @Serial private static final long serialVersionUID=1L;
    public static final String VERSION="joint-cart-java-1.0.0";
    public static final int TREES=1000, MTRY=2, MIN_LEAF=5;
    public static final long SEED=42;
    private final Node[] trees;
    final double[] importance;
    private final String[] features=Data.FEATURES.clone(), outputs=Data.MODES.clone();
    private Forest(Node[] trees,double[] importance){this.trees=trees;this.importance=importance;}
    static final class Node implements Serializable {
        @Serial private static final long serialVersionUID=1L;
        int feature=-1, size; double threshold; double[] mean; Node left,right;
        double[] predict(double[] x){Node n=this;while(n.feature>=0)n=x[n.feature]<=n.threshold?n.left:n.right;return n.mean;}
    }
    record Fit(Forest model,double[][] oob,int[] votes){}
    record TreeResult(Node tree,boolean[] inBag,double[] importance){}
    static Fit fit(List<Data.Sample> samples) throws Exception {return fit(samples,TREES,Runtime.getRuntime().availableProcessors());}
    static Fit fit(List<Data.Sample> samples,int treeCount,int threads) throws Exception {
        if(samples.size()<MIN_LEAF)throw new IllegalArgumentException("Need at least five training samples");
        Random seeder=new Random(SEED);long[] seeds=new long[treeCount];for(int t=0;t<treeCount;t++)seeds[t]=seeder.nextLong();
        Node[] trees=new Node[treeCount];double[][] oob=new double[samples.size()][3];int[] votes=new int[samples.size()];double[] importance=new double[6];
        ExecutorService executor=Executors.newFixedThreadPool(threads);
        try {
            List<Future<TreeResult>> futures=new ArrayList<>();
            for(int t=0;t<treeCount;t++){final long seed=seeds[t];futures.add(executor.submit(()->{
                Random random=new Random(seed);int n=samples.size();Integer[] bag=new Integer[n];boolean[] inBag=new boolean[n];
                for(int i=0;i<n;i++){bag[i]=random.nextInt(n);inBag[bag[i]]=true;}
                double[] mdi=new double[6];Node root=grow(samples,bag,random,mdi);return new TreeResult(root,inBag,mdi);
            }));}
            // Fixed tree order also fixes floating-point reduction order, independent of scheduling.
            for(int t=0;t<treeCount;t++) {
                var result=futures.get(t).get();trees[t]=result.tree;
                double total=Arrays.stream(result.importance).sum();if(total>0)for(int j=0;j<6;j++)importance[j]+=result.importance[j]/total/treeCount;
                for(int i=0;i<samples.size();i++)if(!result.inBag[i]){votes[i]++;double[] p=result.tree.predict(samples.get(i).x());for(int j=0;j<3;j++)oob[i][j]+=p[j];}
            }
        } finally {executor.shutdownNow();}
        for(int i=0;i<samples.size();i++)for(int j=0;j<3;j++)oob[i][j]=votes[i]==0?Double.NaN:oob[i][j]/votes[i];
        double total=Arrays.stream(importance).sum();if(total>0)for(int j=0;j<6;j++)importance[j]/=total;
        return new Fit(new Forest(trees,importance),oob,votes);
    }
    private static Node grow(List<Data.Sample> data,Integer[] ids,Random random,double[] mdi) {
        Node node=new Node();node.size=ids.length;node.mean=new double[3];
        for(int id:ids)for(int j=0;j<3;j++)node.mean[j]+=data.get(id).y()[j]/ids.length;
        if(ids.length<2*MIN_LEAF)return node;
        // Center targets at this node's mean to reduce cancellation in the SSE calculation.
        double[] sum=new double[3],sumSq=new double[3];
        for(int id:ids)for(int j=0;j<3;j++){double z=data.get(id).y()[j]-node.mean[j];sum[j]+=z;sumSq[j]+=z*z;}
        double parent=sse(sum,sumSq,ids.length);if(parent==0)return node;
        int[] features={0,1,2,3,4,5};for(int k=0;k<MTRY;k++){int r=k+random.nextInt(6-k);int tmp=features[k];features[k]=features[r];features[r]=tmp;}
        double best=Double.POSITIVE_INFINITY,threshold=0;int chosen=-1;
        for(int k=0;k<MTRY;k++) {
            int f=features[k];Integer[] sorted=ids.clone();Arrays.sort(sorted,Comparator.comparingDouble(i->data.get(i).x()[f]));
            double[] left=new double[3],leftSq=new double[3];
            for(int i=0;i<sorted.length-1;i++) {
                for(int j=0;j<3;j++){double z=data.get(sorted[i]).y()[j]-node.mean[j];left[j]+=z;leftSq[j]+=z*z;}
                int nl=i+1,nr=ids.length-nl;if(nl<MIN_LEAF||nr<MIN_LEAF)continue;
                double a=data.get(sorted[i]).x()[f],b=data.get(sorted[i+1]).x()[f];if(a==b)continue;
                double score=0;for(int j=0;j<3;j++){double rs=sum[j]-left[j];score+=leftSq[j]-left[j]*left[j]/nl+(sumSq[j]-leftSq[j])-rs*rs/nr;}
                score=Math.max(0,score);
                if(score<best){best=score;chosen=f;threshold=a+(b-a)/2;if(threshold>=b)threshold=a;}
            }
        }
        if(chosen<0 || best>parent)return node;
        final int f=chosen;final double split=threshold;
        Integer[] left=Arrays.stream(ids).filter(i->data.get(i).x()[f]<=split).toArray(Integer[]::new);
        Integer[] right=Arrays.stream(ids).filter(i->data.get(i).x()[f]>split).toArray(Integer[]::new);
        if(left.length<MIN_LEAF||right.length<MIN_LEAF)throw new IllegalStateException("Leaf constraint violated");
        node.feature=f;node.threshold=split;mdi[f]+=Math.max(0,parent-best)/3;
        node.left=grow(data,left,random,mdi);node.right=grow(data,right,random,mdi);return node;
    }
    private static double sse(double[] s,double[] ss,int n){double value=0;for(int j=0;j<3;j++)value+=ss[j]-s[j]*s[j]/n;return Math.max(0,value);}
    public double[] predict(double[] x){if(x.length!=6)throw new IllegalArgumentException("Expected six features");for(double v:x)if(!Double.isFinite(v))throw new IllegalArgumentException("Nonfinite feature");double[] y=new double[3];for(Node t:trees){double[] p=t.predict(x);for(int j=0;j<3;j++)y[j]+=p[j]/trees.length;}return y;}
    public String[] featureNames(){return features.clone();}
    public String[] outputNames(){return outputs.clone();}
    public void save(Path path)throws IOException{try(var out=new ObjectOutputStream(Files.newOutputStream(path))){out.writeObject(this);}}
    /** Load only model files produced by this trusted application. */
    public static Forest load(Path path)throws IOException,ClassNotFoundException{try(var in=new ObjectInputStream(Files.newInputStream(path))){in.setObjectInputFilter(ObjectInputFilter.Config.createFilter("maxdepth=10000;maxrefs=10000000;org.matsim.surrogate.Forest*;java.lang.String;[D;[Ljava.lang.String;!*"));return (Forest)in.readObject();}}
    void validateLeaves(){for(Node tree:trees)validate(tree);}
    private static void validate(Node n){if(n.feature<0){if(n.size<MIN_LEAF)throw new AssertionError("Leaf too small");}else{validate(n.left);validate(n.right);}}
}
