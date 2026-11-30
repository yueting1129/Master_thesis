package org.matsim.surrogate;

import java.nio.file.*;

public final class Main {
    public static void main(String[] args)throws Exception {
        Path input=Path.of(args.length>1?args[1]:"output_summary");
        Path output=Path.of(args.length>2?args[2]:"surrogate_output");
        String command=args.length==0?"audit":args[0];
        if(!command.equals("audit")&&!command.equals("train"))throw new IllegalArgumentException("Use audit or train");
        if(output.toAbsolutePath().normalize().startsWith(input.toAbsolutePath().normalize()))throw new IllegalArgumentException("Output directory must be outside the original input directory");
        Files.createDirectories(output);
        Files.writeString(output.resolve("run_status.txt"),"STARTED "+command+" "+java.time.Instant.now()+"\nOnly a COMPLETED train status validates model/evaluation outputs in this directory.\n");
        try {
        var audit=Data.audit(input,output);
        SourceAudit.write(input,output);
        System.out.printf("Unique parameter sets: %d; conflicting duplicate records: %d%n",audit.unique().size(),audit.conflicts());
        if(audit.conflicts()>0)throw new IllegalStateException("Conflicting duplicate outputs: inspect duplicate_audit.csv before resolving or training.");
        if(command.equals("audit")){
            var train=new java.util.ArrayList<Data.Sample>();var test=new java.util.ArrayList<Data.Sample>();
            Pipeline.split(audit.unique(),train,test,output);
            Data.write(output.resolve("training_data.csv"),train);Data.write(output.resolve("testing_data.csv"),test);
            Files.writeString(output.resolve("model_settings.json"),Pipeline.settings(train.size(),test.size(),audit.unique().size()));
            System.out.printf("Prepared split: training=%d, testing=%d. No models trained in audit mode.%n",train.size(),test.size());
            Files.writeString(output.resolve("run_status.txt"),"COMPLETED audit; prepared data only. Any existing model or evaluation outputs are not validated by this audit.\n");
            return;
        }
        if(!command.equals("train"))throw new IllegalArgumentException("Use audit or train");
        Pipeline.run(audit.unique(),input,output);
        Files.writeString(output.resolve("run_status.txt"),"COMPLETED train "+java.time.Instant.now()+"\nHeld-out metrics apply only to evaluation_forest.ser.\n");
        } catch(Exception e) {
            Files.writeString(output.resolve("run_status.txt"),"FAILED "+command+": "+e.getMessage()+"\nDo not use partial or older outputs in this directory as results of this run.\n");
            throw e;
        }
    }
}
