package org.kudopixel.ffmpegdiagnostic;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.widget.Toast;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.Executor;
import java.util.zip.*;

final class Updater {
    private static final int MAX = 8*1024*1024;
    static void choose(Activity a){
        if(a.getApplicationInfo().splitSourceDirs==null || a.getApplicationInfo().splitSourceDirs.length==0){
            Toast.makeText(a,"Base-only updates require the installed engine split. Install both splits first.",Toast.LENGTH_LONG).show();return;
        }
        if(Build.VERSION.SDK_INT>=26&&!a.getPackageManager().canRequestPackageInstalls()){
            new AlertDialog.Builder(a).setTitle("Install permission")
                .setMessage("Android requires permission to request installation. Enable it only if you want to install an update, then return and select the APK.")
                .setNegativeButton("Cancel",null).setPositiveButton("Settings",(d,w)->{
                    a.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+a.getPackageName())));
                }).show();return;
        }
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.setType("*/*");i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);i.addCategory(Intent.CATEGORY_OPENABLE);
        a.startActivityForResult(i,8);
    }
    static void install(Activity a,Uri uri,Executor worker){
        if(uri==null)return;
        Toast.makeText(a,"Checking update…",Toast.LENGTH_SHORT).show();
        worker.execute(()->{
            File tmp=null;int id=-1;String stage="Read update";PackageInstaller pi=a.getPackageManager().getPackageInstaller();
            try{
                tmp=File.createTempFile("base-update-",".apk",a.getCacheDir());
                try(InputStream in=a.getContentResolver().openInputStream(uri);OutputStream out=new FileOutputStream(tmp)){
                    if(in==null)throw new IOException("Cannot read APK");
                    byte[] buf=new byte[32768];int n,total=0;
                    while((n=in.read(buf))!=-1){total+=n;if(total>MAX)throw new IOException("Expected a small base APK, not the complete engine");out.write(buf,0,n);}
                }
                stage="Validate update";
                PackageManager pm=a.getPackageManager();
                PackageInfo old=pm.getPackageInfo(a.getPackageName(),PackageManager.GET_SIGNATURES);
                PackageInfo next=pm.getPackageArchiveInfo(tmp.getAbsolutePath(),PackageManager.GET_SIGNATURES);
                if(next==null||!old.packageName.equals(next.packageName)||old.versionCode!=next.versionCode)throw new IOException("Package or development versionCode mismatch");
                if(old.signatures==null||next.signatures==null||!new HashSet<>(Arrays.asList(old.signatures)).equals(new HashSet<>(Arrays.asList(next.signatures))))throw new IOException("Signing certificate mismatch");
                String engine=null;
                String[] paths=a.getApplicationInfo().splitSourceDirs;
                if(paths!=null)for(String path:paths){try(ZipFile z=new ZipFile(path)){if(z.getEntry("assets/engine-split-id.txt")!=null){engine=read(z,"assets/engine-split-id.txt");break;}}}
                if(engine==null)throw new IOException("Compatible engine split not found");
                try(ZipFile z=new ZipFile(tmp)){
                    if(!engine.equals(read(z,"assets/engine-id.txt")))throw new IOException("This update requires a different FFmpeg engine");
                    if(z.getEntry("classes.dex")==null||z.getEntry("lib/arm64-v8a/libdiagnostic.so")==null)throw new IOException("Not a diagnostic base APK");
                    if(z.getEntry("lib/arm64-v8a/libavutil.so")!=null)throw new IOException("Use the base-only APK");
                }
                PackageInstaller.SessionParams p=new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_INHERIT_EXISTING);
                p.setAppPackageName(a.getPackageName());p.setSize(tmp.length());
                if(Build.VERSION.SDK_INT>=31)p.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED);
                stage="Create install session";
                id=pi.createSession(p);
                try(PackageInstaller.Session s=pi.openSession(id)){
                    stage="Write base APK";
                    try(InputStream in=new FileInputStream(tmp);OutputStream out=s.openWrite("base.apk",0,tmp.length())){
                        byte[] buf=new byte[32768];int n;long written=0;while((n=in.read(buf))!=-1){out.write(buf,0,n);written+=n;}
                        if(written!=tmp.length())throw new IOException("Incomplete APK write");
                        stage="Sync install session";s.fsync(out);
                        stage="Close APK stream";
                    }
                    stage="Commit install session";
                    Intent callback=new Intent(a,UpdateReceiver.class).setAction(a.getPackageName()+".UPDATE_RESULT");
                    int flags=PendingIntent.FLAG_UPDATE_CURRENT;if(Build.VERSION.SDK_INT>=31)flags|=PendingIntent.FLAG_MUTABLE;
                    s.commit(PendingIntent.getBroadcast(a,id,callback,flags).getIntentSender());
                }
                id=-1;
            }catch(Exception e){if(id!=-1)try{pi.abandonSession(id);}catch(Exception ignored){}String msg=stage+": "+e.toString();android.util.Log.e("DiagnosticUpdater",msg,e);a.runOnUiThread(()->new AlertDialog.Builder(a).setTitle("Update failed").setMessage(msg).setPositiveButton("OK",null).show());}
            finally{if(tmp!=null)tmp.delete();}
        });
    }
    private static String read(ZipFile z,String name)throws IOException{
        ZipEntry e=z.getEntry(name);if(e==null||e.getSize()!=64)throw new IOException("Missing engine compatibility identifier");
        try(InputStream in=z.getInputStream(e)){byte[] b=new byte[64];new DataInputStream(in).readFully(b);return new String(b,StandardCharsets.US_ASCII);}
    }
}
