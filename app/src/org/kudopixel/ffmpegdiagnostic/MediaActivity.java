package org.kudopixel.ffmpegdiagnostic;

import android.app.Activity;
import android.os.Bundle;
import android.content.Intent;
import android.net.Uri;
import android.database.Cursor;
import android.provider.OpenableColumns;
import android.widget.*;
import android.view.View;
import android.view.WindowManager;
import java.io.*;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;

public class MediaActivity extends Activity {
    private static final String[][] PRESETS={
        {"MP4 • H.264 / AAC","mp4","mp4","libx264","aac","video/mp4"},
        {"MP4 • H.265 / AAC","mp4","mp4","libx265","aac","video/mp4"},
        {"MP4 • H.264 (MediaCodec)","mp4","mp4","h264_mediacodec","aac","video/mp4"},
        {"MP4 • H.265 (MediaCodec)","mp4","mp4","hevc_mediacodec","aac","video/mp4"},
        {"WebM • VP9 / Opus","webm","webm","libvpx-vp9","libopus","video/webm"},
        {"MKV • AV1 / Opus","matroska","mkv","libaom-av1","libopus","video/x-matroska"},
        {"MKV • Stream copy","matroska","mkv","copy","copy","video/x-matroska"},
        {"MP4 • Stream copy","mp4","mp4","copy","copy","video/mp4"},
        {"MP4 • Video only","mp4","mp4","libx264","none","video/mp4"},
        {"M4A • AAC","ipod","m4a","none","aac","audio/mp4"},
        {"MP3","mp3","mp3","none","libmp3lame","audio/mpeg"},
        {"Opus","ogg","opus","none","libopus","audio/ogg"},
        {"Vorbis","ogg","ogg","none","libvorbis","audio/ogg"},
        {"FLAC","flac","flac","none","flac","audio/flac"},
        {"WAV • PCM 16-bit","wav","wav","none","pcm_s16le","audio/wav"}
    };
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private volatile boolean cancelled;
    private boolean busy;
    private Uri source;
    private String filename="media";
    private TextView fileLabel,status,details;
    private Spinner format,size,rate,quality,videoRate,audioRate;
    private Button choose,run,cancel;
    private ProgressBar progress;
    private File completed;
    private String[] selected;
    private static native void nativeReset();
    private static native void nativeCancel();
    private native String nativeConvert(String input,String output,String fmt,String video,String audio,int width,int fps,int quality,int vb,int ab);
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private TextView label(LinearLayout root,String s){TextView t=new TextView(this);t.setText(s);t.setTextSize(14);t.setPadding(0,dp(12),0,dp(4));root.addView(t);return t;}
    private Spinner spinner(LinearLayout root,String label,String... items){
        label(root,label);Spinner s=new Spinner(this);ArrayAdapter<String> a=new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,items);s.setAdapter(a);root.addView(s,new LinearLayout.LayoutParams(-1,dp(48)));return s;
    }
    private Button button(LinearLayout root,String text){Button b=new Button(this);b.setText(text);b.setAllCaps(false);root.addView(b);return b;}
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        ScrollView scroll=new ScrollView(this);LinearLayout root=new LinearLayout(this);root.setOrientation(1);root.setPadding(dp(20),dp(16),dp(20),dp(24));scroll.addView(root);setContentView(scroll);
        TextView title=label(root,"Media converter");title.setTextSize(26);
        choose=button(root,"Select media");fileLabel=label(root,"No file selected");
        String[] names=new String[PRESETS.length];for(int i=0;i<names.length;i++)names[i]=PRESETS[i][0];
        format=spinner(root,"Output format",names);
        size=spinner(root,"Maximum video width","Original","1920 px","1280 px","854 px","640 px","426 px");
        rate=spinner(root,"Frame rate limit","Original","60 fps","30 fps","24 fps","15 fps");
        quality=spinner(root,"Constant quality (CRF)","18 • High","23 • Balanced","28 • Smaller","32 • Low");quality.setSelection(1);
        videoRate=spinner(root,"Video bitrate","Automatic","500 kbps","1000 kbps","2000 kbps","4000 kbps","8000 kbps");
        audioRate=spinner(root,"Audio bitrate","64 kbps","96 kbps","128 kbps","192 kbps","256 kbps","320 kbps");audioRate.setSelection(2);
        run=button(root,"Convert");run.setEnabled(false);cancel=button(root,"Cancel");cancel.setEnabled(false);
        progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);progress.setMax(100);root.addView(progress);
        status=label(root,"Ready");details=label(root,"");details.setTextIsSelectable(true);
        choose.setOnClickListener(v->{Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.setType("*/*");i.putExtra(Intent.EXTRA_MIME_TYPES,new String[]{"video/*","audio/*","image/*","application/octet-stream"});i.addCategory(Intent.CATEGORY_OPENABLE);i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);startActivityForResult(i,21);});
        run.setOnClickListener(v->start());
        cancel.setOnClickListener(v->{cancelled=true;nativeCancel();status.setText("Cancelling…");});
        format.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){public void onNothingSelected(AdapterView<?> p){}public void onItemSelected(AdapterView<?>p,View v,int pos,long id){refresh();}});
        videoRate.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){public void onNothingSelected(AdapterView<?> p){}public void onItemSelected(AdapterView<?>p,View v,int pos,long id){refresh();}});
        try{for(String n:new String[]{"c++_shared","avutil","swresample","swscale","avcodec","avformat","avfilter","avdevice","diagnostic"})System.loadLibrary(n);}catch(LinkageError e){status.setText("Native library unavailable");details.setText(e.toString());choose.setEnabled(false);}
        if(state!=null){String s=state.getString("source");if(s!=null){source=Uri.parse(s);filename=state.getString("filename","media");fileLabel.setText(filename);}}
        refresh();
    }
    private void refresh(){
        String[] p=PRESETS[format.getSelectedItemPosition()];boolean video=!p[3].equals("none")&&!p[3].equals("copy");
        size.setEnabled(!busy&&video);rate.setEnabled(!busy&&video);videoRate.setEnabled(!busy&&video);
        quality.setEnabled(!busy&&video&&!p[3].endsWith("mediacodec")&&videoRate.getSelectedItemPosition()==0);
        audioRate.setEnabled(!busy&&!p[4].equals("none")&&!p[4].equals("copy")&&!p[4].equals("flac")&&!p[4].equals("pcm_s16le"));
        format.setEnabled(!busy);choose.setEnabled(!busy);run.setEnabled(!busy&&source!=null);cancel.setEnabled(busy);
    }
    @Override protected void onSaveInstanceState(Bundle state){super.onSaveInstanceState(state);if(source!=null)state.putString("source",source.toString());state.putString("filename",filename);}
    private void start(){
        if(busy||source==null)return;
        final Uri input=source;final String[] p=PRESETS[format.getSelectedItemPosition()];selected=p;
        int w=new int[]{0,1920,1280,854,640,426}[size.getSelectedItemPosition()];
        int f=new int[]{0,60,30,24,15}[rate.getSelectedItemPosition()];
        int q=new int[]{18,23,28,32}[quality.getSelectedItemPosition()];
        int vb=new int[]{0,500,1000,2000,4000,8000}[videoRate.getSelectedItemPosition()];
        int ab=new int[]{64,96,128,192,256,320}[audioRate.getSelectedItemPosition()];
        busy=true;cancelled=false;nativeReset();refresh();progress.setProgress(0);progress.setIndeterminate(true);status.setText("Reading source…");details.setText("");
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        worker.execute(()->{
            File in=null,out=null;
            try{
                in=File.createTempFile("source-",".media",getCacheDir());
                try(InputStream src=getContentResolver().openInputStream(input);OutputStream dst=new FileOutputStream(in)){if(src==null)throw new IOException("Source unavailable");copy(src,dst);}
                if(cancelled)throw new InterruptedIOException("Cancelled");
                out=File.createTempFile("converted-","."+p[2],getCacheDir());
                runOnUiThread(()->{status.setText("Converting…");progress.setIndeterminate(false);});
                long begin=System.nanoTime();String error=nativeConvert(in.getAbsolutePath(),out.getAbsolutePath(),p[1],p[3],p[4],w,f,q,vb,ab);
                if(cancelled)throw new InterruptedIOException("Cancelled");
                if(error!=null)throw new IOException(error);
                if(out.length()==0)throw new IOException("Empty output");
                final long sourceBytes=in.length(),bytes=out.length(),ms=(System.nanoTime()-begin)/1000000;
                completed=out;out=null;
                runOnUiThread(()->{status.setText("Conversion complete");progress.setProgress(100);details.setText(String.format(java.util.Locale.US,"Input: %,d bytes\nOutput: %,d bytes\nTime: %.2f s",sourceBytes,bytes,ms/1000.0));Intent save=new Intent(Intent.ACTION_CREATE_DOCUMENT);save.setType(p[5]);save.addCategory(Intent.CATEGORY_OPENABLE);save.putExtra(Intent.EXTRA_TITLE,basename(filename)+"."+p[2]);startActivityForResult(save,22);});
            }catch(Exception e){final String message=e.getMessage();runOnUiThread(()->{status.setText(cancelled?"Cancelled":"Conversion failed");details.setText(message);finishJob();});}
            finally{if(in!=null)in.delete();if(out!=null)out.delete();}
        });
    }
    private String basename(String name){int i=name.lastIndexOf('.');return (i>0?name.substring(0,i):name).replace('/','_');}
    private void copy(InputStream in,OutputStream out)throws IOException{
        byte[] buf=new byte[128*1024];int n;while((n=in.read(buf))!=-1){if(cancelled)throw new InterruptedIOException("Cancelled");out.write(buf,0,n);}out.flush();
    }
    public void onNativeProgress(int value){runOnUiThread(()->{progress.setIndeterminate(false);progress.setProgress(value);});}
    private void finishJob(){busy=false;progress.setIndeterminate(false);getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);refresh();}
    @Override protected void onActivityResult(int req,int result,Intent data){
        super.onActivityResult(req,result,data);
        if(req==21&&result==RESULT_OK&&data!=null){
            source=data.getData();if(source==null)return;
            try{getContentResolver().takePersistableUriPermission(source,data.getFlags()&Intent.FLAG_GRANT_READ_URI_PERMISSION);}catch(SecurityException ignored){}
            filename="media";try(Cursor c=getContentResolver().query(source,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)){if(c!=null&&c.moveToFirst()&&c.getString(0)!=null)filename=c.getString(0);}catch(Exception ignored){}
            fileLabel.setText(filename);status.setText("Ready");refresh();
        }else if(req==22){
            if(result!=RESULT_OK||data==null||data.getData()==null){if(completed!=null)completed.delete();completed=null;status.setText("Output discarded");finishJob();return;}
            final Uri dest=data.getData();final File file=completed;
            if(file==null){status.setText("Output unavailable");finishJob();return;}
            status.setText("Saving output…");cancel.setEnabled(false);
            worker.execute(()->{
                String error=null;try{SafOutput.write(getContentResolver(),dest,()->new FileInputStream(file),file.length());}catch(Exception e){error=e.toString();}
                final String msg=error;if(msg==null){file.delete();completed=null;}runOnUiThread(()->{status.setText(msg==null?"Output saved":"Save failed");if(msg!=null){details.setText(msg);new android.app.AlertDialog.Builder(this).setTitle("Save failed").setMessage(msg).setPositiveButton("Retry",(d,w)->{Intent save=new Intent(Intent.ACTION_CREATE_DOCUMENT);save.setType(selected[5]);save.addCategory(Intent.CATEGORY_OPENABLE);save.putExtra(Intent.EXTRA_TITLE,basename(filename)+"."+selected[2]);startActivityForResult(save,22);}).setNegativeButton("Discard",(d,w)->{file.delete();completed=null;finishJob();}).setCancelable(false).show();}else finishJob();});
            });
        }
    }
    @Override public void onBackPressed(){if(busy){new android.app.AlertDialog.Builder(this).setTitle("Cancel conversion?").setNegativeButton("Continue",null).setPositiveButton("Cancel",(d,w)->{cancelled=true;nativeCancel();}).show();}else super.onBackPressed();}
    @Override protected void onDestroy(){if(busy){cancelled=true;nativeCancel();}worker.shutdown();super.onDestroy();}
}
