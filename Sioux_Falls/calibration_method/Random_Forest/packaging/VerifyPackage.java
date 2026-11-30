import java.nio.file.Path;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.concurrent.*;
import org.matsim.surrogate.Forest;
import org.matsim.surrogate.SurrogateEvaluator;

/** Verifies packaged inference, KL arithmetic, invalid input and concurrent predictions. */
public class VerifyPackage {
    public static void main(String[] args)throws Exception {
        Path model=Path.of("model/final_forest.ser");
        var evaluator=SurrogateEvaluator.load(model,Path.of("metadata/calibration_contract.properties"));
        var parameters=new SurrogateEvaluator.Parameters(-.19,-.572,-.1,-.19,-.134,-1.15);
        var expected=evaluator.evaluate(parameters);
        if(!Arrays.equals(Forest.load(model).predict(parameters.values()),expected.shares()))throw new AssertionError("Adapter changes prediction");
        double[] observed={.39394840090357863,.39007252407561527,.2159790750208061};double kl=0;
        for(int j=0;j<3;j++)kl+=observed[j]*(Math.log(observed[j])-Math.log(expected.shares()[j]));
        if(Math.abs(kl-expected.predictedKl())>1e-14||Math.abs(Arrays.stream(expected.shares()).sum()-1)>2e-8)throw new AssertionError("KL/share check failed");
        boolean rejected=false;try{evaluator.evaluate(new SurrogateEvaluator.Parameters(Double.NaN,0,0,0,0,0));}catch(IllegalArgumentException e){rejected=true;}
        if(!rejected)throw new AssertionError("Nonfinite input accepted");
        try(var pool=Executors.newFixedThreadPool(4)){
            var tasks=new ArrayList<Callable<SurrogateEvaluator.Prediction>>();for(int i=0;i<40;i++)tasks.add(()->evaluator.evaluate(parameters));
            for(var result:pool.invokeAll(tasks))if(!expected.equals(result.get()))throw new AssertionError("Concurrent predictions differ");
        }
        System.out.println("PASS: packaged model load, adapter parity, KL, shares, input validation and four concurrent workers.");
    }
}
