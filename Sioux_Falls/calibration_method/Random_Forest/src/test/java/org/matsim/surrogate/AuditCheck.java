package org.matsim.surrogate;
import java.nio.file.Path;
public final class AuditCheck {
    public static void main(String[] args)throws Exception {
        var a=Data.audit(Path.of("output_summary"),Path.of("surrogate_output"));
        System.out.println("Unique="+a.unique().size()+", conflicting duplicates="+a.conflicts());
    }
}
