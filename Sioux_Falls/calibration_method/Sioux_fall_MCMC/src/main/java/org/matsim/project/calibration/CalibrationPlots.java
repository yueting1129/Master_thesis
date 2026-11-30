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
        String[] names={"car","pt","walk","kl"};
        double[] targets={observed.car(),observed.pt(),observed.walk(),CalibrationMetrics.KL_LIMIT};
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
            target.setLabel(kl ? "KL threshold = 0.015" : "Observed = "+Double.toString(targets[mode]));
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
            ChartUtils.saveChartAsPNG(directory.resolve(kl ? "kl_divergence.png" : names[mode]+"_mode_share.png").toFile(),chart,1200,700);
        }
    }
    private static Double select(Point p,int mode) { return switch(mode) { case 0 -> p.car; case 1 -> p.pt; case 2 -> p.walk; default -> p.kl; }; }
}
