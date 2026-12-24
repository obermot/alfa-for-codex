package lab.recovery.engines;

import android.app.Service;
import android.content.Intent;
import android.os.*;
import android.os.Process;
import java.util.concurrent.CountDownLatch;

/** Synthetic diagnostic executor, with control plane separate from the actual probe thread. */
public final class DiagnosticProbeService extends Service {
    private final HandlerThread worker=new HandlerThread("diagnostic-probe");
    private Handler work;
    @Override public void onCreate(){super.onCreate();worker.start();work=new Handler(worker.getLooper());}
    private final Messenger endpoint=new Messenger(new Handler(Looper.getMainLooper(),m->{
        if(m.what==DiagnosticSupervisor.HELLO){
            respond(m.replyTo,DiagnosticSupervisor.HELLO,Process.myPid(),m.arg1);return true;
        }
        if(m.what==DiagnosticSupervisor.STOP){Process.killProcess(Process.myPid());return true;}
        if(m.what==DiagnosticSupervisor.PROBE){
            int mode=m.arg1,nonce=m.arg2;
            Messenger reply=m.replyTo;
            work.post(()->{
                if(mode==1){Process.killProcess(Process.myPid());return;}
                if(mode==2){try{new CountDownLatch(1).await();}catch(InterruptedException ignored){}return;}
                respond(reply,DiagnosticSupervisor.PROBE,Process.myPid(),nonce);
            });
            return true;
        }
        return false;
    }));
    private void respond(Messenger reply,int what,int pid,int nonce){
        try{reply.send(Message.obtain(null,what,pid,nonce));}catch(RemoteException ignored){}
    }
    @Override public IBinder onBind(Intent i){return endpoint.getBinder();}
    @Override public void onDestroy(){worker.quitSafely();super.onDestroy();}
}
