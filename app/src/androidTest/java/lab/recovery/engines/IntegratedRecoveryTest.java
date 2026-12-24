package lab.recovery.engines;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import androidx.room.Room;
import androidx.room.RoomDatabase;
import androidx.sqlite.db.SupportSQLiteDatabase;
import androidx.test.platform.app.InstrumentationRegistry;
import com.tencent.wcdb.core.Database;
import java.io.*;
import java.nio.file.Files;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class IntegratedRecoveryTest {
    private final Context ctx=InstrumentationRegistry.getInstrumentation().getTargetContext();
    private void mutate(File source){
        SQLiteDatabase db=SQLiteDatabase.openDatabase(source.getPath(),null,SQLiteDatabase.OPEN_READWRITE,ignored->{});
        try{
            db.beginTransaction();
            try{
                db.execSQL("DELETE FROM lab_entries WHERE id=8");
                db.execSQL("UPDATE lab_entries SET state='DONE' WHERE id=10");
                db.execSQL("INSERT INTO lab_entries(body,state) VALUES('AFTER-BACKUP','PENDING')");
                db.setTransactionSuccessful();
            }finally{db.endTransaction();}
        }finally{db.close();}
    }
    private File fixture(boolean stale,boolean corrupt)throws Exception{
        File root=Files.createTempDirectory(ctx.getCacheDir().toPath(),"integrated-lab-").toFile();
        File originalDir=new File(root,"preserved");assertTrue(originalDir.mkdir());
        String name="fixture-"+root.getName()+".db";
        LabRoom room=Room.databaseBuilder(ctx,LabRoom.class,name).setJournalMode(RoomDatabase.JournalMode.TRUNCATE).build();
        try{
            SupportSQLiteDatabase d=room.getOpenHelper().getWritableDatabase();
            d.beginTransaction();
            try{
                for(int i=1;i<=150;i++){
                    StringBuilder text=new StringBuilder("ROWMARK-"+i+"-");
                    for(int j=0;j<30;j++)text.append("abcdefghijklmnop");
                    d.execSQL("INSERT INTO lab_entries(id,body,state) VALUES(?,?,?)",new Object[]{i,text.toString(),i%3==0?"DONE":"PENDING"});
                }
                d.execSQL("DELETE FROM lab_entries WHERE id=7");d.setTransactionSuccessful();
            }finally{d.endTransaction();}
        }finally{room.close();}
        File source=new File(originalDir,"source.db");Files.copy(ctx.getDatabasePath(name).toPath(),source.toPath());ctx.deleteDatabase(name);
        Database wc=new Database(source.getPath());assertTrue(wc.canOpen());wc.backup();wc.close();
        LabRepairPipeline.sealHealthy(source);
        WitnessLedger ledger=new WitnessLedger(new File(root,"trusted.witness"));
        String before=LabRepairPipeline.witness(source);
        ledger.initialize(before);
        if(stale){
            File shadow=new File(root,"independent-shadow.db");
            Files.copy(source.toPath(),shadow.toPath());
            mutate(shadow);LabRepairPipeline.sealHealthy(shadow);
            String after=LabRepairPipeline.witness(shadow);
            ledger.prepare(before,after);
            mutate(source);LabRepairPipeline.sealHealthy(source);
            ledger.resolveHealthy(LabRepairPipeline.witness(source));
            assertEquals(after,ledger.committed());
        }
        // Witness reading may create sidecars on some SQLite configurations; re-seal before damage.
        LabRepairPipeline.sealHealthy(source);
        if(corrupt)try(RandomAccessFile f=new RandomAccessFile(source,"rw")){f.seek(0);f.write(new byte[16]);f.getFD().sync();}
        return root;
    }
    private Map<String,String> inventory(File root)throws Exception{
        Map<String,String> result=new TreeMap<>();
        File[] files=new File(root,"preserved").listFiles();assertNotNull(files);
        for(File f:files)result.put(f.getName(),GenerationStore.hash(f));
        return result;
    }
    private void verify(boolean stale,boolean corrupt,boolean missingWitness,boolean accepted)throws Exception{
        File root=fixture(stale,corrupt);
        Map<String,String> before=inventory(root);
        File manifest=new File(root,"trusted.witness");
        String witness=new WitnessLedger(manifest).committed();
        if(missingWitness)assertTrue(manifest.delete());
        DiagnosticSupervisor s=new DiagnosticSupervisor(ctx,new File(root,"supervisor"),3,12000);
        DiagnosticSupervisor.Outcome outcome=s.runRepair(root);
        assertEquals(accepted?DiagnosticSupervisor.Outcome.HEALTHY:DiagnosticSupervisor.Outcome.REPAIR_REJECTED,outcome);
        assertEquals("all original files preserved",before,inventory(root));
        File published=new File(root,"published");
        if(accepted){
            File active=new GenerationStore(published).active();
            assertEquals(witness,LabRepairPipeline.witness(active));
            String name="verify-"+root.getName()+".db";
            LabRoom room=Room.databaseBuilder(ctx,LabRoom.class,name).createFromFile(active)
                .setJournalMode(RoomDatabase.JournalMode.TRUNCATE).build();
            try{
                try(android.database.Cursor c=room.getOpenHelper().getWritableDatabase().query("SELECT COUNT(*) FROM lab_entries")){
                    assertTrue(c.moveToFirst());assertEquals(149,c.getInt(0));
                }
            }finally{room.close();}
            assertEquals(witness,LabRepairPipeline.witness(ctx.getDatabasePath(name)));
            ctx.deleteDatabase(name);
        }else assertFalse("rejected repair must not publish",new File(published,"active").exists());
    }
    @Test public void realHeaderRepairThroughSupervisor()throws Exception{verify(false,true,false,true);}
    @Test public void staleRepairRejectedThroughSupervisor()throws Exception{verify(true,true,false,false);}
    @Test public void missingWitnessRejected()throws Exception{verify(false,true,true,false);}
    @Test public void pendingMutationBlocksRepair()throws Exception{
        File root=fixture(false,true);
        File manifest=new File(root,"trusted.witness");
        WitnessLedger ledger=new WitnessLedger(manifest);
        ledger.prepare(ledger.committed(),"5:"+String.join("",Collections.nCopies(64,"a")));
        Map<String,String> before=inventory(root);
        DiagnosticSupervisor s=new DiagnosticSupervisor(ctx,new File(root,"supervisor"),3,12000);
        assertEquals(DiagnosticSupervisor.Outcome.REPAIR_REJECTED,s.runRepair(root));
        assertEquals(before,inventory(root));
        assertFalse(new File(root,"published/active").exists());
    }
    @Test public void healthyCopyVerifiedThroughSupervisor()throws Exception{verify(false,false,false,true);}
}
