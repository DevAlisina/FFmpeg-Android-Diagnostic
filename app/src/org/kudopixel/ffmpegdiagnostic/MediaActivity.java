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
    private final java.util.ArrayDeque<Uri> batchQueue=new java.util.ArrayDeque<>();
    private boolean batchMode;
    private int batchDone;
    private boolean openAdvanced;
    private String filename="media";
    private TextView fileLabel,status,details;
    private Spinner format,size,rate,quality,videoRate,audioRate,container,videoEncoder,audioEncoder;
    private EditText videoOptions,audioOptions,muxOptions,videoFilters,audioFilters,pixel,sampleRate,channels,threads,gop,videoIndex,audioIndex,startTime,endTime;
    private CheckBox custom,metadata;
    private LinearLayout advanced;
    private org.json.JSONObject catalog;
    private boolean nativeReady;
    private static native String nativeCatalog();
    private static native String nativeOptions(String kind,String name);
    private Button choose,run,cancel;
    private ProgressBar progress;
    private File completed;
    private String[] selected;
    private static native void nativeReset();
    private static native void nativeCancel();
    private native String nativeConvert(String input,String output,String fmt,String video,String audio,int width,int fps,int quality,int vb,int ab,String vopts,String aopts,String mopts,String vf,String af,String pix,int sampleRate,int channels,int threads,int gop,int vi,int ai,long startMs,long endMs,boolean metadata);
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private TextView label(LinearLayout root,String s){TextView t=new TextView(this);t.setText(s);t.setTextSize(14);t.setPadding(0,dp(12),0,dp(4));root.addView(t);return t;}
    private Spinner spinner(LinearLayout root,String label,String... items){
        label(root,label);Spinner s=new Spinner(this);ArrayAdapter<String> a=new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,items);s.setAdapter(a);root.addView(s,new LinearLayout.LayoutParams(-1,dp(48)));return s;
    }
    private Button button(LinearLayout root,String text){Button b=new Button(this);b.setText(text);b.setAllCaps(false);root.addView(b);return b;}
    private EditText field(LinearLayout root,String title,String hint,boolean multiline){
        label(root,title);EditText e=new EditText(this);e.setTextSize(15);e.setHint(hint);e.setSingleLine(!multiline);if(multiline)e.setMinLines(2);root.addView(e);return e;
    }
    private String value(EditText e){return e.getText().toString().trim();}
    private int number(EditText e,int fallback,int min,int max){
        String s=value(e);if(s.isEmpty())return fallback;int n=Integer.parseInt(s);if(n<min||n>max)throw new IllegalArgumentException("Value out of range: "+s);return n;
    }
    private long time(EditText e){String s=value(e);if(s.isEmpty())return 0;double n=Double.parseDouble(s);if(!Double.isFinite(n)||n<0||n>864000)throw new IllegalArgumentException("Invalid time");return Math.round(n*1000);}
    private String[] names(org.json.JSONArray a,boolean special){
        java.util.ArrayList<String> values=new java.util.ArrayList<>();if(special){values.add("none");values.add("copy");}
        for(int i=0;i<a.length();i++)values.add(a.optString(i));return values.toArray(new String[0]);
    }
    private String current(Spinner s){return s.getSelectedItem()==null?"":s.getSelectedItem().toString();}
    private void select(Spinner s,String name){for(int i=0;i<s.getCount();i++)if(name.equals(s.getItemAtPosition(i))){s.setSelection(i);return;}}
    private String[] profile(){
        String[] p=PRESETS[format.getSelectedItemPosition()];if(!custom.isChecked()||catalog==null)return p;
        String f=current(container),ext=f;org.json.JSONArray a=catalog.optJSONArray("formats");
        for(int i=0;i<a.length();i++){org.json.JSONObject o=a.optJSONObject(i);if(f.equals(o.optString("name"))){ext=o.optString("extensions",f).split(",")[0];break;}}
        String v=current(videoEncoder),au=current(audioEncoder);
        return new String[]{f,f,ext,v,au,"application/octet-stream"};
    }
    private void showOptions(String kind,String name,EditText target){
        if(name.isEmpty()||name.equals("none")||name.equals("copy"))return;
        try{
            org.json.JSONArray options=new org.json.JSONArray(nativeOptions(kind,name));
            LinearLayout form=new LinearLayout(this);form.setOrientation(1);form.setPadding(dp(16),dp(8),dp(16),dp(8));
            EditText search=new EditText(this);search.setSingleLine(true);search.setHint("Search options");form.addView(search);
            ScrollView scroll=new ScrollView(this);LinearLayout list=new LinearLayout(this);list.setOrientation(1);scroll.addView(list);form.addView(scroll,new LinearLayout.LayoutParams(-1,dp(340)));
            java.util.LinkedHashMap<String,String> selected=new java.util.LinkedHashMap<>();
            for(String line:value(target).split("\n")){int eq=line.indexOf('=');if(eq>0)selected.put(line.substring(0,eq),line.substring(eq+1));}
            java.util.ArrayList<View> rows=new java.util.ArrayList<>();java.util.ArrayList<String> keys=new java.util.ArrayList<>();
            for(int i=0;i<options.length();i++){
                org.json.JSONObject o=options.getJSONObject(i);String key=o.getString("name"),help=o.optString("help"),def=o.optString("default");
                LinearLayout row=new LinearLayout(this);row.setOrientation(1);list.addView(row);rows.add(row);keys.add((key+" "+help).toLowerCase(java.util.Locale.ROOT));
                TextView title=label(row,key);title.setTextColor(0xff17243a);
                if(!help.isEmpty()){TextView desc=label(row,help);desc.setTextSize(12);}
                org.json.JSONArray choices=o.optJSONArray("choices");
                if(choices!=null&&choices.length()>0&&o.optInt("type")!=0){
                    java.util.ArrayList<String> choicesList=new java.util.ArrayList<>();choicesList.add("Default");for(int k=0;k<choices.length();k++)choicesList.add(choices.optString(k));
                    String prev=selected.get(key);if(prev!=null&&!choicesList.contains(prev))choicesList.add(prev);
                    Spinner s=new Spinner(this);s.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,choicesList));row.addView(s);s.setSelection(prev==null?0:choicesList.indexOf(prev));
                    s.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){public void onNothingSelected(AdapterView<?>p){}public void onItemSelected(AdapterView<?>p,View v,int pos,long id){if(pos==0)selected.remove(key);else selected.put(key,choicesList.get(pos));}});
                }else{
                    EditText edit=new EditText(this);edit.setSingleLine(true);edit.setTextSize(14);edit.setHint(def.isEmpty()?"Default":def);edit.setText(selected.getOrDefault(key,""));row.addView(edit);
                    edit.addTextChangedListener(new android.text.TextWatcher(){public void beforeTextChanged(CharSequence s,int a,int c,int f){}public void onTextChanged(CharSequence s,int a,int b,int c){if(s.length()==0)selected.remove(key);else selected.put(key,s.toString());}public void afterTextChanged(android.text.Editable e){}});
                }
            }
            search.addTextChangedListener(new android.text.TextWatcher(){public void beforeTextChanged(CharSequence s,int a,int c,int f){}public void afterTextChanged(android.text.Editable e){}public void onTextChanged(CharSequence s,int a,int b,int c){String q=s.toString().toLowerCase(java.util.Locale.ROOT);for(int i=0;i<rows.size();i++)rows.get(i).setVisibility(keys.get(i).contains(q)?View.VISIBLE:View.GONE);}});
            if(rows.isEmpty())label(list,"No private options");
            new android.app.AlertDialog.Builder(this).setTitle(name).setView(form).setNegativeButton("Cancel",null).setPositiveButton("Apply",(d,w)->{StringBuilder b=new StringBuilder();for(java.util.Map.Entry<String,String> e:selected.entrySet()){if(b.length()>0)b.append('\n');b.append(e.getKey()).append('=').append(e.getValue());}target.setText(b.toString());}).show();
        }catch(Exception e){details.setText(e.toString());}
    }
    private void filterPresets(EditText target,boolean video){
        String[] labels=video?new String[]{"Rotate 90°","Flip horizontal","Crop center","Grayscale","Denoise","Sharpen","Fade in","Reverse (memory intensive)"}:new String[]{"Loudness normalization","High-pass","Low-pass","Noise reduction","Equalizer","Tempo 1.25×","Fade in","Reverse (memory intensive)"};
        String[] values=video?new String[]{"transpose=1","hflip","crop=iw/2:ih/2","hue=s=0","hqdn3d","unsharp","fade=t=in:st=0:d=1","reverse"}:new String[]{"loudnorm","highpass=f=80","lowpass=f=12000","afftdn","equalizer=f=1000:t=q:w=1:g=3","atempo=1.25","afade=t=in:st=0:d=1","areverse"};
        new android.app.AlertDialog.Builder(this).setTitle("Filter presets").setItems(labels,(d,n)->{String old=value(target);target.setText(old+(old.isEmpty()?"":",")+values[n]);}).show();
    }
    private void filterPicker(EditText target){
        try{
            String[] filters=names(catalog.getJSONArray("filters"),false);
            new android.app.AlertDialog.Builder(this).setTitle("Filter reference").setItems(filters,(d,n)->{
                String name=filters[n];EditText opts=new EditText(this);opts.setHint("Filter arguments");opts.setSingleLine(false);
                new android.app.AlertDialog.Builder(this).setTitle(name).setView(opts).setNeutralButton("Options",(a,b)->showOptions("filter",name,opts)).setNegativeButton("Cancel",null).setPositiveButton("Add",(a,b)->{String old=value(target),arg=value(opts).replace('\n',':');target.setText(old+(old.isEmpty()?"":",")+name+(arg.isEmpty()?"":"="+arg));}).show();
            }).show();
        }catch(Exception e){details.setText(e.toString());}
    }
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        String tool=getIntent().getStringExtra("tool");batchMode="batch".equals(tool);openAdvanced="video".equals(tool)||"audio".equals(tool)||"filters".equals(tool);
        ScrollView scroll=new ScrollView(this);LinearLayout root=new LinearLayout(this);root.setOrientation(1);root.setPadding(dp(20),dp(16),dp(20),dp(24));scroll.addView(root);setContentView(scroll);
        TextView title=label(root,batchMode?"Batch conversion":"video".equals(tool)?"Video editing":"audio".equals(tool)?"Audio processing":"filters".equals(tool)?"Filter chains":"Media converter");title.setTextSize(26);
        choose=button(root,batchMode?"Select media files":"Select media");fileLabel=label(root,"No file selected");
        String[] names=new String[PRESETS.length];for(int i=0;i<names.length;i++)names[i]=PRESETS[i][0];
        format=spinner(root,"Output format",names);
        size=spinner(root,"Maximum video width","Original","1920 px","1280 px","854 px","640 px","426 px");
        rate=spinner(root,"Frame rate limit","Original","60 fps","30 fps","24 fps","15 fps");
        quality=spinner(root,"Constant quality (CRF)","18 • High","23 • Balanced","28 • Smaller","32 • Low");quality.setSelection(1);
        videoRate=spinner(root,"Video bitrate","Automatic","500 kbps","1000 kbps","2000 kbps","4000 kbps","8000 kbps");
        audioRate=spinner(root,"Audio bitrate","64 kbps","96 kbps","128 kbps","192 kbps","256 kbps","320 kbps");audioRate.setSelection(2);
        custom=new CheckBox(this);custom.setText("Custom format and codecs");root.addView(custom);
        advanced=new LinearLayout(this);advanced.setOrientation(1);root.addView(advanced);
        container=spinner(advanced,"Container","mp4");videoEncoder=spinner(advanced,"Video encoder","libx264");audioEncoder=spinner(advanced,"Audio encoder","aac");
        LinearLayout configuration=new LinearLayout(this);configuration.setOrientation(1);root.addView(configuration);
        label(configuration,"Encoder options").setTextSize(20);
        videoOptions=field(configuration,"Video options","preset=medium",true);
        button(configuration,"Video encoder settings").setOnClickListener(v->showOptions("encoder",profile()[3],videoOptions));
        audioOptions=field(configuration,"Audio options","key=value",true);
        button(configuration,"Audio encoder settings").setOnClickListener(v->showOptions("encoder",profile()[4],audioOptions));
        muxOptions=field(configuration,"Container options","movflags=+faststart",true);
        button(configuration,"Container settings").setOnClickListener(v->showOptions("muxer",profile()[1],muxOptions));
        pixel=field(configuration,"Pixel format","Automatic (e.g. yuv420p)",false);
        threads=field(configuration,"Encoder threads","2",false);gop=field(configuration,"GOP size (frames)","Automatic",false);
        sampleRate=field(configuration,"Audio sample rate (Hz)","Automatic",false);channels=field(configuration,"Audio channels","Automatic",false);
        label(configuration,"Streams and filters").setTextSize(20);
        videoIndex=field(configuration,"Video stream index","Automatic",false);audioIndex=field(configuration,"Audio stream index","Automatic",false);
        startTime=field(configuration,"Start time (seconds)","0",false);endTime=field(configuration,"End time (seconds)","End of file",false);
        videoFilters=field(configuration,"Video filter chain","eq=contrast=1.1,hflip",true);
        button(configuration,"Browse video filters").setOnClickListener(v->filterPicker(videoFilters));
        button(configuration,"Video filter presets").setOnClickListener(v->filterPresets(videoFilters,true));
        audioFilters=field(configuration,"Audio filter chain","volume=0.8",true);
        button(configuration,"Browse audio filters").setOnClickListener(v->filterPicker(audioFilters));
        button(configuration,"Audio filter presets").setOnClickListener(v->filterPresets(audioFilters,false));
        metadata=new CheckBox(this);metadata.setText("Copy container metadata");metadata.setChecked(true);configuration.addView(metadata);
        configuration.setVisibility(openAdvanced?View.VISIBLE:View.GONE);
        if("audio".equals(tool)){format.setSelection(9);audioFilters.setHint("loudnorm,highpass=f=80");}
        if("video".equals(tool))videoFilters.setHint("crop=iw/2:ih/2,transpose=1");
        Button advancedButton=button(root,"Advanced settings");advancedButton.setOnClickListener(v->configuration.setVisibility(configuration.getVisibility()==View.VISIBLE?View.GONE:View.VISIBLE));
        run=button(root,"Convert");run.setEnabled(false);cancel=button(root,"Cancel");cancel.setEnabled(false);
        progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);progress.setMax(100);root.addView(progress);
        status=label(root,"Ready");details=label(root,"");details.setTextIsSelectable(true);
        choose.setOnClickListener(v->{Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.setType("*/*");i.putExtra(Intent.EXTRA_MIME_TYPES,new String[]{"video/*","audio/*","image/*","application/octet-stream"});i.addCategory(Intent.CATEGORY_OPENABLE);if(batchMode)i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true);i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);startActivityForResult(i,21);});
        run.setOnClickListener(v->{batchDone=0;start();});
        cancel.setOnClickListener(v->{cancelled=true;batchQueue.clear();nativeCancel();status.setText("Cancelling…");});
        format.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){public void onNothingSelected(AdapterView<?> p){}public void onItemSelected(AdapterView<?>p,View v,int pos,long id){refresh();}});
        videoRate.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){public void onNothingSelected(AdapterView<?> p){}public void onItemSelected(AdapterView<?>p,View v,int pos,long id){refresh();}});
        try{
            for(String n:new String[]{"c++_shared","avutil","swresample","swscale","avcodec","avformat","avfilter","avdevice","diagnostic"})System.loadLibrary(n);
            catalog=new org.json.JSONObject(nativeCatalog());nativeReady=true;
            org.json.JSONArray a=catalog.getJSONArray("formats");String[] f=new String[a.length()];for(int i=0;i<f.length;i++)f[i]=a.getJSONObject(i).getString("name");
            container.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,f));
            videoEncoder.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,names(catalog.getJSONArray("video"),true)));
            audioEncoder.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,names(catalog.getJSONArray("audio"),true)));
            select(container,"mp4");select(videoEncoder,"libx264");select(audioEncoder,"aac");
        }catch(Exception|LinkageError e){status.setText("Native library unavailable");details.setText(e.toString());}
        custom.setOnCheckedChangeListener((v,on)->refresh());
        AdapterView.OnItemSelectedListener change=new AdapterView.OnItemSelectedListener(){public void onNothingSelected(AdapterView<?>p){}public void onItemSelected(AdapterView<?>p,View v,int pos,long id){refresh();}};
        container.setOnItemSelectedListener(change);videoEncoder.setOnItemSelectedListener(change);audioEncoder.setOnItemSelectedListener(change);
        if(state!=null){String s=state.getString("source");if(s!=null){source=Uri.parse(s);filename=state.getString("filename","media");fileLabel.setText(filename);}}
        refresh();
    }
    private void refresh(){
        String[] p=profile();boolean video=!p[3].equals("none")&&!p[3].equals("copy");
        size.setEnabled(!busy&&video);rate.setEnabled(!busy&&video);videoRate.setEnabled(!busy&&video);
        quality.setEnabled(!busy&&video&&!p[3].endsWith("mediacodec")&&videoRate.getSelectedItemPosition()==0);
        audioRate.setEnabled(!busy&&!p[4].equals("none")&&!p[4].equals("copy")&&!p[4].equals("flac")&&!p[4].equals("pcm_s16le"));
        advanced.setVisibility(custom.isChecked()?View.VISIBLE:View.GONE);format.setEnabled(!busy&&!custom.isChecked());custom.setEnabled(!busy&&nativeReady);container.setEnabled(!busy);videoEncoder.setEnabled(!busy);audioEncoder.setEnabled(!busy);choose.setEnabled(!busy&&nativeReady);run.setEnabled(!busy&&source!=null&&nativeReady);cancel.setEnabled(busy);
    }
    @Override protected void onSaveInstanceState(Bundle state){super.onSaveInstanceState(state);if(source!=null)state.putString("source",source.toString());state.putString("filename",filename);}
    private void start(){
        if(busy||source==null)return;
        final Uri input=source;final String[] p=profile();selected=p;
        int w=new int[]{0,1920,1280,854,640,426}[size.getSelectedItemPosition()];
        int f=new int[]{0,60,30,24,15}[rate.getSelectedItemPosition()];
        int q=new int[]{18,23,28,32}[quality.getSelectedItemPosition()];
        int vb=new int[]{0,500,1000,2000,4000,8000}[videoRate.getSelectedItemPosition()];
        int ab=new int[]{64,96,128,192,256,320}[audioRate.getSelectedItemPosition()];
        final int sr,ch,th,go,vi,ai;final long from,to;
        final String vo=value(videoOptions),ao=value(audioOptions),mo=value(muxOptions),vf=value(videoFilters),af=value(audioFilters),px=value(pixel);final boolean meta=metadata.isChecked();
        try{sr=number(sampleRate,0,1000,384000);ch=number(channels,0,1,8);th=number(threads,2,0,64);go=number(gop,0,1,100000);vi=number(videoIndex,-1,0,10000);ai=number(audioIndex,-1,0,10000);from=time(startTime);to=time(endTime);if(to>0&&to<=from)throw new IllegalArgumentException("End time must follow start time");}catch(IllegalArgumentException e){status.setText("Invalid configuration");details.setText(e.getMessage());return;}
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
                long begin=System.nanoTime();String error=nativeConvert(in.getAbsolutePath(),out.getAbsolutePath(),p[1],p[3],p[4],w,f,q,vb,ab,vo,ao,mo,vf,af,px,sr,ch,th,go,vi,ai,from,to,meta);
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
    private String displayName(Uri uri){try(Cursor c=getContentResolver().query(uri,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)){if(c!=null&&c.moveToFirst()&&c.getString(0)!=null)return c.getString(0);}catch(Exception ignored){}return "media";}
    private void nextBatch(){finishJob();if(batchMode&&!batchQueue.isEmpty()&&!cancelled){batchDone++;source=batchQueue.removeFirst();filename=displayName(source);fileLabel.setText(filename+" · "+(batchQueue.size()+1)+" remaining");start();}}
    private String basename(String name){int i=name.lastIndexOf('.');return (i>0?name.substring(0,i):name).replace('/','_');}
    private void copy(InputStream in,OutputStream out)throws IOException{
        byte[] buf=new byte[128*1024];int n;while((n=in.read(buf))!=-1){if(cancelled)throw new InterruptedIOException("Cancelled");out.write(buf,0,n);}out.flush();
    }
    public void onNativeProgress(int value){runOnUiThread(()->{progress.setIndeterminate(false);progress.setProgress(value);});}
    private void finishJob(){busy=false;progress.setIndeterminate(false);getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);refresh();}
    @Override protected void onActivityResult(int req,int result,Intent data){
        super.onActivityResult(req,result,data);
        if(req==21&&result==RESULT_OK&&data!=null){
            batchQueue.clear();batchDone=0;
            if(batchMode&&data.getClipData()!=null){for(int x=0;x<data.getClipData().getItemCount();x++){Uri u=data.getClipData().getItemAt(x).getUri();if(u!=null)batchQueue.add(u);}}
            source=batchQueue.isEmpty()?data.getData():batchQueue.removeFirst();if(source==null)return;
            try{getContentResolver().takePersistableUriPermission(source,data.getFlags()&Intent.FLAG_GRANT_READ_URI_PERMISSION);}catch(SecurityException ignored){}
            filename=displayName(source);
            fileLabel.setText(filename+(batchMode?" · "+(batchQueue.size()+1)+" files":""));status.setText("Ready");refresh();
        }else if(req==22){
            if(result!=RESULT_OK||data==null||data.getData()==null){if(completed!=null)completed.delete();completed=null;status.setText("Output discarded");finishJob();return;}
            final Uri dest=data.getData();final File file=completed;
            if(file==null){status.setText("Output unavailable");finishJob();return;}
            status.setText("Saving output…");cancel.setEnabled(false);
            worker.execute(()->{
                String error=null;try{SafOutput.write(getContentResolver(),dest,()->new FileInputStream(file),file.length());}catch(Exception e){error=e.toString();}
                final String msg=error;if(msg==null){file.delete();completed=null;}runOnUiThread(()->{status.setText(msg==null?"Output saved":"Save failed");if(msg!=null){details.setText(msg);new android.app.AlertDialog.Builder(this).setTitle("Save failed").setMessage(msg).setPositiveButton("Retry",(d,w)->{Intent save=new Intent(Intent.ACTION_CREATE_DOCUMENT);save.setType(selected[5]);save.addCategory(Intent.CATEGORY_OPENABLE);save.putExtra(Intent.EXTRA_TITLE,basename(filename)+"."+selected[2]);startActivityForResult(save,22);}).setNegativeButton("Discard",(d,w)->{file.delete();completed=null;finishJob();}).setCancelable(false).show();}else nextBatch();});
            });
        }
    }
    @Override public void onBackPressed(){if(busy){new android.app.AlertDialog.Builder(this).setTitle("Cancel conversion?").setNegativeButton("Continue",null).setPositiveButton("Cancel",(d,w)->{cancelled=true;batchQueue.clear();nativeCancel();}).show();}else super.onBackPressed();}
    @Override protected void onDestroy(){if(busy){cancelled=true;nativeCancel();}worker.shutdown();super.onDestroy();}
}
