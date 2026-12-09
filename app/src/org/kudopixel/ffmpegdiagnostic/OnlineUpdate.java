package org.kudopixel.ffmpegdiagnostic;
import android.app.*;
import android.content.*;
import android.os.*;
import android.widget.*;
import org.json.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.security.*;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import android.security.keystore.*;

final class OnlineUpdate {
 static final ExecutorService worker=Executors.newSingleThreadExecutor();
 static final String REPO="DevAlisina/FFmpeg-Android-Diagnostic";
 static final String KEY="github-update-token";
 static boolean busy;
 static File directory(Context c){return new File(c.getCacheDir(),"apk-updates");}
 static android.content.SharedPreferences prefs(Context c){return c.getSharedPreferences("updates",Context.MODE_PRIVATE);}
 static void cleanup(Context c){
  if(busy)return;
  int id=prefs(c).getInt("pending_session",-1);
  if(id>=0){android.content.pm.PackageInstaller.SessionInfo s=c.getPackageManager().getPackageInstaller().getSessionInfo(id);if(s!=null)return;}
  File[] files=directory(c).listFiles();if(files!=null)for(File f:files)if(f.isFile())f.delete();
  prefs(c).edit().remove("pending_session").apply();
 }
 private static javax.crypto.SecretKey key()throws Exception{
  KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);
  if(!ks.containsAlias(KEY)){KeyGenerator g=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");g.init(new KeyGenParameterSpec.Builder(KEY,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());g.generateKey();}
  return (javax.crypto.SecretKey)ks.getKey(KEY,null);
 }
 static String token(Context c)throws Exception{
  String raw=prefs(c).getString("token_enc","");if(raw.isEmpty())return "";
  byte[] b=android.util.Base64.decode(raw,android.util.Base64.NO_WRAP);if(b.length<13)throw new IOException("Invalid saved credential");
  Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.DECRYPT_MODE,key(),new GCMParameterSpec(128,Arrays.copyOfRange(b,0,12)));return new String(cipher.doFinal(Arrays.copyOfRange(b,12,b.length)),StandardCharsets.UTF_8);
 }
 static void saveToken(Context c,String token)throws Exception{
  if(token.isEmpty()){prefs(c).edit().remove("token_enc").commit();return;}
  Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,key());byte[] iv=cipher.getIV(),data=cipher.doFinal(token.getBytes(StandardCharsets.UTF_8));if(iv.length!=12)throw new IOException("Unexpected IV");
  byte[] b=new byte[iv.length+data.length];System.arraycopy(iv,0,b,0,iv.length);System.arraycopy(data,0,b,iv.length,data.length);if(!prefs(c).edit().putString("token_enc",android.util.Base64.encodeToString(b,android.util.Base64.NO_WRAP)).commit())throw new IOException("Settings not saved");
 }
 static void settings(Activity a){
  EditText e=new EditText(a);e.setSingleLine(true);e.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);e.setHint(prefs(a).contains("token_enc")?"Credential saved":"Optional token");
  new AlertDialog.Builder(a).setTitle("GitHub API token").setView(e).setNegativeButton("Cancel",null).setNeutralButton("Remove",(d,w)->{try{saveToken(a,"");}catch(Exception ex){error(a,"Settings",ex);}}).setPositiveButton("Save",(d,w)->{try{String value=e.getText().toString().trim();if(!value.isEmpty()){if(value.contains("\n")||value.contains("\r"))throw new IOException("Invalid token");saveToken(a,value);}}catch(Exception ex){error(a,"Settings",ex);}}).show();
 }
 static void error(Activity a,String title,Exception e){a.runOnUiThread(()->{if(!a.isFinishing()&&!a.isDestroyed())new AlertDialog.Builder(a).setTitle(title).setMessage(e.getMessage()==null?e.getClass().getSimpleName():e.getMessage()).setPositiveButton("OK",null).show();});}
 static HttpURLConnection connect(String address,String token,boolean api)throws IOException{
  URL u=new URL(address);
  for(int i=0;i<6;i++){
   if(!"https".equals(u.getProtocol()))throw new IOException("HTTPS required");
   String host=u.getHost().toLowerCase(Locale.ROOT);
   if(!(host.equals("api.github.com")||host.equals("github.com")||host.endsWith(".githubusercontent.com")))throw new IOException("Unexpected download host");
   HttpURLConnection c=(HttpURLConnection)u.openConnection();c.setInstanceFollowRedirects(false);c.setConnectTimeout(15000);c.setReadTimeout(30000);c.setRequestProperty("User-Agent","FFmpeg-Android-Diagnostic");c.setRequestProperty("Accept",api?"application/vnd.github+json":"application/octet-stream");
   if(api&&host.equals("api.github.com")){c.setRequestProperty("X-GitHub-Api-Version","2022-11-28");if(!token.isEmpty())c.setRequestProperty("Authorization","Bearer "+token);}
   int code=c.getResponseCode();if(code==301||code==302||code==303||code==307||code==308){String next=c.getHeaderField("Location");c.disconnect();if(next==null)throw new IOException("Missing redirect");u=new URL(u,next);continue;}
   if(code!=200){c.disconnect();throw new IOException("HTTP "+code);}return c;
  }throw new IOException("Too many redirects");
 }
 static class Asset {String name,url,digest;long size;Asset(JSONObject j)throws JSONException{name=j.getString("name");url=j.getString("browser_download_url");size=j.getLong("size");digest=j.optString("digest","");}}
 static class Release {String tag;Asset base,engine;}
 static Release latest(Context c)throws Exception{
  HttpURLConnection conn=connect("https://api.github.com/repos/"+REPO+"/releases?per_page=30",token(c),true);
  try(InputStream in=conn.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){
   byte[] buf=new byte[8192];int n;while((n=in.read(buf))!=-1){if(out.size()+n>4*1024*1024)throw new IOException("Release response too large");out.write(buf,0,n);}
   JSONArray list=new JSONArray(out.toString("UTF-8"));for(int i=0;i<list.length();i++){JSONObject j=list.getJSONObject(i);if(j.optBoolean("draft"))continue;Release r=new Release();r.tag=j.getString("tag_name");JSONArray assets=j.getJSONArray("assets");for(int k=0;k<assets.length();k++){JSONObject x=assets.getJSONObject(k);if(!"uploaded".equals(x.optString("state")))continue;String name=x.optString("name");if(name.equals("base.apk"))r.base=new Asset(x);if(name.equals("engine.apk"))r.engine=new Asset(x);}if(r.base!=null&&r.engine!=null)return r;}throw new IOException("No complete APK release found");
  }finally{conn.disconnect();}
 }
 static String size(long n){return n<1000000?String.format(Locale.US,"%.1f KB",n/1000.0):String.format(Locale.US,"%.2f MB",n/1000000.0);}
 static void check(Activity a){
  if(busy)return;busy=true;ProgressDialog progress=new ProgressDialog(a);progress.setMessage("Checking releases…");progress.setCancelable(false);progress.show();
  worker.execute(()->{try{Release r=latest(a);a.runOnUiThread(()->{busy=false;progress.dismiss();if(a.isFinishing()||a.isDestroyed())return;
   new AlertDialog.Builder(a).setTitle(r.tag).setItems(new String[]{"base.apk  ·  "+size(r.base.size),"engine.apk  ·  "+size(r.engine.size)},(d,n)->confirm(a,r,n==0?r.base:r.engine)).setNegativeButton("Cancel",null).show();});}catch(Exception e){a.runOnUiThread(()->{busy=false;progress.dismiss();});error(a,"Update check failed",e);}});
 }
 static void confirm(Activity a,Release r,Asset asset){
  new AlertDialog.Builder(a).setTitle("Download "+asset.name+"?").setMessage(r.tag+"\n"+size(asset.size)).setNegativeButton("Cancel",null).setPositiveButton("Download & install",(d,w)->{if(Updater.permission(a))download(a,asset);}).show();
 }
 static void download(Activity a,Asset asset){
  if(busy)return;busy=true;ProgressDialog p=new ProgressDialog(a);p.setTitle("Downloading "+asset.name);p.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);p.setMax(100);p.setCancelable(false);p.show();
  worker.execute(()->{File f=null;try{File dir=directory(a);if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException("Cache unavailable");f=File.createTempFile("download-",".apk",dir);long max=asset.name.equals("base.apk")?8L*1024*1024:256L*1024*1024;if(asset.size<=0||asset.size>max)throw new IOException("Invalid APK size");
   HttpURLConnection c=connect(asset.url,"",false);MessageDigest hash=MessageDigest.getInstance("SHA-256");
   try(InputStream in=c.getInputStream();OutputStream out=new FileOutputStream(f)){byte[] b=new byte[65536];long total=0;int n,prev=-1;while((n=in.read(b))!=-1){total+=n;if(total>asset.size)throw new IOException("Unexpected download size");out.write(b,0,n);hash.update(b,0,n);int pct=(int)(100*total/asset.size);if(pct!=prev){prev=pct;a.runOnUiThread(()->p.setProgress(pct));}}if(total!=asset.size)throw new IOException("Incomplete download");}finally{c.disconnect();}
   if(asset.digest.startsWith("sha256:")){StringBuilder hex=new StringBuilder();for(byte v:hash.digest())hex.append(String.format(Locale.US,"%02x",v&255));if(!asset.digest.substring(7).equalsIgnoreCase(hex.toString()))throw new IOException("Checksum mismatch");}
   Updater.installFile(a,f);f=null;
  }catch(Exception e){error(a,"Update failed",e);}finally{if(f!=null)f.delete();a.runOnUiThread(()->{busy=false;p.dismiss();});}});
 }
}
