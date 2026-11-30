package org.matsim.project.calibration;
import java.io.*;
import java.nio.file.*;
import java.util.*;
public final class CalibrationConfig {
 public static final int BUDGET=40;
 public static final List<String> PARAMETERS=List.of("waitingPt","constant.car","marginalUtilityOfTraveling_util_hr.car","marginalUtilityOfTraveling_util_hr.pt","constant.pt","marginalUtilityOfTraveling_util_hr.walk");
 final double[] lower=new double[6],upper=new double[6];
 final long seed;
 final Path model,output;
 final CalibrationMetrics.Shares observed;
 CalibrationConfig(Path file) throws IOException {
  Properties p=new Properties();
  try(var reader=Files.newBufferedReader(file)) { p.load(reader); }
  seed=Long.parseLong(required(p,"calibrationSeed")); Math.addExact(seed,8);
  for(int i=0;i<6;i++) {
   lower[i]=number(p,PARAMETERS.get(i)+".lower"); upper[i]=number(p,PARAMETERS.get(i)+".upper");
   if(lower[i]>=upper[i] || !Double.isFinite(upper[i]-lower[i])) throw new IllegalArgumentException("Invalid bounds: "+PARAMETERS.get(i));
  }
  observed=new CalibrationMetrics.Shares(number(p,"observed.car"),number(p,"observed.pt"),number(p,"observed.walk"));
  Path parent=file.toAbsolutePath().getParent();
  model=parent.resolve(required(p,"randomForestPackage")).normalize();
  output=parent.resolve(required(p,"outputDirectory")).normalize();
  if(Files.exists(output)) throw new IllegalArgumentException("Output directory already exists: "+output);
 }
 private static String required(Properties p,String key) {
  String value=p.getProperty(key);
  if(value==null || value.isBlank()) throw new IllegalArgumentException("Missing setting: "+key);
  return value.trim();
 }
 private static double number(Properties p,String key) {
  double value=Double.parseDouble(required(p,key));
  if(!Double.isFinite(value)) throw new IllegalArgumentException("Nonfinite "+key);
  return value;
 }
}
