package org.kudopixel.ffmpegdiagnostic;
import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.Executor;
import java.util.zip.*;

final class Updater {
 static void choose(Activity a){
  new AlertDialog.Builder(a).setTitle("App update").setItems(new String[]{"Check online","Select local APK"},(d,n)->{if(n==0)OnlineUpdate.check(a);else manual(a);}).setNegativeButton("Cancel",null).show();
 }
 static boolean permission(Activity a){
  if(a.getApplicationInfo().splitSourceDirs==null||a.getApplicationInfo().splitSourceDirs.length==0){OnlineUpdate.error(a,"Update",new IOException("Split installation required"));return false;}
  if(Build.VERSION.SDK_INT>=26&&!a.getPackageManager().canRequestPackageInstalls()){new AlertDialog.Builder(a).setTitle("Install permission").setMessage("Allow installation from this app, then retry.").setNegativeButton("Cancel",null).setPositiveButton("Settings",(d,w)->a.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+a.getPackageName())))).show();return false;}return true;
 }
 static void manual(Activity a){if(!permission(a))return;Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.setType("*/*");i.addCategory(Intent.CATEGORY_OPENABLE);i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);a.startActivityForResult(i,8);}
 static void install(Activity a,Uri uri,Executor ignored){
  if(uri==null||OnlineUpdate.busy)return;OnlineUpdate.busy=true;
  OnlineUpdate.worker.execute(()->{File f=null;try{File dir=OnlineUpdate.directory(a);if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException("Cache unavailable");f=File.createTempFile("manual-",".apk",dir);try(InputStream in=a.getContentResolver().openInputStream(uri);OutputStream out=new FileOutputStream(f)){if(in==null)throw new IOException("Cannot read APK");byte[] b=new byte[65536];long total=0;int n;while((n=in.read(b))!=-1){total+=n;if(total>256L*1024*1024)throw new IOException("APK too large");out.write(b,0,n);}}installFile(a,f);f=null;}catch(Exception e){OnlineUpdate.error(a,"Update failed",e);}finally{if(f!=null)f.delete();a.runOnUiThread(()->OnlineUpdate.busy=false);}});
 }
 static void installFile(Activity a,File f)throws Exception{
  PackageInstaller pi=a.getPackageManager().getPackageInstaller();int id=-1;
  try{
   int prior=OnlineUpdate.prefs(a).getInt("pending_session",-1);if(prior>=0&&pi.getSessionInfo(prior)!=null)throw new IOException("An installation is already pending");
   PackageManager pm=a.getPackageManager();PackageInfo old=pm.getPackageInfo(a.getPackageName(),PackageManager.GET_SIGNATURES),next=pm.getPackageArchiveInfo(f.getPath(),PackageManager.GET_SIGNATURES);
   if(next!=null){if(!old.packageName.equals(next.packageName)||old.versionCode!=next.versionCode)throw new IOException("Package or version mismatch");if(old.signatures==null||next.signatures==null||!new HashSet<>(Arrays.asList(old.signatures)).equals(new HashSet<>(Arrays.asList(next.signatures))))throw new IOException("Signing certificate mismatch");}
   String installedBase,installedEngine=null;try(ZipFile z=new ZipFile(a.getApplicationInfo().sourceDir)){installedBase=read(z,"assets/engine-id.txt");}
   String[] paths=a.getApplicationInfo().splitSourceDirs;if(paths!=null)for(String path:paths)try(ZipFile z=new ZipFile(path)){if(z.getEntry("assets/engine-split-id.txt")!=null){installedEngine=read(z,"assets/engine-split-id.txt");break;}}
   if(installedEngine==null)throw new IOException("Engine split missing");
   boolean engine;String name;
   try(ZipFile z=new ZipFile(f)){
    engine=z.getEntry("assets/engine-split-id.txt")!=null;
    if(engine){if(z.getEntry("classes.dex")!=null||z.getEntry("lib/arm64-v8a/libavutil.so")==null)throw new IOException("Invalid engine APK");if(!installedBase.equals(read(z,"assets/engine-split-id.txt")))throw new IOException("Engine requires matching Base; install both splits together");name="engine.apk";}
    else{if(next==null)throw new IOException("Invalid Base package");if(f.length()>8*1024*1024||z.getEntry("classes.dex")==null||z.getEntry("lib/arm64-v8a/libdiagnostic.so")==null||z.getEntry("lib/arm64-v8a/libavutil.so")!=null)throw new IOException("Invalid Base APK");if(!installedEngine.equals(read(z,"assets/engine-id.txt")))throw new IOException("Base requires matching Engine; install both splits together");name="base.apk";}
   }
   PackageInstaller.SessionParams params=new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_INHERIT_EXISTING);params.setAppPackageName(a.getPackageName());params.setSize(f.length());if(Build.VERSION.SDK_INT>=31)params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED);
   id=pi.createSession(params);
   try(PackageInstaller.Session s=pi.openSession(id)){
    try(InputStream in=new FileInputStream(f);OutputStream out=s.openWrite(name,0,f.length())){byte[] b=new byte[65536];long total=0;int n;while((n=in.read(b))!=-1){out.write(b,0,n);total+=n;}if(total!=f.length())throw new IOException("Incomplete session write");s.fsync(out);}
    if(!OnlineUpdate.prefs(a).edit().putInt("pending_session",id).commit())throw new IOException("Cannot save update state");
    Intent callback=new Intent(a,UpdateReceiver.class).setAction(a.getPackageName()+".UPDATE_RESULT");int flags=PendingIntent.FLAG_UPDATE_CURRENT;if(Build.VERSION.SDK_INT>=31)flags|=PendingIntent.FLAG_MUTABLE;s.commit(PendingIntent.getBroadcast(a,id,callback,flags).getIntentSender());
   }id=-1;
  }catch(Exception e){if(id!=-1){try{pi.abandonSession(id);}catch(Exception ignored){}OnlineUpdate.prefs(a).edit().remove("pending_session").apply();}throw e;}
 }
 static String read(ZipFile z,String name)throws IOException{ZipEntry e=z.getEntry(name);if(e==null||e.getSize()!=64)throw new IOException("Missing engine identifier");try(InputStream in=z.getInputStream(e)){byte[] b=new byte[64];new DataInputStream(in).readFully(b);return new String(b,StandardCharsets.US_ASCII);}}
}
