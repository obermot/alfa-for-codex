package lab.recovery.engines;

import android.app.Service;
import android.content.Intent;
import android.os.*;
import android.os.Process;
import java.util.concurrent.CountDownLatch;
import java.io.File;
import java.io.RandomAccessFile;
import java.nio.channels.FileLock;

/** Synthetic probe. Main-thread session ownership; only the current Binder owner
 * can issue work or stop it. A dead owner with an unfinished session kills this
 * dedicated process rather than leaving an orphaned executor. No real repair writes. */
public final class DiagnosticProbeService extends Service {
    private final HandlerThread worker=new HandlerThread("diagnostic-probe");
    private final Handler main=new Handler(Looper.getMainLooper());
    private Handler work;
    private IBinder owner;
    private IBinder.DeathRecipient ownerDeath;
    private boolean running;
    @Override public void onCreate(){super.onCreate();worker.start();work=new Handler(worker.getLooper());}
    private void clearOwner(){
        IBinder previous=owner;
        IBinder.DeathRecipient death=ownerDeath;
        owner=null;ownerDeath=null;running=false;
        if(previous!=null&&death!=null)try{previous.unlinkToDeath(death,0);}catch(java.util.NoSuchElementException ignored){}
    }
    private boolean claim(Messenger reply){
        if(reply==null)return false;
        IBinder id=reply.getBinder();
        if(owner!=null)return owner.equals(id);
        owner=id;
        ownerDeath=()->main.post(()->{
            if(owner!=null&&owner.equals(id)){
                android.util.Log.i("RECOVERY_LAB","WATCH_ORPHAN_EXIT worker="+Process.myPid());
                Process.killProcess(Process.myPid());
            }
        });
        try{id.linkToDeath(ownerDeath,0);return true;}
        catch(RemoteException e){clearOwner();return false;}
    }
    private boolean owns(Messenger reply){return owner!=null&&reply!=null&&owner.equals(reply.getBinder());}
    private final Messenger endpoint=new Messenger(new Handler(Looper.getMainLooper(),m->{
        if(m.what==DiagnosticSupervisor.HELLO){
            if(claim(m.replyTo))respond(m.replyTo,DiagnosticSupervisor.HELLO,Process.myPid(),m.arg1);
            else respond(m.replyTo,DiagnosticSupervisor.BUSY,Process.myPid(),m.arg1);
            return true;
        }
        if(m.what==DiagnosticSupervisor.STOP){
            if(owns(m.replyTo))Process.killProcess(Process.myPid());
            return true;
        }
        if(m.what==DiagnosticSupervisor.PROBE){
            if(!owns(m.replyTo)||running)return true;
            running=true;
            int mode=m.arg1,nonce=m.arg2;
            Messenger reply=m.replyTo;
            String repairRoot=m.getData().getString("repair_root");
            work.post(()->{
                // Worker owns its own OS file lease for the entire critical operation.
                // Controller death does not release a lease held by a still-living worker.
                // Only the lab's dedicated worker process participates; no live Room access.
                int result;
                try(RandomAccessFile f=new RandomAccessFile(new File(getFilesDir(),"diagnostic-worker.global.lock"),"rw");
                    FileLock lease=f.getChannel().tryLock()){
                    if(lease==null){
                        result=DiagnosticSupervisor.BUSY;
                    }else{
                        respond(reply,DiagnosticSupervisor.STARTED,Process.myPid(),nonce);
                        if(mode==1){Process.killProcess(Process.myPid());return;}
                        if(mode==2){try{new CountDownLatch(1).await();}catch(InterruptedException ignored){}return;}
                        boolean accepted=mode!=3||LabRepairPipeline.run(this,repairRoot);
                        result=accepted?DiagnosticSupervisor.PROBE:DiagnosticSupervisor.REJECTED;
                    }
                }catch(Exception e){
                    android.util.Log.i("RECOVERY_LAB","WATCH_WORKER_LEASE_UNAVAILABLE "+e.getClass().getSimpleName());
                    result=DiagnosticSupervisor.BUSY;
                }
                final int outcome=result;
                main.post(()->{
                    if(!owns(reply))return;
                    clearOwner();
                    respond(reply,outcome,Process.myPid(),nonce);
                });
            });
            return true;
        }
        return false;
    }));
    private void respond(Messenger reply,int what,int pid,int nonce){
        if(reply==null)return;
        try{reply.send(Message.obtain(null,what,pid,nonce));}catch(RemoteException ignored){}
    }
    @Override public IBinder onBind(Intent i){return endpoint.getBinder();}
    @Override public void onDestroy(){
        // Android may unbind a killed controller before its Binder death callback runs.
        // Retire the entire dedicated worker if unfinished work still owns the service.
        if(owner!=null){
            android.util.Log.i("RECOVERY_LAB","WATCH_ORPHAN_UNBIND worker="+Process.myPid());
            Process.killProcess(Process.myPid());
        }
        clearOwner();worker.quitSafely();super.onDestroy();
    }
}
