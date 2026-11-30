package org.matsim.project.calibration;
import java.nio.file.*;
public class RetentionCheck {
 static void put(Path p,String s) throws Exception {Files.writeString(p,s);}
 public static void main(String[] args) throws Exception {
  Path d=Files.createDirectory(Path.of("target/retention-check/fixture-"+System.nanoTime())); Path r=Files.createDirectory(d.resolve("raw"));
  put(r.resolve("modestats.csv"),"iteration;car;pt;walk\n0;0.4;0.4;0.2\n");
  put(r.resolve("scorestats.csv"),"iteration;avg_executed\n0;-10\n");
  put(r.resolve("output_trips.csv"),"main_mode;traveled_distance;trav_time\ncar;999;00:01:00\npt;1000;00:02:00\nwalk;20000;00:03:00\n");
  put(r.resolve("output_config.xml"),"<config/>");
  for(String n:new String[]{"simulation.log","launch_command.properties","actual_jvm_arguments.properties","generated_config.xml"}) put(d.resolve(n),"audit");
  put(r.resolve("junk.png"),"image"); Files.createDirectory(r.resolve("ITERS")); put(r.resolve("ITERS/events.xml"),"events");
  Files.delete(r.resolve("scorestats.csv"));
  try {OutputRetention.finish(d,';',0); throw new AssertionError("Missing score accepted");} catch(java.io.IOException expected) {}
  if(!Files.exists(r.resolve("junk.png"))) throw new AssertionError("Cleaned before validation");
  put(r.resolve("scorestats.csv"),"iteration;avg_executed\n0;-10\n");
  OutputRetention.finish(d,';',0);
  var lines=Files.readAllLines(r.resolve("mode_share_by_distance.csv"));
  if(!lines.get(1).contains(",1,0,0,1,1.0,0.0,0.0") || !lines.get(2).contains(",0,1,0,1,0.0,1.0,0.0") || !lines.get(6).contains(",0,0,1,1,0.0,0.0,1.0")) throw new AssertionError(lines);
  if(Files.exists(r.resolve("junk.png")) || Files.exists(r.resolve("ITERS")) || Files.exists(d.resolve("generated_config.xml"))) throw new AssertionError("Cleanup incomplete");
  try(var files=Files.list(r)) {if(files.count()!=5) throw new AssertionError("Wrong retention set");}
  System.out.println("Retention, validation failure and distance boundary checks passed");
 }
}
