package org.kudopixel.ffmpegdiagnostic;
import android.app.*;
import android.os.*;
import android.content.*;
import android.widget.*;
import android.view.*;
public class ToolboxActivity extends Activity {
 private void entry(LinearLayout root,String title,String desc,Class<?> cls,String mode){
  TextView label=new TextView(this);label.setText(desc);label.setTextSize(13);
  Button b=new Button(this);b.setAllCaps(false);b.setText(title);root.addView(b);root.addView(label);label.setPadding(12,0,12,14);
  b.setOnClickListener(v->{Intent i=new Intent(this,cls);if(mode!=null)i.putExtra("tool",mode);startActivity(i);});
 }
 @Override public void onCreate(Bundle b){super.onCreate(b);OnlineUpdate.cleanup(this);ScrollView sc=new ScrollView(this);LinearLayout root=new LinearLayout(this);root.setOrientation(1);root.setPadding(20,20,20,20);sc.addView(root);setContentView(sc);
 TextView t=new TextView(this);t.setText("Media toolbox");t.setTextSize(26);root.addView(t);
 Button update=new Button(this);update.setText("App update");update.setAllCaps(false);root.addView(update);update.setOnClickListener(v->Updater.choose(this));
 Button settings=new Button(this);settings.setText("Settings");settings.setAllCaps(false);root.addView(settings);settings.setOnClickListener(v->OnlineUpdate.settings(this));
 entry(root,"Player","Playback, tracks, subtitles and speed",PlayerActivity.class,null);
 entry(root,"Media inspector","Container, streams and metadata",InspectorActivity.class,"inspect");
 entry(root,"Converter","Codecs, containers and advanced options",MediaActivity.class,null);
 entry(root,"Video editing","Trim, crop, rotation and video filters",MediaActivity.class,"video");
 entry(root,"Audio processing","Extract, normalize, equalize and resample",MediaActivity.class,"audio");
 entry(root,"Image tools","Extract a frame or convert an image",InspectorActivity.class,"frame");
 entry(root,"Subtitle tools","Convert SRT and WebVTT",InspectorActivity.class,"subtitle");
 entry(root,"Quality analysis","Compare decoded video frames",InspectorActivity.class,"quality");
 entry(root,"Batch conversion","Convert multiple documents using one configuration",MediaActivity.class,"batch");
 entry(root,"Filter chains","Configure sequential video and audio filters",MediaActivity.class,"filters");
 entry(root,"Capture","Record media using the system camera",InspectorActivity.class,"capture");
 entry(root,"Stream preview","Play a network stream",InspectorActivity.class,"stream");
 entry(root,"Diagnostics","SDK and hardware tests",MainActivity.class,null);
 }
 @Override protected void onActivityResult(int req,int result,Intent data){super.onActivityResult(req,result,data);if(req==8&&result==RESULT_OK&&data!=null)Updater.install(this,data.getData(),OnlineUpdate.worker);}
}
