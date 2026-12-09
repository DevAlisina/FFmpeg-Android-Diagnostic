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
 private Button play;
 private final Handler handler=new Handler(Looper.getMainLooper());
 private final ExecutorService io=Executors.newSingleThreadExecutor();
 private List<Cue> cues=Collections.emptyList();
 private int subtitleOffset=0;
 private static class Cue {long start,end;String text;Cue(long a,long b,String t){start=a;end=b;text=t;}}
 private Button button(LinearLayout root,String name,Runnable action){Button b=new Button(this);b.setAllCaps(false);b.setText(name);root.addView(b,new LinearLayout.LayoutParams(-1,-2));b.setOnClickListener(v->action.run());return b;}
 private LinearLayout row(LinearLayout root){LinearLayout r=new LinearLayout(this);r.setOrientation(0);root.addView(r);return r;}
 private void small(LinearLayout r,String name,Runnable action){Button b=new Button(this);b.setAllCaps(false);b.setText(name);r.addView(b,new LinearLayout.LayoutParams(0,-2,1));b.setOnClickListener(v->action.run());}
 @Override public void onCreate(Bundle b){
  super.onCreate(b);getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
  LinearLayout root=new LinearLayout(this);root.setOrientation(1);root.setPadding(12,12,12,12);setContentView(root);
  button(root,"Open media",()->pick(31,"*/*"));status=new TextView(this);status.setText("No media selected");root.addView(status);
  android.widget.FrameLayout frame=new android.widget.FrameLayout(this);frame.setBackgroundColor(0xff000000);root.addView(frame,new LinearLayout.LayoutParams(-1,0,1));
  SurfaceView surface=new SurfaceView(this);frame.addView(surface,new android.widget.FrameLayout.LayoutParams(-1,-1,Gravity.CENTER));
  subtitle=new TextView(this);subtitle.setTextColor(0xffffffff);subtitle.setTextSize(18);subtitle.setGravity(Gravity.CENTER);subtitle.setShadowLayer(3,1,1,0xff000000);
  android.widget.FrameLayout.LayoutParams sub=new android.widget.FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM);sub.bottomMargin=24;frame.addView(subtitle,sub);
  surface.getHolder().addCallback(new SurfaceHolder.Callback(){public void surfaceCreated(SurfaceHolder h){holder=h;if(player!=null)player.setDisplay(h);else if(source!=null)open(source);}public void surfaceChanged(SurfaceHolder h,int f,int w,int t){}public void surfaceDestroyed(SurfaceHolder h){holder=null;if(player!=null)player.setDisplay(null);}});
  seek=new SeekBar(this);seek.setMax(1000);root.addView(seek);clock=new TextView(this);root.addView(clock);
  seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){public void onStartTrackingTouch(SeekBar s){dragging=true;}public void onProgressChanged(SeekBar s,int p,boolean user){if(user&&prepared)clock.setText(time((long)player.getDuration()*p/1000));}public void onStopTrackingTouch(SeekBar s){if(prepared)player.seekTo((int)((long)player.getDuration()*s.getProgress()/1000));dragging=false;}});
  LinearLayout r=row(root);small(r,"−10 s",()->jump(-10000));play=new Button(this);play.setAllCaps(false);play.setText("Play");r.addView(play,new LinearLayout.LayoutParams(0,-2,1));play.setOnClickListener(v->toggle());small(r,"+10 s",()->jump(10000));
  r=row(root);small(r,"Audio",()->tracks(MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_AUDIO));small(r,"Subtitles",()->subtitleMenu());small(r,"Speed",()->speedMenu());
  r=row(root);small(r,"Volume",()->volumeMenu());small(r,"Loop",()->{if(prepared){player.setLooping(!player.isLooping());status.setText(player.isLooping()?"Loop enabled":"Loop disabled");}});small(r,"Aspect",()->{if(prepared){try{player.setVideoScalingMode(aspect?MediaPlayer.VIDEO_SCALING_MODE_SCALE_TO_FIT:MediaPlayer.VIDEO_SCALING_MODE_SCALE_TO_FIT_WITH_CROPPING);aspect=!aspect;}catch(Exception e){status.setText(e.toString());}}});
  source=getIntent().getData();if(source!=null&&holder!=null)open(source);
  handler.post(tick);
 }
 private boolean aspect;
 private void pick(int req,String mime){Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.setType(mime);i.addCategory(Intent.CATEGORY_OPENABLE);i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);startActivityForResult(i,req);}
 private void open(Uri u){
  release();source=u;prepared=false;subtitle.setText("");cues=Collections.emptyList();status.setText("Opening media…");
  try{
   MediaPlayer p=new MediaPlayer();player=p;p.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build());p.setDataSource(this,u);if(holder!=null)p.setDisplay(holder);
   p.setOnPreparedListener(x->{if(player!=x)return;prepared=true;status.setText("Ready");x.setVolume(volume,volume);x.start();applySpeed();play.setText("Pause");});
   p.setOnCompletionListener(x->{play.setText("Play");status.setText("Playback complete");});
   p.setOnErrorListener((x,w,e)->{prepared=false;status.setText("Playback error ("+w+", "+e+")");return true;});
   p.setOnTimedTextListener((x,t)->{if(cues.isEmpty())subtitle.setText(t==null?"":t.getText());});
   p.prepareAsync();
  }catch(Exception e){status.setText(e.toString());release();}
 }
 private void applySpeed(){if(prepared)try{player.setPlaybackParams(player.getPlaybackParams().setSpeed(speed));}catch(Exception e){status.setText("Speed unavailable: "+e.getMessage());}}
 private void toggle(){if(!prepared)return;if(player.isPlaying()){player.pause();play.setText("Play");}else{player.start();applySpeed();play.setText("Pause");}}
 private void jump(int delta){if(prepared)player.seekTo(Math.max(0,Math.min(player.getDuration(),player.getCurrentPosition()+delta)));}
 private String time(long ms){return String.format(Locale.US,"%02d:%02d:%02d",ms/3600000,(ms/60000)%60,(ms/1000)%60);}
 private final Runnable tick=new Runnable(){public void run(){if(prepared&&player!=null)try{int pos=player.getCurrentPosition(),dur=player.getDuration();if(!dragging){seek.setProgress(dur>0?(int)(1000L*pos/dur):0);clock.setText(time(pos)+" / "+time(dur));}if(!cues.isEmpty()){String s="";long t=pos-subtitleOffset;for(Cue c:cues){if(c.start>t)break;if(c.end>t)s=c.text;}subtitle.setText(s);}}catch(Exception ignored){}handler.postDelayed(this,200);}};
 private void tracks(int type){if(!prepared)return;MediaPlayer.TrackInfo[] list=player.getTrackInfo();ArrayList<String> labels=new ArrayList<>();ArrayList<Integer> indices=new ArrayList<>();for(int i=0;i<list.length;i++){int t=list[i].getTrackType();if(t==type||(type==MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_TIMEDTEXT&&t==MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_SUBTITLE)){labels.add("Track "+i+" · "+list[i].getLanguage());indices.add(i);}}
 if(labels.isEmpty()){status.setText("No matching tracks");return;}new AlertDialog.Builder(this).setTitle(type==2?"Audio tracks":"Subtitle tracks").setItems(labels.toArray(new String[0]),(d,n)->{try{player.selectTrack(indices.get(n));if(type!=2){cues=Collections.emptyList();subtitle.setText("");}status.setText(labels.get(n));}catch(Exception e){status.setText(e.toString());}}).show();}
 private void subtitleMenu(){new AlertDialog.Builder(this).setTitle("Subtitles").setItems(new String[]{"Embedded tracks","Open SRT / WebVTT","Disable","Timing offset"},(d,n)->{if(n==0)tracks(MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_TIMEDTEXT);if(n==1)pick(32,"*/*");if(n==2){cues=Collections.emptyList();subtitle.setText("");if(prepared)try{for(int type:new int[]{3,4}){int i=player.getSelectedTrack(type);if(i>=0)player.deselectTrack(i);}}catch(Exception ignored){}}if(n==3){EditText e=new EditText(this);e.setInputType(4098);e.setText(""+subtitleOffset);new AlertDialog.Builder(this).setTitle("Offset (milliseconds)").setView(e).setPositiveButton("Apply",(a,b)->{try{subtitleOffset=Integer.parseInt(e.getText().toString());}catch(Exception ignored){}}).setNegativeButton("Cancel",null).show();}}).show();}
 private void speedMenu(){String[] names={"0.25×","0.5×","0.75×","1×","1.25×","1.5×","2×"};float[] values={.25f,.5f,.75f,1,1.25f,1.5f,2};new AlertDialog.Builder(this).setTitle("Playback speed").setItems(names,(d,n)->{speed=values[n];if(prepared&&player.isPlaying())applySpeed();}).show();}
 private void volumeMenu(){SeekBar s=new SeekBar(this);s.setMax(100);s.setProgress((int)(volume*100));new AlertDialog.Builder(this).setTitle("Volume").setView(s).setPositiveButton("Apply",(d,n)->{volume=s.getProgress()/100f;if(prepared)player.setVolume(volume,volume);}).show();}
 private static long timestamp(String s){String[] x=s.trim().replace(',','.').split(":");double t=0;for(String a:x)t=t*60+Double.parseDouble(a);return Math.round(t*1000);}
 private List<Cue> parse(Uri uri)throws IOException{
  ArrayList<Cue> list=new ArrayList<>();try(InputStream in=getContentResolver().openInputStream(uri)){if(in==null)throw new IOException("Subtitle unavailable");ByteArrayOutputStream bytes=new ByteArrayOutputStream();byte[] buf=new byte[8192];int n;while((n=in.read(buf))!=-1){if(bytes.size()+n>4*1024*1024)throw new IOException("Subtitle exceeds 4 MB");bytes.write(buf,0,n);}String text=bytes.toString("UTF-8").replace("\r","").replace("\ufeff","");
   for(String block:text.split("\n\\s*\n")){String[] lines=block.split("\n");for(int i=0;i<lines.length;i++){if(!lines[i].contains("-->"))continue;try{String[] times=lines[i].split("-->");long a=timestamp(times[0]),b=timestamp(times[1].trim().split("\\s+")[0]);StringBuilder t=new StringBuilder();for(int j=i+1;j<lines.length;j++){if(t.length()>0)t.append('\n');t.append(lines[j]);}if(b>a)list.add(new Cue(a,b,t.toString().replaceAll("<[^>]+>","")));}catch(RuntimeException ignored){}break;}}
  }list.sort(Comparator.comparingLong(c->c.start));return list;
 }
 @Override protected void onActivityResult(int req,int result,Intent data){super.onActivityResult(req,result,data);if(result!=RESULT_OK||data==null||data.getData()==null)return;Uri uri=data.getData();if(req==31){generation++;open(uri);}if(req==32){int g=generation;io.execute(()->{try{List<Cue> c=parse(uri);runOnUiThread(()->{if(g==generation&&!isDestroyed()){cues=c;status.setText(c.size()+" subtitle cues");}});}catch(Exception e){runOnUiThread(()->status.setText(e.toString()));}});}}
 @Override protected void onPause(){super.onPause();if(prepared&&player.isPlaying()){player.pause();play.setText("Play");}}
 private void release(){prepared=false;if(player!=null){player.release();player=null;}}
 @Override protected void onDestroy(){handler.removeCallbacks(tick);release();io.shutdownNow();super.onDestroy();}
}
