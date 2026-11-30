import java.nio.file.Path;
import java.util.Locale;
import org.matsim.surrogate.SurrogateEvaluator;

/** Run from the extracted package root; optional six numeric arguments override the example. */
public class Example {
    public static void main(String[] args)throws Exception {
        if(args.length!=0&&args.length!=6)throw new IllegalArgumentException("Provide zero or six parameters in the documented order");
        double[] x={-0.19,-0.572,-0.1,-0.19,-0.134,-1.15};
        for(int i=0;i<args.length;i++)x[i]=Double.parseDouble(args[i]);
        var evaluator=SurrogateEvaluator.load(Path.of("model/final_forest.ser"),Path.of("metadata/calibration_contract.properties"));
        var prediction=evaluator.evaluate(new SurrogateEvaluator.Parameters(x[0],x[1],x[2],x[3],x[4],x[5]));
        System.out.printf(Locale.ROOT,"car=%.12f%npt=%.12f%nwalk=%.12f%npredicted_kl=%.12f%n",prediction.car(),prediction.pt(),prediction.walk(),prediction.predictedKl());
    }
}
