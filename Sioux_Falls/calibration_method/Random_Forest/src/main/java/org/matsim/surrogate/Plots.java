package org.matsim.surrogate;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.*;
import java.util.List;

/** Headless, exportable PNG figures; evaluation model only. */
final class Plots {
    static final int W=1100,H=760,L=110,R=1030,T=90,B=650;
    static final Color BLUE=new Color(35,105,180),ORANGE=new Color(225,130,40);
    record Canvas(BufferedImage image,Graphics2D g){}
    static Canvas canvas(String title,String subtitle){BufferedImage image=new BufferedImage(W,H,BufferedImage.TYPE_INT_RGB);Graphics2D g=image.createGraphics();g.setColor(Color.WHITE);g.fillRect(0,0,W,H);g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);g.setColor(Color.DARK_GRAY);g.setFont(new Font("SansSerif",Font.BOLD,23));g.drawString(title,40,35);g.setFont(new Font("SansSerif",Font.PLAIN,15));g.drawString(subtitle,40,63);return new Canvas(image,g);}
    static int x(double value,double min,double max){return L+(int)((value-min)/(max-min)*(R-L));}
    static int y(double value,double min,double max){return B-(int)((value-min)/(max-min)*(B-T));}
    static void axes(Graphics2D g,double xmin,double xmax,double ymin,double ymax,String xlabel,String ylabel){g.setFont(new Font("SansSerif",Font.PLAIN,15));for(int i=0;i<=5;i++){double xv=xmin+(xmax-xmin)*i/5,yv=ymin+(ymax-ymin)*i/5;int xx=x(xv,xmin,xmax),yy=y(yv,ymin,ymax);g.setColor(new Color(225,230,235));g.drawLine(xx,T,xx,B);g.drawLine(L,yy,R,yy);g.setColor(Color.DARK_GRAY);g.drawString(String.format(Locale.ROOT,"%.1f",xv),xx-18,B+25);g.drawString(String.format(Locale.ROOT,"%.1f",yv),L-65,yy+5);}g.setColor(Color.DARK_GRAY);g.drawRect(L,T,R-L,B-T);g.drawString(xlabel,L+300,B+65);g.rotate(-Math.PI/2);g.drawString(ylabel,-450,28);g.rotate(Math.PI/2);}
    static void save(Canvas c,Path path)throws Exception{c.g.dispose();ImageIO.write(c.image,"png",path.toFile());}
    static void write(Path out,List<Data.Sample> data,double[][] p,Pipeline.Metrics rf,Pipeline.Metrics baseline,double[] importance)throws Exception{
        write(out,data,p,rf,baseline,importance,"");
    }
    static void saveAnnotated(Canvas c,Path path,String note)throws Exception{
        if(!note.isEmpty()){c.g.setColor(Color.DARK_GRAY);c.g.setFont(new Font("SansSerif",Font.PLAIN,13));c.g.drawString(note,40,748);}save(c,path);
    }
    static double[] correlation(List<Data.Sample> data,double[][] p,int j){
        double a=0,b=0;for(int i=0;i<data.size();i++){a+=data.get(i).y()[j]/data.size();b+=p[i][j]/data.size();}
        double aa=0,bb=0,ab=0,sse=0;for(int i=0;i<data.size();i++){double x=data.get(i).y()[j]-a,y=p[i][j]-b;aa+=x*x;bb+=y*y;ab+=x*y;sse+=Math.pow(p[i][j]-data.get(i).y()[j],2);}
        return new double[]{aa>0&&bb>0?ab/Math.sqrt(aa*bb):Double.NaN,aa>0?1-sse/aa:Double.NaN};
    }
    static void write(Path out,List<Data.Sample> data,double[][] p,Pipeline.Metrics rf,Pipeline.Metrics baseline,double[] importance,String note)throws Exception{
        Path dir=out.resolve("plots");Files.createDirectories(dir);
        for(int j=0;j<3;j++){
            Canvas c=canvas("Actual vs. predicted: "+Data.MODES[j],"Held-out repetitions | Random Forest evaluation model | n="+data.size());Graphics2D g=c.g;
            axes(g,0,100,0,100,"Actual mode share (%)","Predicted mode share (%)");g.setColor(Color.GRAY);g.setStroke(new BasicStroke(2));g.drawLine(L,B,R,T);g.setColor(new Color(35,105,180,120));
            for(int i=0;i<data.size();i++)g.fillOval(x(data.get(i).y()[j]*100,0,100)-3,y(p[i][j]*100,0,100)-3,6,6);
            if(!note.isEmpty()){double[] stats=correlation(data,p,j);g.setColor(Color.DARK_GRAY);g.drawString(String.format(Locale.ROOT,"Pearson r = %.4f | R-squared = %.4f",stats[0],stats[1]),135,120);g.drawString(String.format(Locale.ROOT,"MAE = %.3f pp | RMSE = %.3f pp",rf.mae()[j],rf.rmse()[j]),135,145);}
            saveAnnotated(c,dir.resolve("actual_predicted_"+Data.MODES[j]+".png"),note);
            double max=1;for(int i=0;i<data.size();i++)max=Math.max(max,Math.abs((p[i][j]-data.get(i).y()[j])*100));max=Math.ceil(max);int bins=24;int[] counts=new int[bins];
            for(int i=0;i<data.size();i++){double e=(p[i][j]-data.get(i).y()[j])*100;int bin=Math.min(bins-1,(int)((e+max)/(2*max)*bins));counts[bin]++;}
            double ymax=Math.max(1,Arrays.stream(counts).max().orElse(1))*1.1;c=canvas("Prediction errors: "+Data.MODES[j],"Held-out RF predictions | error = predicted - actual | 24 equal-width bins");g=c.g;axes(g,-max,max,0,ymax,"Prediction error (pp)","Number of samples");g.setColor(BLUE);
            for(int k=0;k<bins;k++){int xx=x(-max+2*max*k/bins,-max,max),xx2=x(-max+2*max*(k+1)/bins,-max,max),yy=y(counts[k],0,ymax);g.fillRect(xx+1,yy,Math.max(1,xx2-xx-2),B-yy);}saveAnnotated(c,dir.resolve("error_distribution_"+Data.MODES[j]+".png"),note);
        }
        Canvas c=canvas("Feature importance","Evaluation training set | normalized mean decrease in joint squared error (MDI)");Graphics2D g=c.g;double max=Math.max(.01,Arrays.stream(importance).max().orElse(1));
        for(int j=0;j<6;j++){int yy=120+j*85;g.setColor(Color.DARK_GRAY);g.drawString(Data.FEATURES[j],35,yy+20);g.setColor(BLUE);g.fillRect(470,yy,(int)(importance[j]/max*480),30);g.setColor(Color.DARK_GRAY);g.drawString(String.format(Locale.ROOT,"%.4f",importance[j]),970,yy+22);}g.drawString("MDI may favor features with more candidate split points; it is not causal importance.",40,710);saveAnnotated(c,dir.resolve("feature_importance.png"),note);
        for(boolean mae:new boolean[]{true,false}){
            double[] a=mae?rf.mae():rf.rmse(),b=mae?baseline.mae():baseline.rmse();double maxError=1;for(double v:a)maxError=Math.max(maxError,v);for(double v:b)maxError=Math.max(maxError,v);maxError*=1.15;
            String metric=mae?"MAE":"RMSE";c=canvas(metric+": Random Forest vs. Mean Predictor","Identical held-out samples | blue = Random Forest, orange = training-mean baseline");g=c.g;axes(g,0,4,0,maxError,"Mode / arithmetic mean",metric+" (pp)");
            for(int j=0;j<4;j++){double av=j==3?(mae?rf.meanMae():rf.meanRmse()):a[j],bv=j==3?(mae?baseline.meanMae():baseline.meanRmse()):b[j];int xx=x(j+.5,0,4);g.setColor(BLUE);int yy=y(av,0,maxError);g.fillRect(xx-65,yy,60,B-yy);g.setColor(ORANGE);yy=y(bv,0,maxError);g.fillRect(xx+5,yy,60,B-yy);g.setColor(Color.DARK_GRAY);g.drawString(j==3?"Macro mean":Data.MODES[j],xx-35,B+45);}saveAnnotated(c,dir.resolve(metric.toLowerCase(Locale.ROOT)+"_comparison.png"),note);
        }
    }
}
