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
        if(msg.what!=1&&msg.what!=2)return false;
        int type=msg.what;
        Bundle b=msg.getData();
        new Thread(()->{if(type==1)execute(b);else executeWitness(b);},"publication-fault").start();
        return true;
    }));
    @Override public IBinder onBind(Intent intent){return endpoint.getBinder();}
    private void marker(File f,String text)throws Exception{
        try(FileOutputStream out=new FileOutputStream(f)){
            out.write(text.getBytes(StandardCharsets.US_ASCII));out.getFD().sync();
        }
    }
    private void killAt(File mark,String phase)throws Exception{
        marker(mark,"KILL:"+phase+":"+Process.myPid());
        Process.killProcess(Process.myPid());
        throw new IOException("kill returned");
    }
    /** Real process interruption of the independent witness protocol.
     * Only disposable database and trusted expected digests in lab cache. */
    private void executeWitness(Bundle b){
        File mark=new File(b.getString("marker"));
        try{
            File root=new File(b.getString("root")).getCanonicalFile();
            if(!root.getParentFile().equals(getCacheDir().getCanonicalFile())||
              !root.getName().startsWith("witness-crash-"))throw new IOException("invalid lab root");
            try(java.io.RandomAccessFile file=new java.io.RandomAccessFile(new File(root,"lease"),"rw");
                java.nio.channels.FileLock lock=file.getChannel().tryLock()){
                if(lock==null)throw new IOException("busy");
                WitnessLedger ledger=new WitnessLedger(new File(root,"trusted"));
                String before=b.getString("before"),after=b.getString("after"),phase=b.getString("phase");
                File dbFile=new File(root,"live.db");
                if(!before.equals(LabRepairPipeline.witness(dbFile)))throw new IOException("before mismatch");
                ledger.prepare(before,after);
                if(phase.equals("PREPARED"))killAt(mark,phase);
                android.database.sqlite.SQLiteDatabase db=android.database.sqlite.SQLiteDatabase.openDatabase(
                    dbFile.getPath(),null,android.database.sqlite.SQLiteDatabase.OPEN_READWRITE,ignored->{});
                try{
                    db.beginTransaction();
                    try{
                        db.execSQL("UPDATE lab_entries SET state='DONE' WHERE id=1");
                        db.execSQL("DELETE FROM lab_entries WHERE id=2");
                        db.execSQL("INSERT INTO lab_entries(body,state) VALUES('new','PENDING')");
                        if(phase.equals("IN_TRANSACTION"))killAt(mark,phase);
                        db.setTransactionSuccessful();
                    }finally{db.endTransaction();}
                    if(phase.equals("COMMITTED"))killAt(mark,phase);
                }finally{db.close();}
                LabRepairPipeline.sealHealthy(dbFile);
                ledger.resolveHealthy(LabRepairPipeline.witness(dbFile));
                if(phase.equals("RESOLVED"))killAt(mark,phase);
                marker(mark,"ERROR:unreached");
            }
        }catch(Exception e){
            try{marker(mark,"ERROR:"+e.getClass().getName()+":"+e.getMessage());}catch(Exception ignored){}
        }finally{Process.killProcess(Process.myPid());}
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
