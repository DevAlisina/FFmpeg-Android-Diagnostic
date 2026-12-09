package org.kudopixel.ffmpegdiagnostic;
import android.content.Context;
import android.graphics.*;
import android.view.View;
public final class PlayerIcon extends View {
 private String kind;private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
 public PlayerIcon(Context c,String k,String desc){super(c);kind=k;setContentDescription(desc);setClickable(true);setFocusable(true);}
 public void setKind(String k){kind=k;setContentDescription(k.equals("pause")?"Pause":k.equals("play")?"Play":k);invalidate();}
 private void line(Canvas c,float x,float y,float a,float b){c.drawLine(x,y,a,b,p);}
 @Override protected void onDraw(Canvas c){super.onDraw(c);float z=Math.min(getWidth(),getHeight())*(kind.equals("play")||kind.equals("pause")?.52f:.48f)/24f;c.save();c.translate((getWidth()-24*z)/2,(getHeight()-24*z)/2);c.scale(z,z);p.setColor(Color.WHITE);p.setStrokeWidth(1.8f);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);p.setStyle(Paint.Style.STROKE);
 switch(kind){
 case "back":line(c,19,12,5,12);line(c,5,12,12,5);line(c,5,12,12,19);break;
 case "play":p.setStyle(Paint.Style.FILL);Path a=new Path();a.moveTo(7,3);a.lineTo(21,12);a.lineTo(7,21);a.close();c.drawPath(a,p);break;
 case "pause":p.setStyle(Paint.Style.FILL);c.drawRoundRect(5,4,9,20,1,1,p);c.drawRoundRect(15,4,19,20,1,1,p);break;
 case "cc":c.drawRoundRect(2,4,22,20,3,3,p);c.drawArc(5,8,11,16,45,270,false,p);c.drawArc(13,8,19,16,45,270,false,p);break;
 case "audio":Path b=new Path();b.moveTo(3,9);b.lineTo(7,9);b.lineTo(12,5);b.lineTo(12,19);b.lineTo(7,15);b.lineTo(3,15);b.close();c.drawPath(b,p);c.drawArc(9,7,19,17,-60,120,false,p);c.drawArc(5,3,23,21,-55,110,false,p);break;
 case "folder":Path f=new Path();f.moveTo(2,7);f.lineTo(2,5);f.lineTo(9,5);f.lineTo(12,8);f.lineTo(22,8);f.lineTo(20,20);f.lineTo(3,20);f.close();c.drawPath(f,p);break;
 case "info":c.drawCircle(12,12,9,p);line(c,12,11,12,17);p.setStyle(Paint.Style.FILL);c.drawCircle(12,7.5f,1,p);break;
 default:p.setStyle(Paint.Style.FILL);for(int y=5;y<=19;y+=7)c.drawCircle(12,y,1.6f,p);
 }c.restore();}
}
