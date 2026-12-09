package org.kudopixel.ffmpegdiagnostic;
import android.app.*;
import android.os.*;
import android.content.*;
import android.net.Uri;
import android.media.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;

public class PlayerActivity extends Activity {
 private MediaPlayer player;
 private SurfaceHolder holder;
 private Uri source;
 private boolean prepared, dragging, resume;
 private int generation;
 private float speed=1f,volume=1f;
 private SeekBar seek;
 private TextView status,clock,subtitle;
 private PlayerIcon play;
 private FrameLayout root,canvas,top,bottom; private PlayerIcon center; private TextView filename,info,hud; private SurfaceView surface; private boolean controls=true,infoOn,foreground=true,external; private int vw,vh,rotation,gesture,initialPos,targetPos; private float downX,downY,initialLevel; private long lastSeek; private AudioManager audioManager; private String mediaName="Player",technical=""; private final Runnable hide=()->{if(prepared&&player!=null&&player.isPlaying()&&!dragging&&gesture==0)setControls(false);};
 private final Runnable clearHud=()->hud.setVisibility(View.GONE);
 private StyledSubtitleView styled; private File styledFile,embeddedFile,fontsDir; private int subtitleRequest,styledTrack=-1; private boolean styledActive;
 private static native String nativeTextSubtitle(String input,String output);
 private final Handler handler=new Handler(Looper.getMainLooper());
 private final ExecutorService io=Executors.newSingleThreadExecutor();
 private List<Cue> cues=Collections.emptyList();
 private int subtitleOffset=0;
 private static class Cue {long start,end;String text;Cue(long a,long b,String t){start=a;end=b;text=t;}}

 private int dp(float v){return Math.round(v*getResources().getDisplayMetrics().density);}
 private TextView text(String s,int size){TextView t=new TextView(this);t.setText(s);t.setTextColor(0xffffffff);t.setTextSize(size);t.setGravity(Gravity.CENTER_VERTICAL);return t;}
 private FrameLayout.LayoutParams place(int w,int h,int gravity){return new FrameLayout.LayoutParams(w<0?w:dp(w),h<0?h:dp(h),gravity);}
 private android.graphics.drawable.GradientDrawable shade(boolean top){return new android.graphics.drawable.GradientDrawable(top?android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM:android.graphics.drawable.GradientDrawable.Orientation.BOTTOM_TOP,new int[]{0xdc000000,0x00000000});}
 private PlayerIcon icon(LinearLayout row,String kind,String desc,Runnable action){PlayerIcon i=new PlayerIcon(this,kind,desc);row.addView(i,new LinearLayout.LayoutParams(dp(48),dp(48)));i.setOnClickListener(v->{showControls();action.run();});return i;}
 private void immersive(){getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN|View.SYSTEM_UI_FLAG_HIDE_NAVIGATION|View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY|View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN|View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION|View.SYSTEM_UI_FLAG_LAYOUT_STABLE);}
 @Override public void onWindowFocusChanged(boolean focus){super.onWindowFocusChanged(focus);if(focus)immersive();}
 @Override public void onCreate(Bundle state){
  super.onCreate(state);getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);immersive();
  fontsDir=new File(getCacheDir(),"subtitle-fonts");if(!fontsDir.isDirectory())fontsDir=null;
  audioManager=(AudioManager)getSystemService(AUDIO_SERVICE);setVolumeControlStream(AudioManager.STREAM_MUSIC);
  root=new FrameLayout(this);root.setBackgroundColor(0xff000000);setContentView(root);
  canvas=new FrameLayout(this);root.addView(canvas,place(-1,-1,Gravity.CENTER));
  surface=new SurfaceView(this);canvas.addView(surface,place(-1,-1,Gravity.CENTER));
  styled=new StyledSubtitleView(this);canvas.addView(styled,place(-1,-1,Gravity.CENTER));
  surface.getHolder().addCallback(new SurfaceHolder.Callback(){public void surfaceCreated(SurfaceHolder h){holder=h;if(player!=null)player.setDisplay(h);else if(source!=null)open(source);}public void surfaceChanged(SurfaceHolder h,int f,int w,int t){}public void surfaceDestroyed(SurfaceHolder h){holder=null;if(player!=null)player.setDisplay(null);}});
  canvas.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->fitVideo());
  subtitle=text("",20);subtitle.setGravity(Gravity.CENTER);subtitle.setShadowLayer(dp(3),1,2,0xff000000);subtitle.setPadding(dp(16),0,dp(16),0);FrameLayout.LayoutParams sp=place(-1,-2,Gravity.BOTTOM);sp.bottomMargin=dp(20);root.addView(subtitle,sp);
  View touch=new View(this);root.addView(touch,place(-1,-1,Gravity.CENTER));touch.setOnTouchListener((v,e)->gestures(e));
  top=new FrameLayout(this);top.setBackground(shade(true));root.addView(top,place(-1,76,Gravity.TOP));
  LinearLayout bar=new LinearLayout(this);bar.setGravity(Gravity.CENTER_VERTICAL);bar.setPadding(dp(4),dp(4),dp(4),0);top.addView(bar,place(-1,56,Gravity.TOP));
  icon(bar,"back","Back",()->finish());filename=text("Player",15);filename.setSingleLine();filename.setEllipsize(android.text.TextUtils.TruncateAt.END);bar.addView(filename,new LinearLayout.LayoutParams(0,-1,1));
  icon(bar,"folder","Open media",()->pick(31,"*/*"));icon(bar,"audio","Audio tracks",()->tracks(MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_AUDIO));icon(bar,"cc","Subtitles",()->subtitleMenu());icon(bar,"info","Technical information",()->{infoOn=!infoOn;info.setVisibility(infoOn?View.VISIBLE:View.GONE);updateInfo();});icon(bar,"more","Playback settings",()->settings());
  bottom=new FrameLayout(this);bottom.setBackground(shade(false));root.addView(bottom,place(-1,94,Gravity.BOTTOM));
  LinearLayout timeline=new LinearLayout(this);timeline.setOrientation(1);timeline.setPadding(dp(16),0,dp(16),dp(12));bottom.addView(timeline,place(-1,-2,Gravity.BOTTOM));
  seek=new SeekBar(this);seek.setMax(10000);seek.setProgressTintList(android.content.res.ColorStateList.valueOf(0xff80cbc4));seek.setThumbTintList(android.content.res.ColorStateList.valueOf(0xffb2dfdb));timeline.addView(seek,new LinearLayout.LayoutParams(-1,dp(44)));
  clock=text("00:00 / 00:00",12);timeline.addView(clock);
  seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){public void onStartTrackingTouch(SeekBar s){dragging=true;handler.removeCallbacks(hide);}public void onProgressChanged(SeekBar s,int p,boolean user){if(user&&prepared){int pos=(int)((long)player.getDuration()*p/10000);clock.setText(time(pos)+" / "+time(player.getDuration()));scrub(pos,false);}}public void onStopTrackingTouch(SeekBar s){if(prepared)scrub((int)((long)player.getDuration()*s.getProgress()/10000),true);dragging=false;showControls();}});
  center=new PlayerIcon(this,"play","Play");play=center;center.setBackground(circle(0x77000000));root.addView(center,place(76,76,Gravity.CENTER));center.setOnClickListener(v->{toggle();showControls();});
  status=text("Select media",14);status.setGravity(Gravity.CENTER);FrameLayout.LayoutParams st=place(-2,-2,Gravity.CENTER);st.topMargin=dp(120);root.addView(status,st);status.setOnClickListener(v->pick(31,"*/*"));
  info=text("",12);info.setTypeface(android.graphics.Typeface.MONOSPACE);info.setPadding(dp(10),dp(8),dp(10),dp(8));info.setBackgroundColor(0xaa000000);FrameLayout.LayoutParams ip=place(-2,-2,Gravity.TOP|Gravity.LEFT);ip.topMargin=dp(66);ip.leftMargin=dp(12);root.addView(info,ip);info.setVisibility(View.GONE);
  hud=text("",18);hud.setGravity(Gravity.CENTER);hud.setPadding(dp(18),dp(12),dp(18),dp(12));hud.setBackground(circle(0xbb202124));root.addView(hud,place(-2,-2,Gravity.CENTER));hud.setVisibility(View.GONE);
  handler.post(styledTick);source=getIntent().getData();if(source!=null&&holder!=null)open(source);else if(source==null)pick(31,"*/*");handler.post(tick);
 }
 private android.graphics.drawable.GradientDrawable circle(int color){android.graphics.drawable.GradientDrawable d=new android.graphics.drawable.GradientDrawable();d.setColor(color);d.setCornerRadius(dp(24));return d;}
 private void setControls(boolean visible){controls=visible;for(View v:new View[]{top,bottom,center}){v.animate().cancel();if(visible){v.setVisibility(View.VISIBLE);v.animate().alpha(1f).setDuration(150).start();}else v.animate().alpha(0f).setDuration(180).withEndAction(()->{if(!controls)v.setVisibility(View.GONE);}).start();}FrameLayout.LayoutParams sp=(FrameLayout.LayoutParams)subtitle.getLayoutParams();sp.bottomMargin=dp(visible?96:20);subtitle.setLayoutParams(sp);}
 private void showControls(){setControls(true);handler.removeCallbacks(hide);handler.postDelayed(hide,3500);}
 private void message(String s){hud.setText(s);hud.setVisibility(View.VISIBLE);handler.removeCallbacks(clearHud);handler.postDelayed(clearHud,900);}
 private void fitVideo(){if(canvas==null||vw<=0||vh<=0||canvas.getWidth()==0)return;int w=canvas.getWidth(),h=canvas.getHeight();float ratio=(float)vw/vh;int sw=w,sh=h;if(!aspect){if(w/(float)h>ratio)sw=Math.round(h*ratio);else sh=Math.round(w/ratio);}FrameLayout.LayoutParams p=(FrameLayout.LayoutParams)surface.getLayoutParams();if(p.width!=sw||p.height!=sh){p.width=sw;p.height=sh;surface.setLayoutParams(p);}FrameLayout.LayoutParams sp=(FrameLayout.LayoutParams)styled.getLayoutParams();if(sp.width!=sw||sp.height!=sh){sp.width=sw;sp.height=sh;styled.setLayoutParams(sp);}}
 private void orient(){if(vw>0&&vh>0){int wanted=vw>vh?android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE:android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT;if(getRequestedOrientation()!=wanted)setRequestedOrientation(wanted);}fitVideo();}
 private void scrub(int pos,boolean exact){if(!prepared)return;int duration=player.getDuration();if(duration<=0)return;pos=Math.max(0,Math.min(duration,pos));long now=SystemClock.uptimeMillis();if(!exact&&now-lastSeek<120)return;lastSeek=now;try{if(Build.VERSION.SDK_INT>=26)player.seekTo(pos,exact?MediaPlayer.SEEK_CLOSEST:MediaPlayer.SEEK_CLOSEST_SYNC);else player.seekTo(pos);}catch(Exception ignored){}}
 private boolean gestures(android.view.MotionEvent e){
  float x=e.getX(),y=e.getY();
  switch(e.getActionMasked()){
   case MotionEvent.ACTION_DOWN:downX=x;downY=y;gesture=0;initialPos=prepared?player.getCurrentPosition():0;targetPos=initialPos;handler.removeCallbacks(hide);return true;
   case MotionEvent.ACTION_MOVE:
    if(!prepared)return true;float dx=x-downX,dy=y-downY;
    if(gesture==0&&Math.max(Math.abs(dx),Math.abs(dy))>dp(12)){
     if(Math.abs(dx)>Math.abs(dy)){gesture=1;dragging=true;}
     else if(downX<root.getWidth()/2f){gesture=2;initialLevel=getWindow().getAttributes().screenBrightness;if(initialLevel<0)try{initialLevel=android.provider.Settings.System.getInt(getContentResolver(),android.provider.Settings.System.SCREEN_BRIGHTNESS)/255f;}catch(Exception ex){initialLevel=.5f;}}
     else{gesture=3;initialLevel=audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)/(float)Math.max(1,audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC));}
    }
    if(gesture==1){int dur=player.getDuration();if(dur>0){targetPos=(int)Math.max(0,Math.min(dur,initialPos+dx/Math.max(1,root.getWidth())*Math.min(dur,120000)));scrub(targetPos,false);seek.setProgress((int)(10000L*targetPos/dur));clock.setText(time(targetPos)+" / "+time(dur));message(time(targetPos));}}
    else if(gesture==2||gesture==3){float level=Math.max(gesture==2?.02f:0,Math.min(1,initialLevel-dy/Math.max(1,root.getHeight())*1.5f));if(gesture==2){WindowManager.LayoutParams a=getWindow().getAttributes();a.screenBrightness=level;getWindow().setAttributes(a);message("Brightness  "+Math.round(level*100)+"%");}else{int max=audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC);audioManager.setStreamVolume(AudioManager.STREAM_MUSIC,Math.round(level*max),0);message("Volume  "+Math.round(level*100)+"%");}}
    return true;
   case MotionEvent.ACTION_UP:if(gesture==0){setControls(!controls);if(controls)showControls();}else if(gesture==1)scrub(targetPos,true);gesture=0;dragging=false;if(controls){handler.removeCallbacks(hide);handler.postDelayed(hide,3500);}return true;
   case MotionEvent.ACTION_CANCEL:gesture=0;dragging=false;if(controls)showControls();return true;
  }return true;
 }
 private void settings(){new AlertDialog.Builder(this).setTitle("Playback settings").setItems(new String[]{"Playback speed","Loop","Fit / Fill","Auto orientation"},(d,n)->{if(n==0)speedMenu();if(n==1&&prepared){player.setLooping(!player.isLooping());message(player.isLooping()?"Loop enabled":"Loop disabled");}if(n==2){aspect=!aspect;fitVideo();if(prepared)player.setVideoScalingMode(aspect?MediaPlayer.VIDEO_SCALING_MODE_SCALE_TO_FIT_WITH_CROPPING:MediaPlayer.VIDEO_SCALING_MODE_SCALE_TO_FIT);}if(n==3)orient();}).show();}
 private void updateInfo(){if(!infoOn||!prepared)return;info.setText(vw+" × "+vh+"   "+(vw>vh?"Landscape":"Portrait")+"\n"+technical+"\nPosition  "+time(player.getCurrentPosition())+" / "+time(player.getDuration())+"\nSpeed  "+speed+"×");}
 private void probe(Uri u,int g){io.execute(()->{StringBuilder b=new StringBuilder();MediaExtractor ex=new MediaExtractor();MediaMetadataRetriever mm=new MediaMetadataRetriever();try{ex.setDataSource(this,u,null);for(int i=0;i<ex.getTrackCount();i++){MediaFormat f=ex.getTrackFormat(i);String mime=f.getString(MediaFormat.KEY_MIME);if(mime==null||!(mime.startsWith("video/")||mime.startsWith("audio/")))continue;b.append(mime);for(String k:new String[]{MediaFormat.KEY_FRAME_RATE,MediaFormat.KEY_BIT_RATE,MediaFormat.KEY_SAMPLE_RATE,MediaFormat.KEY_CHANNEL_COUNT})if(f.containsKey(k))try{b.append("  ").append(k).append(": ").append(f.getInteger(k));}catch(Exception ignored){}b.append('\n');}mm.setDataSource(this,u);String bitrate=mm.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE);if(bitrate!=null)b.append("Bitrate  ").append(Long.parseLong(bitrate)/1000).append(" kb/s");}catch(Exception ignored){}finally{ex.release();try{mm.release();}catch(Exception ignored){}}String s=b.toString().trim();runOnUiThread(()->{if(g==generation&&!isDestroyed()){technical=s;updateInfo();}});});}
 private String name(Uri u){try(android.database.Cursor c=getContentResolver().query(u,new String[]{android.provider.OpenableColumns.DISPLAY_NAME},null,null,null)){if(c!=null&&c.moveToFirst()&&c.getString(0)!=null)return c.getString(0);}catch(Exception ignored){}String n=u.getLastPathSegment();return n==null?"Media":n;}
 private boolean aspect;
 private void pick(int req,String mime){Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.setType(mime);i.addCategory(Intent.CATEGORY_OPENABLE);i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);startActivityForResult(i,req);}
 private void open(Uri u){
  clearStyled();if(embeddedFile!=null){embeddedFile.delete();embeddedFile=null;}release();source=u;prepared=false;external=false;subtitle.setText("");cues=Collections.emptyList();technical="";mediaName=name(u);filename.setText(mediaName);status.setVisibility(View.VISIBLE);status.setText("Opening media…");showControls();int g=++generation;if("content".equals(u.getScheme()))probe(u,g);
  try{
   MediaPlayer p=new MediaPlayer();player=p;p.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build());p.setDataSource(this,u);if(holder!=null)p.setDisplay(holder);
   p.setOnPreparedListener(x->{if(player!=x)return;prepared=true;status.setVisibility(View.GONE);vw=x.getVideoWidth();vh=x.getVideoHeight();orient();x.setVolume(volume,volume);x.start();applySpeed();if(!foreground)x.pause();play.setKind(foreground?"pause":"play");showControls();});
   p.setOnVideoSizeChangedListener((x,w,h)->{if(x==player&&w>0&&h>0){vw=w;vh=h;orient();}});
   p.setOnCompletionListener(x->{play.setKind("play");showControls();});
   p.setOnErrorListener((x,w,e)->{prepared=false;status.setVisibility(View.VISIBLE);status.setText("Playback error ("+w+", "+e+")");showControls();return true;});
   p.setOnTimedTextListener((x,t)->{if(!external&&!styledActive)subtitle.setText(t==null?"":t.getText());});
   p.prepareAsync();
  }catch(Exception e){status.setVisibility(View.VISIBLE);status.setText(e.toString());release();}
 }
 private void applySpeed(){if(prepared)try{player.setPlaybackParams(player.getPlaybackParams().setSpeed(speed));}catch(Exception e){message("Speed unavailable: "+e.getMessage());}}
 private void toggle(){if(!prepared){if(source==null)pick(31,"*/*");return;}if(player.isPlaying()){player.pause();play.setKind("play");}else{player.start();applySpeed();play.setKind("pause");}}
 private void jump(int delta){if(prepared)player.seekTo(Math.max(0,Math.min(player.getDuration(),player.getCurrentPosition()+delta)));}
 private String time(long ms){return String.format(Locale.US,"%02d:%02d:%02d",ms/3600000,(ms/60000)%60,(ms/1000)%60);}
 private final Runnable tick=new Runnable(){public void run(){if(prepared&&player!=null)try{int pos=player.getCurrentPosition(),dur=player.getDuration();if(!dragging){seek.setProgress(dur>0?(int)(10000L*pos/dur):0);clock.setText(time(pos)+" / "+time(dur));}if(external){String s="";long t=pos-subtitleOffset;for(Cue c:cues){if(c.start>t)break;if(c.end>t)s=c.text;}subtitle.setText(s);}updateInfo();}catch(Exception ignored){}handler.postDelayed(this,200);}};
 private void tracks(int type){if(!prepared)return;MediaPlayer.TrackInfo[] list=player.getTrackInfo();ArrayList<String> labels=new ArrayList<>();ArrayList<Integer> indices=new ArrayList<>();for(int i=0;i<list.length;i++){int t=list[i].getTrackType();if(t==type||(type==MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_TIMEDTEXT&&t==MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_SUBTITLE)){labels.add("Track "+i+" · "+list[i].getLanguage());indices.add(i);}}
 if(labels.isEmpty()){message("No matching tracks");return;}new AlertDialog.Builder(this).setTitle(type==2?"Audio tracks":"Subtitle tracks").setItems(labels.toArray(new String[0]),(d,n)->{try{player.selectTrack(indices.get(n));if(type!=2){clearStyled();external=false;cues=Collections.emptyList();subtitle.setText("");}message(labels.get(n));}catch(Exception e){status.setText(e.toString());}}).show();}
 private void subtitleMenu(){new AlertDialog.Builder(this).setTitle("Subtitles").setItems(new String[]{"Embedded tracks","Open subtitle file","Disable","Timing offset","Styled tracks (ASS / SSA)","Add subtitle font"},(d,n)->{if(n==0)tracks(MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_TIMEDTEXT);if(n==1)pick(32,"*/*");if(n==2){clearStyled();external=false;cues=Collections.emptyList();subtitle.setText("");if(prepared)try{for(int type:new int[]{3,4}){int i=player.getSelectedTrack(type);if(i>=0)player.deselectTrack(i);}}catch(Exception ignored){}}if(n==4)embeddedTracks();if(n==5)pick(33,"*/*");if(n==3){EditText e=new EditText(this);e.setInputType(4098);e.setText(""+subtitleOffset);new AlertDialog.Builder(this).setTitle("Offset (milliseconds)").setView(e).setPositiveButton("Apply",(a,b)->{try{subtitleOffset=Integer.parseInt(e.getText().toString());}catch(Exception ignored){}}).setNegativeButton("Cancel",null).show();}}).show();}
 private void speedMenu(){String[] names={"0.25×","0.5×","0.75×","1×","1.25×","1.5×","2×"};float[] values={.25f,.5f,.75f,1,1.25f,1.5f,2};new AlertDialog.Builder(this).setTitle("Playback speed").setItems(names,(d,n)->{speed=values[n];if(prepared&&player.isPlaying())applySpeed();}).show();}
 private void volumeMenu(){SeekBar s=new SeekBar(this);s.setMax(100);s.setProgress((int)(volume*100));new AlertDialog.Builder(this).setTitle("Volume").setView(s).setPositiveButton("Apply",(d,n)->{volume=s.getProgress()/100f;if(prepared)player.setVolume(volume,volume);}).show();}
 private static long timestamp(String s){String[] x=s.trim().replace(',','.').split(":");double t=0;for(String a:x)t=t*60+Double.parseDouble(a);return Math.round(t*1000);}
 private List<Cue> parse(Uri uri)throws IOException{
  ArrayList<Cue> list=new ArrayList<>();try(InputStream in=getContentResolver().openInputStream(uri)){if(in==null)throw new IOException("Subtitle unavailable");ByteArrayOutputStream bytes=new ByteArrayOutputStream();byte[] buf=new byte[8192];int n;while((n=in.read(buf))!=-1){if(bytes.size()+n>4*1024*1024)throw new IOException("Subtitle exceeds 4 MB");bytes.write(buf,0,n);}byte[] raw=bytes.toByteArray();String text=(raw.length>=2&&((raw[0]==(byte)0xff&&raw[1]==(byte)0xfe)||(raw[0]==(byte)0xfe&&raw[1]==(byte)0xff))?new String(raw,java.nio.charset.StandardCharsets.UTF_16):new String(raw,java.nio.charset.StandardCharsets.UTF_8)).replace("\r","").replace("\ufeff","");
   if(!text.contains("-->")){text=convertSubtitle(raw); }
   for(String block:text.split("\n\\s*\n")){String[] lines=block.split("\n");for(int i=0;i<lines.length;i++){if(!lines[i].contains("-->"))continue;try{String[] times=lines[i].split("-->");long a=timestamp(times[0]),b=timestamp(times[1].trim().split("\\s+")[0]);StringBuilder t=new StringBuilder();for(int j=i+1;j<lines.length;j++){if(t.length()>0)t.append('\n');t.append(lines[j]);}if(b>a)list.add(new Cue(a,b,t.toString().replaceAll("<[^>]+>","")));}catch(RuntimeException ignored){}break;}}
  }list.sort(Comparator.comparingLong(c->c.start));if(list.isEmpty())throw new IOException("No readable subtitle cues");return list;
 }
 private String convertSubtitle(byte[] raw)throws IOException{
  File in=null,out=null;try{for(String n:new String[]{"c++_shared","avutil","swresample","swscale","avcodec","avformat","avfilter","avdevice","diagnostic"})System.loadLibrary(n);
   in=File.createTempFile("subtitle-",".txt",getCacheDir());out=File.createTempFile("subtitle-",".srt",getCacheDir());try(OutputStream s=new FileOutputStream(in)){s.write(raw);}String error=nativeTextSubtitle(in.getPath(),out.getPath());if(error!=null)throw new IOException(error);
   try(InputStream s=new FileInputStream(out);ByteArrayOutputStream b=new ByteArrayOutputStream()){byte[] buf=new byte[8192];int n;while((n=s.read(buf))!=-1){if(b.size()+n>8*1024*1024)throw new IOException("Subtitle output too large");b.write(buf,0,n);}return b.toString("UTF-8").replace("\r","");}
  }catch(LinkageError e){throw new IOException("Subtitle decoder unavailable",e);}finally{if(in!=null)in.delete();if(out!=null)out.delete();}
 }

 private final Runnable styledTick=new Runnable(){public void run(){if(styledActive&&prepared&&player!=null&&foreground)try{styled.render((long)player.getCurrentPosition()-subtitleOffset);}catch(Exception ignored){}handler.postDelayed(this,40);}};
 private void clearStyled(){subtitleRequest++;styledActive=false;if(styled!=null)styled.clear();if(styledFile!=null&&styledFile!=embeddedFile){styledFile.delete();}styledFile=null;styledTrack=-1;}
 private File stage(Uri uri,String suffix,long limit)throws IOException{
  File f=File.createTempFile("styled- ",suffix,getCacheDir());try(InputStream in=getContentResolver().openInputStream(uri);OutputStream out=new FileOutputStream(f)){if(in==null)throw new IOException("File unavailable");byte[] b=new byte[65536];int n;long total=0;while((n=in.read(b))!=-1){total+=n;if(total>limit)throw new IOException("File exceeds size limit");out.write(b,0,n);}return f;}catch(IOException|RuntimeException e){f.delete();throw e;}
 }
 private void selectStyled(File f,int track){
  if(styledFile!=f)clearStyled();styledFile=f;styledTrack=track;styledActive=true;external=false;cues=Collections.emptyList();subtitle.setText("");if(prepared)try{for(int type:new int[]{3,4}){int selected=player.getSelectedTrack(type);if(selected>=0)player.deselectTrack(selected);}}catch(Exception ignored){}
  styled.configure(f,fontsDir,track,vw,vh,error->{if(error!=null){styledActive=false;message("Subtitle renderer: "+error);}else message("Styled subtitles");});
 }
 private void embeddedTracks(){
  if(source==null||!"content".equals(source.getScheme())){message("Local media required");return;}
  final Uri uri=source;final int g=generation,request=++subtitleRequest;final File existing=embeddedFile;message("Reading subtitle tracks…");
  io.execute(()->{File f=null;try{StyledSubtitleView.load();f=existing!=null?existing:stage(uri,".mkv",Long.MAX_VALUE);org.json.JSONArray arr=new org.json.JSONArray(StyledSubtitleView.nativeTracks(f.getPath()));final File result=f;runOnUiThread(()->{if(g!=generation||request!=subtitleRequest||isDestroyed()){if(result!=existing)result.delete();return;}embeddedFile=result;if(arr.length()==0){message("No ASS / SSA tracks");return;}String[] labels=new String[arr.length()];for(int i=0;i<labels.length;i++)labels[i]="Styled track "+arr.optJSONObject(i).optInt("index");new AlertDialog.Builder(this).setTitle("Styled subtitle tracks").setItems(labels,(dialog,i)->selectStyled(result,arr.optJSONObject(i).optInt("ordinal"))).show();});}catch(Exception|LinkageError e){if(f!=null&&f!=existing)f.delete();runOnUiThread(()->message("Subtitle scan failed: "+e.getMessage()));}});
 }
 private void loadSubtitle(Uri uri){
  final int g=generation,request=++subtitleRequest;final String filename=name(uri).toLowerCase(Locale.ROOT);message("Loading subtitles…");
  io.execute(()->{File f=null;try{
   f=stage(uri,".ass",16*1024*1024);byte[] raw;try(InputStream in=new FileInputStream(f);ByteArrayOutputStream bytes=new ByteArrayOutputStream()){byte[] buf=new byte[8192];int n;while((n=in.read(buf))!=-1)bytes.write(buf,0,n);raw=bytes.toByteArray();}
   boolean utf16=raw.length>=2&&((raw[0]==(byte)255&&raw[1]==(byte)254)||(raw[0]==(byte)254&&raw[1]==(byte)255));
   String txt=new String(raw,utf16?java.nio.charset.StandardCharsets.UTF_16:java.nio.charset.StandardCharsets.UTF_8);
   boolean ass=filename.endsWith(".ass")||filename.endsWith(".ssa")||txt.contains("[Script Info]")&&txt.contains("[Events]");
   if(ass){try(OutputStream out=new FileOutputStream(f)){out.write(txt.replace("\ufeff","").getBytes(java.nio.charset.StandardCharsets.UTF_8));}final File ready=f;f=null;runOnUiThread(()->{if(g!=generation||request!=subtitleRequest||isDestroyed()){ready.delete();return;}selectStyled(ready,-1);});}
   else {List<Cue> list=parse(uri);runOnUiThread(()->{if(g==generation&&request==subtitleRequest&&!isDestroyed()){clearStyled();external=true;cues=list;message(list.size()+" subtitle cues");}});}
  }catch(Exception e){runOnUiThread(()->{if(g==generation&&request==subtitleRequest&&!isDestroyed())message("Subtitle load failed: "+e.getMessage());});}finally{if(f!=null)f.delete();}});
 }
 private void addFont(Uri uri){
  final String n=name(uri).toLowerCase(Locale.ROOT);if(!(n.endsWith(".ttf")||n.endsWith(".otf")||n.endsWith(".ttc"))){message("Select a TTF, OTF or TTC font");return;}
  io.execute(()->{File temp=null;try{File dir=new File(getCacheDir(),"subtitle-fonts");if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException("Font directory unavailable");temp=stage(uri,n.substring(n.lastIndexOf('.')),32*1024*1024);File dest=new File(dir,temp.getName());if(!temp.renameTo(dest))throw new IOException("Font import failed");temp=null;runOnUiThread(()->{if(isDestroyed())return;fontsDir=dir;if(styledFile!=null)selectStyled(styledFile,styledTrack);else message("Font added");});}catch(Exception e){runOnUiThread(()->message(e.getMessage()));}finally{if(temp!=null)temp.delete();}});
 }
 @Override protected void onActivityResult(int req,int result,Intent data){super.onActivityResult(req,result,data);if(result!=RESULT_OK||data==null||data.getData()==null)return;Uri uri=data.getData();if(req==31){open(uri); }if(req==32)loadSubtitle(uri);if(req==33)addFont(uri);}

 @Override protected void onResume(){super.onResume();foreground=true;immersive();}
 @Override protected void onPause(){foreground=false;super.onPause();if(prepared&&player.isPlaying()){player.pause();play.setKind("play");}}
 private void release(){prepared=false;if(player!=null){player.release();player=null;}}
 @Override protected void onDestroy(){handler.removeCallbacksAndMessages(null);clearStyled();styled.close();if(embeddedFile!=null)embeddedFile.delete();release();io.shutdownNow();super.onDestroy();}
}
