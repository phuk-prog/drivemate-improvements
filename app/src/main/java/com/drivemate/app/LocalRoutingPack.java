package com.drivemate.app;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.util.AtomicFile;
import org.json.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.GZIPInputStream;

/** Explicit unmetered download of the pinned full-UK visual map (the old SQLite routing graph download was removed: nothing used it). */
public final class LocalRoutingPack {
    public static final String TAG="routes-20261124T044450Z-4f30f06120b2-ba57998035b63";
    static final String ROOT="https://github.com/phuk-prog/Drivemate-map/releases/download/"+TAG+"/";
    private final Context app;
    private final File folder;
    public interface Progress {void update(String message);}
    public LocalRoutingPack(Context context){
        app=context.getApplicationContext();folder=new File(app.getFilesDir(),"offline-routing/"+TAG);

    }
    public boolean unmetered(){
        ConnectivityManager cm=(ConnectivityManager)app.getSystemService(Context.CONNECTIVITY_SERVICE);
        if(cm==null)return false;
        android.net.Network n=cm.getActiveNetwork();NetworkCapabilities c=n==null?null:cm.getNetworkCapabilities(n);
        return c!=null&&c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)&&c.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)&&c.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
    }
    static MessageDigest digest()throws Exception{return MessageDigest.getInstance("SHA-256");}
    static String fileSha256(File file)throws Exception{
        MessageDigest d=digest();
        try(InputStream in=new FileInputStream(file)){byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1)d.update(b,0,n);}
        return hex(d.digest());
    }
    static String hex(byte[] b){StringBuilder s=new StringBuilder();for(byte x:b)s.append(String.format(Locale.ROOT,"%02x",x&255));return s.toString();}
    static boolean sha(String s){return s.matches("[a-f0-9]{64}");}
    private HttpURLConnection open(String name)throws Exception{return openUrl(ROOT+name);}
    private HttpURLConnection openUrl(String address)throws Exception{
        URL url=new URL(address);
        for(int i=0;i<6;i++){
            if(!unmetered())throw new IOException("Download paused: unmetered Wi-Fi required");
            String host=url.getHost();
            if(!"https".equals(url.getProtocol())||!(host.equals("github.com")||host.endsWith(".githubusercontent.com")))throw new IOException("Unexpected map download host");
            HttpURLConnection c=(HttpURLConnection)url.openConnection();c.setInstanceFollowRedirects(false);c.setConnectTimeout(15000);c.setReadTimeout(30000);c.setRequestProperty("Accept-Encoding","identity");
            int status=c.getResponseCode();
            if(status==200)return c;
            String next=c.getHeaderField("Location");c.disconnect();
            if(status<300||status>=400||next==null)throw new IOException("GitHub map download failed: HTTP "+status);
            url=new URL(url,next);
        }throw new IOException("Too many map redirects");
    }
    public boolean displayInstalled(){
        return DriveTileServer.release(app).offline(app)&&DriveTileServer.release(app).tag.equals(DriveTileServer.newest(app).tag);
    }
    /** Downloads the newest UK display map (the signed catalog's, else the built-in one) for offline use. It is
     *  used from the next app start; the release in use now keeps serving until then. */
    public synchronized void downloadDisplay(Progress progress)throws Exception{
        if(!unmetered())throw new IOException("Connect to unmetered Wi-Fi first");
        DriveTileServer.Release r=DriveTileServer.newest(app);
        File dir=r.dir(app);
        if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException("Cannot create map storage");
        File dest=new File(dir,"offline-verified.pmtiles"),stage=new File(dir,"offline-download.tmp");
        final String expected=r.sha;
        if(dest.isFile()&&dest.length()==r.size&&expected.equals(fileSha256(dest))){DriveTileServer.adopt(app,r);progress.update("UK visual map already verified");return;}
        stage.delete();if(dir.getUsableSpace()<r.size+128_000_000L)throw new IOException("Need approximately 2 GB free for visual map");
        HttpURLConnection c=openUrl(r.url);MessageDigest md=digest();long count=0,check=0;
        try{
            try(InputStream in=c.getInputStream();FileOutputStream out=new FileOutputStream(stage)){
                byte[] b=new byte[128*1024];int n;while((n=in.read(b))!=-1){count+=n;if(count>r.size)throw new IOException("Oversized map");
                    md.update(b,0,n);out.write(b,0,n);if(count-check>=8*1024*1024){check=count;if(!unmetered())throw new IOException("Wi-Fi disconnected");
                        progress.update("Downloading UK visual map "+(100*count/r.size)+"%");}}
                out.getFD().sync();
            }
            if(count!=r.size||!expected.equals(hex(md.digest())))throw new IOException("Visual map hash mismatch");
            if(!stage.renameTo(dest))throw new IOException("Cannot activate verified visual map");
            DriveTileServer.adopt(app,r);
            progress.update(r.tag.equals(DriveTileServer.release(app).tag)?"UK visual map available offline":"UK visual map "+r.tag+" ready offline · used from next start");
        }finally{c.disconnect();stage.delete();}
    }
}
