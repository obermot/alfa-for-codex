package lab.recovery.engines;

import android.content.*;
import android.database.sqlite.SQLiteDatabase;
import android.os.*;
import android.os.Process;
import androidx.room.Room;
import androidx.room.RoomDatabase;
import androidx.sqlite.db.SupportSQLiteDatabase;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.*;
import java.nio.file.Files;
import java.nio.charset.StandardCharsets;
import java.nio.channels.FileLock;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import static org.junit.Assert.*;

public class WitnessProcessDeathTest {
    private final Context ctx=InstrumentationRegistry.getInstrumentation().getTargetContext();
    private void scenario(String phase,boolean afterCommit)throws Exception{
        File root=Files.createTempDirectory(ctx.getCacheDir().toPath(),"witness-crash-").toFile();
        String name="fixture-"+root.getName()+".db";
        LabRoom room=Room.databaseBuilder(ctx,LabRoom.class,name)
            .setJournalMode(RoomDatabase.JournalMode.TRUNCATE).build();
        try{
            SupportSQLiteDatabase db=room.getOpenHelper().getWritableDatabase();
            db.execSQL("INSERT INTO lab_entries(id,body,state) VALUES(1,'first','PENDING'),(2,'delete','PENDING')");
        }finally{room.close();}
        File live=new File(root,"live.db"),shadow=new File(root,"shadow.db"),mark=new File(root,"marker");
        Files.copy(ctx.getDatabasePath(name).toPath(),live.toPath());ctx.deleteDatabase(name);
        LabRepairPipeline.sealHealthy(live);
        Files.copy(live.toPath(),shadow.toPath());
        String before=LabRepairPipeline.witness(live);
        SQLiteDatabase db=SQLiteDatabase.openDatabase(shadow.getPath(),null,SQLiteDatabase.OPEN_READWRITE,ignored->{});
        try{
            db.beginTransaction();
            try{
                db.execSQL("UPDATE lab_entries SET state='DONE' WHERE id=1");
                db.execSQL("DELETE FROM lab_entries WHERE id=2");
                db.execSQL("INSERT INTO lab_entries(body,state) VALUES('new','PENDING')");
                db.setTransactionSuccessful();
            }finally{db.endTransaction();}
        }finally{db.close();}
        LabRepairPipeline.sealHealthy(shadow);
        String after=LabRepairPipeline.witness(shadow);assertNotEquals(before,after);
        File journal=new File(root,"trusted");new WitnessLedger(journal).initialize(before);
        CountDownLatch ready=new CountDownLatch(1),dead=new CountDownLatch(1);
        AtomicReference<IBinder> binder=new AtomicReference<>();
        AtomicReference<Exception> error=new AtomicReference<>();
        ServiceConnection conn=new ServiceConnection(){
            @Override public void onServiceConnected(ComponentName n,IBinder b){
                if(!binder.compareAndSet(null,b))return;
                try{b.linkToDeath(dead::countDown,0);}catch(RemoteException e){error.set(e);}
                finally{ready.countDown();}
            }
            @Override public void onServiceDisconnected(ComponentName n){}
        };
        assertTrue(ctx.bindService(new Intent(ctx,PublicationFaultService.class),conn,Context.BIND_AUTO_CREATE));
        try{
            assertTrue(ready.await(20,TimeUnit.SECONDS));assertNull(error.get());
            Bundle data=new Bundle();
            data.putString("root",root.getAbsolutePath());data.putString("marker",mark.getAbsolutePath());
            data.putString("phase",phase);data.putString("before",before);data.putString("after",after);
            Message m=Message.obtain(null,2);m.setData(data);new Messenger(binder.get()).send(m);
            assertTrue("actual Binder death required",dead.await(20,TimeUnit.SECONDS));
        }finally{ctx.unbindService(conn);}
        String signal=new String(Files.readAllBytes(mark.toPath()),StandardCharsets.US_ASCII);
        assertTrue(signal,signal.startsWith("KILL:"+phase+":"));
        assertNotEquals(Process.myPid(),Integer.parseInt(signal.substring(signal.lastIndexOf(':')+1)));
        try(RandomAccessFile f=new RandomAccessFile(new File(root,"lease"),"rw");FileLock lock=f.getChannel().tryLock()){
            assertNotNull("dead worker must release lease",lock);
            WitnessLedger restarted=new WitnessLedger(journal);
            if(!phase.equals("RESOLVED")){
                try{restarted.committed();fail("pending must prohibit repair");}catch(IOException expected){}
            }
            // Only a healthy, exclusively owned database can resolve a pending intent.
            // SQLite itself rolls back the interrupted transaction.
            LabRepairPipeline.sealHealthy(live);
            String actual=LabRepairPipeline.witness(live);
            assertEquals(afterCommit?after:before,actual);
            if(!phase.equals("RESOLVED"))restarted.resolveHealthy(actual);
            assertEquals(actual,restarted.committed());
            assertEquals(after,LabRepairPipeline.witness(shadow));
        }
        android.util.Log.i("RECOVERY_LAB","WITNESS_REAL_DEATH "+phase+" expected="+(afterCommit?"after":"before")+" verified");
    }
    @Test public void afterPrepared()throws Exception{scenario("PREPARED",false);}
    @Test public void inTransaction()throws Exception{scenario("IN_TRANSACTION",false);}
    @Test public void afterCommit()throws Exception{scenario("COMMITTED",true);}
    @Test public void afterResolved()throws Exception{scenario("RESOLVED",true);}
}
