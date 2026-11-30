package org.matsim.ga;

import java.nio.file.*;
import java.util.*;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class PlotGaResultsTest {
    @TempDir Path temp;
    @Test void fourFiguresUseSelectedRepetitionAndEarlierBest() throws Exception {
        Path root=Files.createDirectory(temp.resolve("ga_results")),out=Files.createDirectory(root.resolve("repetition_03"));
        var reference=DataFiles.reference(Path.of("observed_data"));reference.writeManifest(root.resolve("observed_data_manifest.csv"));reference.writeManifest(out.resolve("observed_data_manifest.csv"));
        var run=new Calibration(out,reference.target(),103,(id,g,genes,a,dir)-> {
            Path archive=Files.createDirectory(dir.resolve("output"));
            if(id==20)return new Calibration.Result(Calibration.Status.PARAMETER_FAILURE,null,archive,"mock confirmed failure","");
            var shares=id==7?reference.target():id==21?new Ga.Shares(0,0.5,0.5):new Ga.Shares(0.4,0.4,0.2);
            Files.writeString(archive.resolve("modestats.csv"),"iteration;car;pt;walk\n400;"+shares.car()+";"+shares.pt()+";"+shares.walk()+"\n");
            return new Calibration.Result(Calibration.Status.SUCCESS,shares,archive,"","");
        });assertTrue(run.run());
        var original=Settings.load(Path.of("calibration/ga_3.properties"));
        var settings=new Settings(original.source(),original.values(),original.base(),original.observed(),out,3,103);
        var data=PlotGaResults.load(settings,reference);assertEquals(7,data.bestId());
        var mode=PlotGaResults.modeChart(data,0).getXYPlot().getDataset();assertEquals(40,mode.getItemCount(0));assertNull(mode.getY(0,19));assertEquals(0.,mode.getYValue(0,20));assertEquals(reference.target().car(),mode.getYValue(1,0));assertEquals(7.,mode.getXValue(2,0));
        var kl=PlotGaResults.klChart(data).getXYPlot().getDataset();assertNull(kl.getY(0,19));assertNull(kl.getY(0,20));assertEquals(0.,kl.getYValue(1,39));assertEquals(7.,kl.getXValue(2,0));
        Path figures=PlotGaResults.generate(settings);
        try(var files=Files.list(figures)){assertEquals(4,files.filter(p->p.toString().endsWith(".png")).count());}
        for(String name:List.of("car_mode_share.png","pt_mode_share.png","walk_mode_share.png","kl_divergence.png")) {
            var image=ImageIO.read(figures.resolve(name).toFile());assertNotNull(image);assertEquals(1600,image.getWidth());assertEquals(950,image.getHeight());
        }
        // Keep a clearly labelled synthetic preview for visual review; never mix it with production results.
        Path preview=Path.of("target/ga-plot-preview");Files.createDirectories(preview);
        for(String name:List.of("car_mode_share.png","pt_mode_share.png","walk_mode_share.png","kl_divergence.png"))Files.copy(figures.resolve(name),preview.resolve(name),StandardCopyOption.REPLACE_EXISTING);
        Files.writeString(preview.resolve("SYNTHETIC_TEST_DATA.txt"),"Mock objective data only; not calibration results. Repetition 03, best evaluation 7, failure 20, infinite KL 21.\n");
        assertThrows(FileAlreadyExistsException.class,()->PlotGaResults.generate(settings));
        Files.writeString(out.resolve("best_parameters.csv"),Files.readString(out.resolve("best_parameters.csv")).replace("\"7\"","\"8\""));
        assertThrows(Exception.class,()->PlotGaResults.load(settings,reference));
    }
    @Test void incompleteResultsAreRefused() throws Exception {
        Path out=Files.createDirectory(temp.resolve("repetition_01"));DataFiles.row(out.resolve("run_summary.csv"),"completion","counted_evaluations");DataFiles.row(out.resolve("run_summary.csv"),"INCOMPLETE",12);
        var original=Settings.load(Path.of("calibration/ga_1.properties"));var settings=new Settings(original.source(),original.values(),original.base(),original.observed(),out,1,101);
        assertThrows(IllegalArgumentException.class,()->PlotGaResults.generate(settings));assertFalse(Files.exists(out.resolve("figures")));
    }
}
