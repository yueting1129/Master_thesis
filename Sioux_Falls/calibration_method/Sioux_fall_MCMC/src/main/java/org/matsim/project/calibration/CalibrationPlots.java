package org.matsim.project.calibration;

import java.awt.*;
import java.io.IOException;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.List;
import org.apache.commons.csv.*;
import org.jfree.chart.*;
import org.jfree.chart.annotations.XYTextAnnotation;
import org.jfree.chart.axis.NumberAxis;
import org.jfree.chart.plot.*;
import org.jfree.chart.renderer.xy.XYLineAndShapeRenderer;
import org.jfree.data.xy.*;

/** Post-processing only: plots evaluated candidates, never substitutes chain states. */
public final class CalibrationPlots {
    record Point(int id,Double car,Double pt,Double walk,Double kl) { }
    private CalibrationPlots() { }
    static List<Point> read(Path history) throws IOException {
        List<Point> points=new ArrayList<>();
        try(var reader=Files.newBufferedReader(history); var csv=CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).build().parse(reader)) {
            for(var row:csv) points.add(new Point(Integer.parseInt(row.get("simulationId")),value(row,"car"),value(row,"pt"),value(row,"walk"),value(row,"candidateKL")));
        }
        return points;
    }
    private static Double value(CSVRecord row,String key) { String s=row.get(key); return s.isBlank() ? null : Double.valueOf(s); }
    public static void generate(Path run,CalibrationMetrics.Shares observed,String repetition) throws IOException {
        List<Point> points=read(run.resolve("simulation_history.csv"));
        Path directory=Files.createDirectories(run.resolve("plots"));
        for(Point p:points) {
            if(p.car==null) continue;
            Path simulation=run.resolve(String.format(java.util.Locale.ROOT,"simulation-%03d",p.id));
            Path figures=Files.createDirectories(simulation.resolve("output_figure"));
            var bars=new org.jfree.data.category.DefaultCategoryDataset();
            for(int mode=0;mode<3;mode++) {
                String name=List.of("car","pt","walk").get(mode);
                bars.addValue(observed.values()[mode],"Observed",name);
                bars.addValue(select(p,mode),"Simulation "+p.id,name);
            }
            saveBars(bars,figures.resolve("mode_share.png"),"Mode share | simulation "+p.id);
            Path distances=simulation.resolve("mode_share_by_distance.csv");
            if(Files.exists(distances)) {
                var distanceBars=new org.jfree.data.category.DefaultCategoryDataset();
                addDistances(distanceBars,run.resolve("reference/mode_share_by_distance.csv"),"Observed");
                addDistances(distanceBars,distances,"Simulation "+p.id);
                saveBars(distanceBars,figures.resolve("mode_share_by_distance.png"),"Mode share by traveled distance | simulation "+p.id);
            }
        }
        String[] names={"car","pt","walk","kl"};
        double[] targets={observed.car(),observed.pt(),observed.walk(),CalibrationMetrics.KL_LIMIT};
        for(int mode=0;mode<3;mode++) {
            var comparison=new org.jfree.data.category.DefaultCategoryDataset();
            for(Point p:points) {
                comparison.addValue(targets[mode],"Observed",Integer.toString(p.id));
                comparison.addValue(select(p,mode),"Simulation output",Integer.toString(p.id));
            }
            saveBars(comparison,directory.resolve(names[mode]+"_comparison_bars.png"),names[mode]+" | observed vs every simulation (missing outputs are blank)");
        }
        for(int mode=0;mode<4;mode++) {
            boolean kl=mode==3;
            XYSeries series=new XYSeries("Evaluated candidate (accepted and rejected)");
            double ymax=kl ? CalibrationMetrics.KL_LIMIT*1.3 : 1;
            for(Point p:points) {
                Double v=select(p,mode);
                series.add(p.id,v!=null && Double.isFinite(v) ? v : null);
                if(kl && v!=null && Double.isFinite(v)) ymax=Math.max(ymax,v*1.15);
            }
            JFreeChart chart=ChartFactory.createXYLineChart((kl ? "KL divergence" : names[mode].toUpperCase()+" mode share")+" | repetition "+repetition,"Simulation ID",kl ? "KL (Observed || Simulated)" : "Mode share (proportion)",new XYSeriesCollection(series));
            chart.setBackgroundPaint(Color.WHITE);
            XYPlot plot=chart.getXYPlot(); plot.setBackgroundPaint(Color.WHITE);
            plot.setDomainGridlinePaint(new Color(225,230,235)); plot.setRangeGridlinePaint(new Color(225,230,235));
            NumberAxis x=(NumberAxis)plot.getDomainAxis(); x.setStandardTickUnits(NumberAxis.createIntegerTickUnits()); x.setRange(.5,40.5);
            plot.getRangeAxis().setRange(0,ymax);
            var renderer=new XYLineAndShapeRenderer(true,true);
            renderer.setSeriesPaint(0,new Color(25,100,170)); renderer.setSeriesStroke(0,new BasicStroke(2)); plot.setRenderer(renderer);
            ValueMarker target=new ValueMarker(targets[mode],new Color(185,65,35),new BasicStroke(2,BasicStroke.CAP_BUTT,BasicStroke.JOIN_MITER,10,new float[]{7,5},0));
            target.setLabel(kl ? "KL threshold = "+CalibrationMetrics.KL_LIMIT : "Observed = "+Double.toString(targets[mode]));
            target.setLabelAnchor(org.jfree.chart.ui.RectangleAnchor.TOP_RIGHT);
            target.setLabelTextAnchor(org.jfree.chart.ui.TextAnchor.BOTTOM_RIGHT);
            target.setLabelFont(new Font(Font.SANS_SERIF,Font.PLAIN,12));
            plot.addRangeMarker(target);
            if(!kl) {
                IntervalMarker band=new IntervalMarker(Math.max(0,targets[mode]-.02),Math.min(1,targets[mode]+.02));
                band.setPaint(new Color(100,180,110)); band.setAlpha(.18f);
                plot.addRangeMarker(band,org.jfree.chart.ui.Layer.BACKGROUND);
            }
            for(Point p:points) {
                Double v=select(p,mode);
                if(v==null || !Double.isFinite(v)) {
                    XYTextAnnotation label=new XYTextAnnotation(v==null ? "failed" : "Infinity",p.id,v==null ? ymax*.035 : ymax*.94);
                    label.setRotationAngle(-Math.PI/2); label.setPaint(new Color(170,45,45)); plot.addAnnotation(label);
                }
            }
            chart.addSubtitle(new org.jfree.chart.title.TextTitle(kl ? "Gaps: failed / non-finite results; Infinity is annotated, not plotted as zero" : "Green band: observed +/- 0.02 | Gaps: failed simulations | Simulation 1: reused"));
            savePng(chart,directory.resolve(kl ? "kl_divergence.png" : names[mode]+"_mode_share.png"));
        }
    }
    private static void addDistances(org.jfree.data.category.DefaultCategoryDataset data,Path path,String label) throws IOException {
        try(var reader=Files.newBufferedReader(path); var csv=CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).build().parse(reader)) {
            for(var row:csv) {
                String category=row.get("lowerMetresInclusive")+"–"+row.get("upperMetresExclusive")+" m / "+row.get("mode");
                data.addValue(row.get("share").isBlank() ? null : Double.valueOf(row.get("share")),label,category);
            }
        }
    }
    private static void saveBars(org.jfree.data.category.DefaultCategoryDataset data,Path path,String title) throws IOException {
        JFreeChart chart=ChartFactory.createBarChart(title,"","Mode share (proportion)",data);
        var plot=chart.getCategoryPlot();
        plot.setBackgroundPaint(Color.WHITE); plot.getRangeAxis().setRange(0,1);
        plot.getRenderer().setSeriesPaint(0,new Color(30,65,100));
        plot.getRenderer().setSeriesPaint(1,new Color(160,200,235));
        ((org.jfree.chart.renderer.category.BarRenderer)plot.getRenderer()).setBarPainter(new org.jfree.chart.renderer.category.StandardBarPainter());
        plot.getDomainAxis().setCategoryLabelPositions(org.jfree.chart.axis.CategoryLabelPositions.UP_45);
        savePng(chart,path);
    }
    private static void savePng(JFreeChart chart,Path path) throws IOException {
        // Avoid ImageIO disk-cache files and dependence on MATSim's temporary cache directory.
        try(var output=Files.newOutputStream(path); var imageOutput=new javax.imageio.stream.MemoryCacheImageOutputStream(output)) {
            javax.imageio.ImageIO.write(chart.createBufferedImage(1200,700),"png",imageOutput);
        }
    }
    private static Double select(Point p,int mode) { return switch(mode) { case 0 -> p.car; case 1 -> p.pt; case 2 -> p.walk; default -> p.kl; }; }
}
