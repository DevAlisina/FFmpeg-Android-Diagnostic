package org.kudopixel.ffmpegdiagnostic;
import android.content.Context;
import android.graphics.*;
import android.os.*;
import android.view.View;
import java.io.*;
import java.util.concurrent.*;

final class StyledSubtitleView extends View {
 interface Result {void done(String error);}
 private static native long nativeOpen(String path,String fonts,int stream,int w,int h,int originalW,int originalH)throws IOException;
 private static native int nativeRender(long handle,long ms,Bitmap bitmap);
 private static native void nativeClose(long handle);
 static native String nativeTracks(String path);
 static void load(){for(String n:new String[]{"c++_shared","avutil","swresample","swscale","avcodec","avformat","avfilter","avdevice","diagnostic"})System.loadLibrary(n);}
 private final ExecutorService worker=Executors.newSingleThreadExecutor();
 private final Paint paint=new Paint(Paint.FILTER_BITMAP_FLAG);
 private Bitmap displayed;
 private long handle;
 private volatile int revision;
 private boolean pending,closed;
 private File file,fonts;
 private int stream=-1,ow,oh,rw,rh;
 private long position;
 private int failures;
 private Result callback;
 StyledSubtitleView(Context c){super(c);setLayerType(View.LAYER_TYPE_NONE,null);setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);}
 void configure(File path,File fontDir,int track,int originalW,int originalH,Result result){
  file=path;fonts=fontDir;stream=track;ow=originalW;oh=originalH;callback=result;failures=0;rebuild();
 }
 private void rebuild(){
  int rev=++revision;displayed=null;invalidate();
  if(closed)return;
  File p=file,d=fonts;int idx=stream,x=ow,y=oh;
  int w=getWidth(),h=getHeight();if(w>1920||h>1080){float scale=Math.min(1920f/w,1080f/h);w=Math.max(1,Math.round(w*scale));h=Math.max(1,Math.round(h*scale));}
  rw=w;rh=h;final int width=w,height=h;
  worker.execute(()->{
   if(handle!=0){nativeClose(handle);handle=0;}
   if(rev!=revision||p==null||width<1||height<1)return;
   String error=null;try{load();handle=nativeOpen(p.getPath(),d==null?"":d.getPath(),idx,width,height,x,y);}catch(Exception|LinkageError e){error=e.toString();}
   final String err=error;post(()->{if(rev!=revision||closed)return;if(callback!=null){Result cb=callback;callback=null;cb.done(err);}if(err==null)render(position);});
  });
 }
 @Override protected void onSizeChanged(int w,int h,int oldw,int oldh){super.onSizeChanged(w,h,oldw,oldh);if(file!=null&&!closed)rebuild();}
 void render(long ms){
  position=ms;if(closed||file==null||pending||rw<1||rh<1||failures>3)return;
  pending=true;int rev=revision,w=rw,h=rh;long at=Math.max(0,ms);
  worker.execute(()->{
   Bitmap bitmap=null;int error=0;
   if(rev==revision&&handle!=0){try{bitmap=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);error=nativeRender(handle,at,bitmap);}catch(RuntimeException|OutOfMemoryError ex){error=-1;}}
   final Bitmap result=bitmap;final int code=error;
   post(()->{pending=false;if(closed||rev!=revision){if(result!=null)result.recycle();return;}if(code<0){failures++;if(result!=null)result.recycle();return;}if(result!=null){displayed=result;invalidate();}});
  });
 }
 @Override protected void onDraw(Canvas c){super.onDraw(c);if(displayed!=null&&!displayed.isRecycled())c.drawBitmap(displayed,null,new Rect(0,0,getWidth(),getHeight()),paint);}
 void clear(){file=null;callback=null;rebuild();}
 void close(){if(closed)return;closed=true;revision++;displayed=null;worker.execute(()->{if(handle!=0){nativeClose(handle);handle=0;}});worker.shutdown();}
}
