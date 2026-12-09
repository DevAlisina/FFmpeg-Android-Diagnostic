package org.kudopixel.ffmpegdiagnostic;
import android.content.ContentResolver;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import java.io.*;

final class SafOutput {
    interface Source { InputStream open() throws IOException; }
    static long write(ContentResolver resolver,Uri uri,Source source,long expected)throws IOException {
        IOException first=null;
        for(String mode:new String[]{"rwt","wt","w"}){
            try {
                long total=0;
                ParcelFileDescriptor fd=resolver.openFileDescriptor(uri,mode);
                if(fd==null)throw new IOException("Destination unavailable");
                // AutoCloseOutputStream owns the descriptor. Do not close it twice.
                try(OutputStream out=new ParcelFileDescriptor.AutoCloseOutputStream(fd);
                    InputStream in=source.open()){
                    byte[] buffer=new byte[65536];int n;
                    while((n=in.read(buffer))!=-1){out.write(buffer,0,n);total+=n;}
                    out.flush();
                    if(total!=expected)throw new IOException("Incomplete output: "+total+"/"+expected);
                }
                // Providers may use pipes; fsync is not generally supported.
                return total;
            }catch(IOException|IllegalArgumentException e){
                IOException failure=new IOException("SAF mode "+mode+": "+e.getMessage(),e);
                if(first==null)first=failure;else first.addSuppressed(failure);
                android.util.Log.w("DiagnosticSAF",failure.getMessage(),failure);
            }
        }
        throw first;
    }
    private SafOutput(){}
}
