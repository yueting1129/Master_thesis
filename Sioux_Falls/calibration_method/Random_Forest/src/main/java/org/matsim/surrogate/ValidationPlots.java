package org.matsim.surrogate;

import java.awt.*;
import java.nio.file.*;
import java.util.*;
import java.util.List;

/** Export variation across repeated grouped holdouts, from consolidated CSV only. */
public final class ValidationPlots {
    static void centerText(Graphics2D g,String text,int x,int y){g.drawString(text,x-g.getFontMetrics().stringWidth(text)/2,y);}
    public static void main(String[] args)throws Exception {
        write(Path.of(args.length==0?"surrogate_output/group_validation":args[0]));
    }
    static void write(Path dir)throws Exception {
        var rows=Csv.read(dir.resolve("round_metrics.csv"));
        Map<String,Integer> columns=new HashMap<>();for(int i=0;i<rows.get(0).length;i++)columns.put(rows.get(0)[i],i);
        String[] modes={"car","pt","walk","macro_mean"},labels={"Car","Public transport","Walk","Macro mean"};
        for(String metric:List.of("mae_pp","rmse_pp")){
            String title=metric.equals("mae_pp")?"MAE":"RMSE";
            var c=Plots.canvas(title+" variation across 10 grouped holdouts","Split seeds 43-52 | Forest seed 42 | Seven training / two test repetitions per method");
            Graphics2D g=c.g();int top=155,bottom=560,left=110,right=1030;
            List<double[]> values=new ArrayList<>();double max=0;
            for(String mode:modes){double[] v=rows.stream().skip(1).filter(r->r[columns.get("model")].equals("RandomForest")&&r[columns.get("mode")].equals(mode)).mapToDouble(r->Double.parseDouble(r[columns.get(metric)])).toArray();
                if(v.length!=10)throw new IllegalArgumentException("Expected 10 rounds for "+mode);values.add(v);for(double d:v)max=Math.max(max,d);
            }
            double limit=Math.ceil((max+.3)*2)/2;
            g.setFont(new Font("SansSerif",Font.PLAIN,15));
            g.setColor(new Color(140,153,165));g.fillOval(65,97,9,9);g.setColor(Color.DARK_GRAY);g.drawString("Each dot = one round",83,107);
            g.setColor(Plots.BLUE);g.fillRect(300,96,11,11);g.setColor(Color.DARK_GRAY);g.drawString("Square = mean; thick bar = +/- 1 SD",320,107);
            g.setColor(new Color(140,153,165));g.drawLine(710,101,755,101);g.setColor(Color.DARK_GRAY);g.drawString("Thin bar = min-max",765,107);
            for(int k=0;k<=5;k++){double tick=limit*k/5;int y=bottom-(int)(tick/limit*(bottom-top));g.setColor(new Color(226,231,236));g.drawLine(left,y,right,y);g.setColor(Color.DARK_GRAY);g.drawString(String.format(Locale.ROOT,"%.1f",tick),65,y+5);}
            g.drawLine(left,top,left,bottom);g.drawLine(left,bottom,right,bottom);
            g.rotate(-Math.PI/2);g.drawString(title+" (percentage points)",-440,30);g.rotate(Math.PI/2);
            for(int j=0;j<4;j++){
                double[] v=values.get(j),s=GroupValidation.stats(v);int center=225+j*230;
                java.util.function.DoubleToIntFunction y=d->bottom-(int)(d/limit*(bottom-top));
                g.setColor(new Color(140,153,165));g.setStroke(new BasicStroke(1.5f));g.drawLine(center,y.applyAsInt(s[2]),center,y.applyAsInt(s[3]));
                for(int i=0;i<v.length;i++){int xx=center-75+i*13;g.fillOval(xx-4,y.applyAsInt(v[i])-4,8,8);}
                g.drawLine(center-12,y.applyAsInt(s[2]),center+12,y.applyAsInt(s[2]));g.drawLine(center-12,y.applyAsInt(s[3]),center+12,y.applyAsInt(s[3]));
                g.setColor(Plots.BLUE);g.setStroke(new BasicStroke(6));g.drawLine(center,y.applyAsInt(s[0]-s[1]),center,y.applyAsInt(s[0]+s[1]));g.fillRect(center-7,y.applyAsInt(s[0])-7,14,14);
                g.setStroke(new BasicStroke(1));g.setColor(Color.DARK_GRAY);g.setFont(new Font("SansSerif",Font.BOLD,17));centerText(g,labels[j],center,590);
                g.setFont(new Font("SansSerif",Font.PLAIN,15));centerText(g,String.format(Locale.ROOT,"%.3f +/- %.3f",s[0],s[1]),center,618);centerText(g,String.format(Locale.ROOT,"Range %.3f - %.3f",s[2],s[3]),center,643);
            }
            g.setFont(new Font("SansSerif",Font.PLAIN,15));g.drawString("SD = sample standard deviation across rounds; overlapping holdouts, not confidence intervals.",40,701);
            g.drawString("Macro mean = arithmetic mean of the three mode metrics. Lower values indicate smaller errors.",40,727);
            Plots.save(c,dir.resolve("validation_"+title.toLowerCase(Locale.ROOT)+"_variability.png"));
        }
    }
}
