package org.kudopixel.ffmpegdiagnostic;
import android.content.*;
import android.content.pm.PackageInstaller;
import android.widget.Toast;
public class UpdateReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c,Intent i){
        int status=i.getIntExtra(PackageInstaller.EXTRA_STATUS,PackageInstaller.STATUS_FAILURE);
        if(status==PackageInstaller.STATUS_PENDING_USER_ACTION){
            Intent confirm=i.getParcelableExtra(Intent.EXTRA_INTENT);
            if(confirm!=null){confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);try{c.startActivity(confirm);}catch(Exception e){Toast.makeText(c,"Open the app and retry installation: "+e,Toast.LENGTH_LONG).show();}}
        }else if(status==PackageInstaller.STATUS_SUCCESS){
            OnlineUpdate.prefs(c).edit().remove("pending_session").commit();
            Toast.makeText(c,"Update installed",Toast.LENGTH_LONG).show();
        }else {OnlineUpdate.prefs(c).edit().remove("pending_session").commit();Toast.makeText(c,"Update not installed: "+i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE),Toast.LENGTH_LONG).show();}
    }
}
