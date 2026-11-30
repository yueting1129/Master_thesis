package org.matsim.ga;

import java.nio.file.FileSystemException;
import java.util.Collections;
import java.util.IdentityHashMap;

/** Only evidence-bearing exception types are classified; arbitrary MATSim failures remain unknown. */
public final class FailureClassifier {
    private FailureClassifier() {}
    public static final class ParameterFailure extends RuntimeException {
        public ParameterFailure(String evidence) { super(evidence); }
    }
    public static final class MappingFailure extends IllegalStateException {
        public MappingFailure(String message) { super(message); }
    }
    public static Calibration.Status classify(Throwable failure) {
        var seen=Collections.newSetFromMap(new IdentityHashMap<Throwable,Boolean>());
        var result=Calibration.Status.UNCLASSIFIED_FAILURE;
        while(failure!=null && seen.add(failure)) {
            if(failure instanceof MappingFailure)return Calibration.Status.IMPLEMENTATION_ERROR;
            if(failure instanceof ParameterFailure)result=Calibration.Status.PARAMETER_FAILURE;
            else if(failure instanceof FileSystemException && result!=Calibration.Status.PARAMETER_FAILURE)
                result=Calibration.Status.EXTERNAL_TECHNICAL_FAILURE;
            failure=failure.getCause();
        }
        return result;
    }
}
