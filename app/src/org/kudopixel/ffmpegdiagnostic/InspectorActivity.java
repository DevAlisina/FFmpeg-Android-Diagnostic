package org.kudopixel.ffmpegdiagnostic;
import android.app.*;
import android.os.*;
import android.content.*;
import android.net.Uri;
import android.graphics.*;
import android.media.*;
import android.provider.MediaStore;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;

public class InspectorActivity extends Activity {
 private final ExecutorService worker=Executors.newSingleThreadExecutor();
 private TextView status,output;
 private ImageView preview;
 private EditText position;
 private Uri first;
 private File pending;
 private String mode,extension="json",mime="application/json";
 private static native String nativeInspect(String path);
 private static native String nativeCompare(String a,String b);
 private static native String nativeFrame(String a,String b,long ms);
 private static native String nativeSubtitle(String a,String b,String format);
 private static native String nativeImage(String a,String b,String codec);
 private static native String nativeStreamInfo(String url);
 private Button button(LinearLayout root,String name,Runnable r){Button b=new Button(this);b.setText(name);b.setAllCaps(false);root.addView(b);b.setOnClickListener(v->r.run());return b;}
 @Override public void onCreate(Bundle b){super.onCreate(b);mode=getIntent().getStringExtra("tool");if(mode==null)mode="inspect";
 ScrollView sc=new ScrollView(this);LinearLayout root=new LinearLayout(this);root.setOrientation(1);root.setPadding(20,16,20,20);sc.addView(root);setContentView(sc);
 TextView title=new TextView(this);title.setTextSize(26);title.setText(mode.equals("frame")?"Image tools":mode.equals("quality")?"Quality analysis":mode.equals("subtitle")?"Subtitle tools":mode.equals("capture")?"Capture":mode.equals("stream")?"Stream preview":"Media inspector");root.addView(title);
 status=new TextView(this);status.setText("Ready");root.addView(status);output=new TextView(this);output.setTextIsSelectable(true);output.setTypeface(android.graphics.Typeface.MONOSPACE);preview=new ImageView(this);preview.setAdjustViewBounds(true);
 if(mode.equals("capture")){
  button(root,"Record video",()->capture(MediaStore.ACTION_VIDEO_CAPTURE));button(root,"Record audio",()->capture(MediaStore.Audio.Media.RECORD_SOUND_ACTION));
 }else if(mode.equals("stream")){
  EditText url=new EditText(this);url.setHint("HTTPS media URL");url.setSingleLine();root.addView(url);
  button(root,"Open stream",()->{try{Uri u=Uri.parse(url.getText().toString().trim());if(!"https".equals(u.getScheme())||u.getHost()==null)throw new IllegalArgumentException("HTTPS URL required");Intent i=new Intent(this,PlayerActivity.class);i.setData(u);startActivity(i);}catch(Exception e){status.setText(e.toString());}});
 }else{
  if(mode.equals("frame")){position=new EditText(this);position.setHint("Frame position (seconds)");position.setInputType(8194);position.setText("0");root.addView(position);button(root,"Extract PNG frame",()->pick(41));button(root,"Convert to JPEG",()->pick(45));button(root,"Convert to WebP",()->pick(46));}
  else if(mode.equals("subtitle")){button(root,"Convert to SRT",()->pick(47));button(root,"Convert to WebVTT",()->pick(48));}
  else if(mode.equals("quality")){button(root,"Select reference",()->pick(41));button(root,"Select comparison",()->{if(first!=null)pick(42);else status.setText("Select reference first");});}
  else button(root,"Open media",()->pick(41));
 }
 button(root,"Save result",()->{if(pending==null||!pending.isFile()){status.setText("No result available");return;}Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT);i.setType(mime);i.addCategory(Intent.CATEGORY_OPENABLE);i.putExtra(Intent.EXTRA_TITLE,"media-result."+extension);startActivityForResult(i,43);});
 root.addView(preview);root.addView(output);
 }
 private void capture(String action){try{startActivityForResult(new Intent(action),44);}catch(Exception e){status.setText("Capture application unavailable");}}
 private void pick(int req){Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.setType("*/*");i.addCategory(Intent.CATEGORY_OPENABLE);i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);startActivityForResult(i,req);}
 private File stage(Uri u)throws IOException{File f=File.createTempFile("inspect-",".media",getCacheDir());try(InputStream in=getContentResolver().openInputStream(u);OutputStream out=new FileOutputStream(f)){if(in==null)throw new IOException("Source unavailable");byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1)out.write(b,0,n);return f;}catch(IOException|RuntimeException e){f.delete();throw e;}}
 private void setResult(File f,String ext,String type,String message){if(pending!=null)pending.delete();pending=f;extension=ext;mime=type;output.setText(message);status.setText("Complete");}
 private void process(Uri u,int req){status.setText("Processing…");final Uri reference=first;final String seconds=position==null?"0":position.getText().toString();
 worker.execute(()->{File a=null,b=null,result=null;try{
 for(String n:new String[]{"c++_shared","avutil","swresample","swscale","avcodec","avformat","avfilter","avdevice","diagnostic"})System.loadLibrary(n);
 a=stage(u);String text,ext="json",type="application/json";boolean binary=false;
 if(mode.equals("quality")&&req==42){b=stage(reference);text=nativeCompare(b.getPath(),a.getPath());}
 else if(mode.equals("frame")){ext=req==45?"jpg":req==46?"webp":"png";type="image/"+(ext.equals("jpg")?"jpeg":ext);result=File.createTempFile("result-","."+ext,getCacheDir());long ms=Math.round(Double.parseDouble(seconds)*1000);String e=req==41?nativeFrame(a.getPath(),result.getPath(),ms):nativeImage(a.getPath(),result.getPath(),ext.equals("jpg")?"mjpeg":"libwebp");if(e!=null)throw new IOException(e);text="Image created";binary=true;}
 else if(mode.equals("subtitle")){ext=req==47?"srt":"vtt";type="text/plain";result=File.createTempFile("result-","."+ext,getCacheDir());String e=nativeSubtitle(a.getPath(),result.getPath(),req==47?"srt":"webvtt");if(e!=null)throw new IOException(e);text="Subtitle converted";binary=true;}
 else text=nativeInspect(a.getPath());
 if(!binary){result=File.createTempFile("report-",".json",getCacheDir());try(OutputStream out=new FileOutputStream(result)){out.write(text.getBytes(StandardCharsets.UTF_8));}}
 if(result.length()==0)throw new IOException("Empty result");final File f=result;result=null;final String ex=ext,mi=type,tx=text;runOnUiThread(()->{if(isDestroyed()){f.delete();return;}setResult(f,ex,mi,tx);if(mi.startsWith("image/")){BitmapFactory.Options bounds=new BitmapFactory.Options();bounds.inJustDecodeBounds=true;BitmapFactory.decodeFile(f.getPath(),bounds);BitmapFactory.Options opts=new BitmapFactory.Options();opts.inSampleSize=Math.max(1,Math.max(bounds.outWidth,bounds.outHeight)/1024);preview.setImageBitmap(BitmapFactory.decodeFile(f.getPath(),opts));}});
 }catch(Exception|LinkageError e){runOnUiThread(()->{status.setText("Operation failed");output.setText(e.toString());});}finally{if(a!=null)a.delete();if(b!=null)b.delete();if(result!=null)result.delete();}});}
 @Override protected void onActivityResult(int req,int res,Intent data){super.onActivityResult(req,res,data);if(res!=RESULT_OK||data==null||data.getData()==null)return;Uri u=data.getData();if(req==43){final File file=pending;if(file==null)return;worker.execute(()->{try{SafOutput.write(getContentResolver(),u,()->new FileInputStream(file),file.length());runOnUiThread(()->status.setText("Result saved"));}catch(Exception e){runOnUiThread(()->status.setText(e.toString()));}});}else if(mode.equals("quality")&&req==41){first=u;status.setText("Reference selected");}else if(req==44){Intent i=new Intent(this,PlayerActivity.class);i.setData(u);i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);startActivity(i);}else process(u,req);}
 @Override protected void onDestroy(){worker.shutdown();if(pending!=null)pending.delete();super.onDestroy();}
}
