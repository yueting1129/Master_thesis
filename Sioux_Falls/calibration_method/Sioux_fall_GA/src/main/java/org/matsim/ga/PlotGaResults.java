package org.matsim.ga;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.nio.file.*;
import java.util.*;
import org.jfree.chart.*;
import org.jfree.chart.axis.NumberAxis;
import org.jfree.chart.plot.*;
import org.jfree.chart.renderer.xy.XYLineAndShapeRenderer;
import org.jfree.chart.title.TextTitle;
import org.jfree.data.xy.*;

/** Four PNG figures for ONE completed repetition, using archived results only. */
public final class PlotGaResults {
    private PlotGaResults() {}
    private static final Color BLUE=new Color(35,105,160),ORANGE=new Color(210,90,30),INK=new Color(35,45,55);
    record Point(int id,Ga.Shares shares,double kl,boolean valid) {}
    record PlotData(List<Point> points,int bestId,Ga.Shares observed,int repetition) {}

    static List<Map<String,String>> table(Path path) throws Exception {
        List<Map<String,String>> rows=new ArrayList<>();
        try(var csv=new DataFiles.Csv(path,',')) {
            var header=csv.next();if(header==null||new HashSet<>(header).size()!=header.size())throw new IllegalArgumentException("Invalid CSV header: "+path);
            List<String> row;
            while((row=csv.next())!=null) {
                if(row.size()!=header.size())throw new IllegalArgumentException("Invalid CSV row: "+path);
                Map<String,String> values=new LinkedHashMap<>();for(int j=0;j<header.size();j++)values.put(header.get(j),row.get(j));rows.add(values);
            }
        }
        return rows;
    }
    static Map<String,String> single(Path path) throws Exception {
        var rows=table(path);if(rows.size()!=1)throw new IllegalArgumentException("Expected exactly one record: "+path);return rows.getFirst();
    }
    static PlotData load(Settings settings,DataFiles.Reference reference) throws Exception {
        Path out=settings.output();
        var summary=single(out.resolve("run_summary.csv"));
        if(!"COMPLETE".equals(summary.get("completion"))||!"40".equals(summary.get("counted_evaluations")))throw new IllegalArgumentException("Plotting requires a completed 40-evaluation repetition");
        reference.verify(out.getParent().resolve("observed_data_manifest.csv"));
        reference.verify(out.resolve("observed_data_manifest.csv"));
        var selected=single(out.resolve("best_parameters.csv"));int selectedId=Integer.parseInt(selected.get("evaluation_id"));
        var rows=table(out.resolve("simulation_history.csv"));if(rows.size()!=40)throw new IllegalArgumentException("Expected 40 history records");
        List<Point> points=new ArrayList<>();int bestId=-1;double best=Double.POSITIVE_INFINITY;
        for(int i=0;i<rows.size();i++) {
            var row=rows.get(i);int id=Integer.parseInt(row.get("evaluation_id"));
            if(id!=i+1)throw new IllegalArgumentException("History evaluation IDs must be 1..40 in order");
            boolean valid=Set.of("SUCCESS","VALID_INFINITE_KL").contains(row.get("status"));
            double kl=Double.parseDouble(row.get("kl"));Ga.Shares shares=null;
            if(valid) {
                shares=new Ga.Shares(Double.parseDouble(row.get("car")),Double.parseDouble(row.get("pt")),Double.parseDouble(row.get("walk")));
                double calculated=Ga.kl(reference.target(),shares);
                if(Double.compare(calculated,kl)!=0)throw new IllegalArgumentException("History KL disagrees with archived shares at evaluation "+id);
                if(Double.isFinite(kl)&&kl<best){best=kl;bestId=id;}
            } else if(kl!=Double.POSITIVE_INFINITY)throw new IllegalArgumentException("Failed evaluation has finite fitness: "+id);
            points.add(new Point(id,shares,kl,valid));
        }
        if(bestId!=selectedId||Double.compare(best,Double.parseDouble(selected.get("kl")))!=0)throw new IllegalArgumentException("Final selected best disagrees with history");
        var bestRow=rows.get(bestId-1);
        for(String name:Ga.NAMES)if(Double.compare(Double.parseDouble(bestRow.get(name)),Double.parseDouble(selected.get(name)))!=0)throw new IllegalArgumentException("Best parameter mismatch: "+name);
        if(!Path.of(selected.get("archive")).toRealPath().equals(Path.of(bestRow.get("archive")).toRealPath()))throw new IllegalArgumentException("Best archive mismatch");
        var archived=DataFiles.shares(Path.of(selected.get("archive")).resolve("modestats.csv"));
        if(!archived.equals(points.get(bestId-1).shares()))throw new IllegalArgumentException("Best archived mode shares disagree with history");
        return new PlotData(List.copyOf(points),bestId,reference.target(),settings.repetition());
    }
    private static JFreeChart chart(String title,String y,XYSeriesCollection data) {
        JFreeChart chart=ChartFactory.createXYLineChart(title,"Counted evaluation ID",y,data,PlotOrientation.VERTICAL,true,false,false);
        chart.setBackgroundPaint(Color.WHITE);chart.getTitle().setFont(new Font("SansSerif",Font.BOLD,24));
        chart.getLegend().setItemFont(new Font("SansSerif",Font.PLAIN,16));
        XYPlot plot=chart.getXYPlot();plot.setBackgroundPaint(Color.WHITE);plot.setDomainGridlinePaint(new Color(230,234,238));plot.setRangeGridlinePaint(new Color(230,234,238));plot.setOutlineVisible(false);
        var x=(NumberAxis)plot.getDomainAxis();x.setRange(0.5,40.5);x.setStandardTickUnits(NumberAxis.createIntegerTickUnits());
        for(var axis:List.of(plot.getDomainAxis(),plot.getRangeAxis())){axis.setLabelFont(new Font("SansSerif",Font.PLAIN,18));axis.setTickLabelFont(new Font("SansSerif",Font.PLAIN,15));}
        return chart;
    }
    private static BasicStroke dashed(){return new BasicStroke(2f,BasicStroke.CAP_BUTT,BasicStroke.JOIN_MITER,10f,new float[]{8f,6f},0f);}
    private static void selected(XYLineAndShapeRenderer renderer,int series) {
        Path2D diamond=new Path2D.Double();diamond.moveTo(0,-9);diamond.lineTo(9,0);diamond.lineTo(0,9);diamond.lineTo(-9,0);diamond.closePath();
        renderer.setSeriesLinesVisible(series,false);renderer.setSeriesShapesVisible(series,true);renderer.setSeriesShape(series,diamond);renderer.setSeriesPaint(series,ORANGE);
    }
    private static void subtitle(JFreeChart chart,String text){var subtitle=new TextTitle(text,new Font("SansSerif",Font.PLAIN,15));subtitle.setPaint(INK);chart.addSubtitle(subtitle);}
    static JFreeChart modeChart(PlotData data,int mode) {
        String name=List.of("car","pt","walk").get(mode);var candidates=new XYSeries("Candidate simulation");var target=new XYSeries("Observed: iteration 400");var best=new XYSeries("Selected best: evaluation "+data.bestId);
        for(var p:data.points)candidates.add(p.id,p.valid?p.shares.values().get(mode):null);
        target.add(1,data.observed.values().get(mode));target.add(40,data.observed.values().get(mode));
        best.add(data.bestId,data.points.get(data.bestId-1).shares.values().get(mode));
        var dataset=new XYSeriesCollection();dataset.addSeries(candidates);dataset.addSeries(target);dataset.addSeries(best);
        var chart=chart("Repetition %02d | %s mode share".formatted(data.repetition,name),"Overall mode share",dataset);
        var renderer=new XYLineAndShapeRenderer(true,true);renderer.setSeriesPaint(0,BLUE);renderer.setSeriesStroke(0,new BasicStroke(2f));renderer.setSeriesShape(0,new Ellipse2D.Double(-3,-3,6,6));
        renderer.setSeriesPaint(1,INK);renderer.setSeriesStroke(1,dashed());renderer.setSeriesShapesVisible(1,false);selected(renderer,2);chart.getXYPlot().setRenderer(renderer);
        var y=(NumberAxis)chart.getXYPlot().getRangeAxis();y.setRange(-0.02,1.02);y.setNumberFormatOverride(java.text.NumberFormat.getPercentInstance(Locale.ROOT));
        String failed=data.points.stream().filter(p->!p.valid).map(p->Integer.toString(p.id)).collect(java.util.stream.Collectors.joining(", "));
        subtitle(chart,"Each candidate uses iteration 400; all six parameters are recorded in simulation_history.csv.");
        subtitle(chart,failed.isEmpty()?"All 40 candidate outputs are valid.":"Invalid-output gaps at evaluations: "+failed);
        return chart;
    }
    static JFreeChart klChart(PlotData data) {
        var candidates=new XYSeries("Candidate KL");var running=new XYSeries("Best-so-far KL");var best=new XYSeries("Selected best: evaluation "+data.bestId);
        double minimum=Double.POSITIVE_INFINITY;
        for(var p:data.points) {
            boolean finite=p.valid&&Double.isFinite(p.kl);
            Number value=finite?Double.valueOf(p.kl):null;
            candidates.add((Number)Integer.valueOf(p.id),value);
            if(finite)minimum=Math.min(minimum,p.kl);
            Number runningValue=Double.isFinite(minimum)?Double.valueOf(minimum):null;
            running.add((Number)Integer.valueOf(p.id),runningValue);
        }
        best.add(data.bestId,data.points.get(data.bestId-1).kl);
        var dataset=new XYSeriesCollection();dataset.addSeries(candidates);dataset.addSeries(running);dataset.addSeries(best);
        var chart=chart("Repetition %02d | KL divergence".formatted(data.repetition),"KL(observed || simulated), natural log",dataset);
        ((NumberAxis)chart.getXYPlot().getRangeAxis()).setAutoRangeStickyZero(false); // Keep zero-valued best markers fully visible.
        var renderer=new XYLineAndShapeRenderer(true,true);renderer.setSeriesPaint(0,BLUE);renderer.setSeriesStroke(0,new BasicStroke(1.8f));renderer.setSeriesShape(0,new Ellipse2D.Double(-3,-3,6,6));
        renderer.setSeriesPaint(1,ORANGE);renderer.setSeriesStroke(1,new BasicStroke(3f));renderer.setSeriesShapesVisible(1,false);selected(renderer,2);chart.getXYPlot().setRenderer(renderer);
        String gaps=data.points.stream().filter(p->!p.valid||!Double.isFinite(p.kl)).map(p->p.id+":"+(p.valid?"infinite":"failed")).collect(java.util.stream.Collectors.joining(", "));
        subtitle(chart,"Blue: each candidate. Orange: minimum finite KL seen so far. Lower is better.");
        subtitle(chart,gaps.isEmpty()?"No failed or infinite-KL evaluations.":"Not plotted as finite values: "+gaps);
        return chart;
    }
    public static Path generate(Settings settings) throws Exception {
        long start=System.nanoTime();var reference=DataFiles.reference(settings.observed());var data=load(settings,reference);
        Path figures=settings.output().resolve("figures");Files.createDirectory(figures);
        for(int mode=0;mode<3;mode++)ChartUtils.saveChartAsPNG(figures.resolve(List.of("car","pt","walk").get(mode)+"_mode_share.png").toFile(),modeChart(data,mode),1600,950);
        ChartUtils.saveChartAsPNG(figures.resolve("kl_divergence.png").toFile(),klChart(data),1600,950);
        Properties metadata=new Properties();metadata.setProperty("repetition",Integer.toString(settings.repetition()));metadata.setProperty("bestEvaluation",Integer.toString(data.bestId));metadata.setProperty("runtimeSeconds",Double.toString(Calibration.seconds(start)));
        for(String name:List.of("simulation_history.csv","best_parameters.csv","observed_data_manifest.csv"))metadata.setProperty("sha256."+name,DataFiles.sha256(settings.output().resolve(name)));
        try(var writer=Files.newBufferedWriter(figures.resolve("plot_metadata.properties"))){metadata.store(writer,"Four post-calibration figures; no simulation executed");}
        return figures;
    }
}
