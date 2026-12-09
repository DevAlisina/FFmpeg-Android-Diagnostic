package org.kudopixel.ffmpegdiagnostic;
import android.app.Activity;
import android.os.Bundle;
import android.os.Build;
import android.os.Process;
import android.content.Intent;
import android.graphics.Color;
import android.media.MediaCodecList;
import android.media.MediaCodecInfo;
import android.widget.*;
import android.view.View;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;

public class MainActivity extends Activity {
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private TextView output, status;
    private Button run, export;
    private JSONObject report;
    private byte[] exportSnapshot;
    private boolean loaded;
    private static native String nativeRun(boolean full);
    private static final String[] LIBS={"c++_shared","avutil","swresample","swscale","avcodec","avformat","avfilter","avdevice","diagnostic"};
    private int dp(int v){return (int)(v*getResources().getDisplayMetrics().density+.5f);}
    @Override public void onCreate(Bundle b){
        super.onCreate(b);
        if(b!=null)exportSnapshot=b.getByteArray("exportSnapshot");
        LinearLayout root=new LinearLayout(this); root.setOrientation(1); root.setPadding(dp(16),dp(16),dp(16),dp(12));
        root.setBackgroundColor(Color.rgb(245,247,250));
        TextView title=new TextView(this); title.setText("FFmpeg Diagnostic"); title.setTextSize(26); title.setTextColor(0xff142337); root.addView(title);
        status=new TextView(this); status.setText("ARM64 • Native SDK laboratory"); root.addView(status);
        run=new Button(this); run.setText("Run comprehensive tests"); root.addView(run);
        Button quick=new Button(this); quick.setText("Quick inventory"); root.addView(quick);
        export=new Button(this); export.setText("Export JSON report"); export.setEnabled(false); root.addView(export);
        Button media=new Button(this);media.setText("Media converter");root.addView(media,2);
        media.setOnClickListener(v->startActivity(new Intent(this,MediaActivity.class)));
        Button update=new Button(this); update.setText("Install base APK update"); root.addView(update);
        update.setOnClickListener(v->Updater.choose(this));
        ScrollView sc=new ScrollView(this); output=new TextView(this); output.setTextIsSelectable(true); output.setTypeface(android.graphics.Typeface.MONOSPACE); output.setTextSize(12); output.setPadding(dp(8),dp(8),dp(8),dp(8)); sc.addView(output); root.addView(sc,new LinearLayout.LayoutParams(-1,0,1));
        setContentView(root);
        run.setOnClickListener(v->start(true)); quick.setOnClickListener(v->start(false));
        export.setOnClickListener(v->{if(report==null)return;try{exportSnapshot=report.toString(2).getBytes(StandardCharsets.UTF_8);}catch(JSONException e){status.setText("Report serialization failed");return;}Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT); i.setType("application/json"); i.addCategory(Intent.CATEGORY_OPENABLE); i.putExtra(Intent.EXTRA_TITLE,"ffmpeg-diagnostic.json"); i.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION);startActivityForResult(i,7);});
        start(false);
    }
    private boolean busy;
    private void start(boolean full){
        if(busy)return; busy=true; run.setEnabled(false); export.setEnabled(false); status.setText("Running tests…");
        worker.execute(()->{
            JSONObject r=new JSONObject();
            try{
                r.put("device",Build.MODEL); r.put("android",Build.VERSION.RELEASE); r.put("api",Build.VERSION.SDK_INT); r.put("64bit",Process.is64Bit()); r.put("abis",new JSONArray(java.util.Arrays.asList(Build.SUPPORTED_ABIS)));
                JSONArray libs=new JSONArray(); boolean ok=true;
                for(String lib:LIBS){JSONObject e=new JSONObject(); e.put("name",lib); long t=System.nanoTime(); try{System.loadLibrary(lib); e.put("ok",true);}catch(LinkageError|SecurityException ex){e.put("ok",false);e.put("error",ex.toString());ok=false;} e.put("ms",(System.nanoTime()-t)/1e6); libs.put(e);}
                loaded=ok; r.put("libraries",libs);
                JSONArray codecs=new JSONArray();
                for(MediaCodecInfo c:new MediaCodecList(MediaCodecList.ALL_CODECS).getCodecInfos()){
                    JSONObject e=new JSONObject();e.put("name",c.getName());e.put("encoder",c.isEncoder());e.put("types",new JSONArray(java.util.Arrays.asList(c.getSupportedTypes())));
                    if(Build.VERSION.SDK_INT>=29){e.put("hardware",c.isHardwareAccelerated());e.put("software",c.isSoftwareOnly());} codecs.put(e);
                }
                r.put("android_media_codecs",codecs);
                if(loaded)r.put("native",new JSONObject(nativeRun(full)));
            }catch(Throwable e){try{r.put("error",e.toString());}catch(JSONException ignored){}}
            final JSONObject result=r;
            runOnUiThread(()->{report=result;try{output.setText(result.toString(2));}catch(JSONException e){output.setText(result.toString());}status.setText("Tests finished — inspect per-test results");busy=false;run.setEnabled(true);export.setEnabled(true);});
        });
    }
    @Override protected void onActivityResult(int req,int code,Intent data){super.onActivityResult(req,code,data);if(req==8&&code==RESULT_OK&&data!=null){Updater.install(this,data.getData(),worker);return;}if(req==7&&code==RESULT_OK&&data!=null&&data.getData()!=null){final android.net.Uri uri=data.getData();byte[] bytes=exportSnapshot;if(bytes==null&&report!=null)bytes=report.toString().getBytes(StandardCharsets.UTF_8);final byte[] payload=bytes;if(payload==null||payload.length==0){status.setText("No report available");return;}worker.execute(()->{String error=null;try(OutputStream s=getContentResolver().openOutputStream(uri,"wt")){if(s==null)throw new IOException("Destination unavailable");s.write(payload);s.flush();}catch(Exception e){error=e.toString();}final String msg=error;runOnUiThread(()->status.setText(msg==null?"Report saved · "+payload.length+" bytes":"Export failed: "+msg));});}}
    @Override protected void onSaveInstanceState(Bundle b){super.onSaveInstanceState(b);if(exportSnapshot!=null&&exportSnapshot.length<500000)b.putByteArray("exportSnapshot",exportSnapshot);}
    @Override protected void onDestroy(){worker.shutdown();super.onDestroy();}
}
