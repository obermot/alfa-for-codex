package lab.recovery.engines;

import android.app.Service;
import android.content.Intent;
import android.os.IBinder;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.Bundle;
import android.os.Process;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** Test-only separate process. No production components or user data. */
public final class PublicationFaultService extends Service {
    private final Messenger endpoint=new Messenger(new Handler(Looper.getMainLooper(),msg->{
        if(msg.what!=1)return false;
        Bundle b=msg.getData();
        new Thread(()->execute(b),"publication-fault").start();
        return true;
    }));
    @Override public IBinder onBind(Intent intent){return endpoint.getBinder();}
    private void marker(File f,String text)throws Exception{
        try(FileOutputStream out=new FileOutputStream(f)){
            out.write(text.getBytes(StandardCharsets.US_ASCII));out.getFD().sync();
        }
    }
    private void execute(Bundle b){
        File mark=new File(b.getString("marker"));
        try{
            GenerationStore store=new GenerationStore(new File(b.getString("root")));
            File candidate=new File(b.getString("candidate"));
            GenerationStore.Phase target=GenerationStore.Phase.valueOf(b.getString("phase"));
            store.publish(candidate,b.getString("digest"),phase->{
                if(phase!=target)return;
                try{marker(mark,"KILL:"+phase.name()+":"+Process.myPid());}
                catch(Exception e){throw new IOException("marker failed",e);}
                Process.killProcess(Process.myPid());
                throw new IOException("kill returned unexpectedly");
            });
            marker(mark,"ERROR:unreached");
        }catch(Exception e){
            try{marker(mark,"ERROR:"+e.getClass().getName());}catch(Exception ignored){}
        }finally{Process.killProcess(Process.myPid());}
    }
}
