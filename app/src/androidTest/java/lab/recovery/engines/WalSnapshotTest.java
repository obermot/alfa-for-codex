package lab.recovery.engines;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class WalSnapshotTest {
    private final Context ctx=InstrumentationRegistry.getInstrumentation().getTargetContext();
    private List<String> rows(SQLiteDatabase db){
        List<String> out=new ArrayList<>();
        try(Cursor c=db.rawQuery("SELECT id,state FROM reminders ORDER BY id",null)){
            while(c.moveToNext())out.add(c.getLong(0)+":"+c.getString(1));
        }
        return out;
    }
    private List<String> rows(File db){
        SQLiteDatabase r=SQLiteDatabase.openDatabase(db.getPath(),null,SQLiteDatabase.OPEN_READONLY,ignored->{});
        try{return rows(r);}finally{r.close();}
    }
    @Test public void committedWalAndUncommittedTransaction()throws Exception{
        File dir=Files.createTempDirectory(ctx.getCacheDir().toPath(),"wal-real-").toFile();
        File source=new File(dir,"source.db");
        SQLiteDatabase writer=SQLiteDatabase.openOrCreateDatabase(source,null);
        try{
            assertTrue(writer.enableWriteAheadLogging());
            try(Cursor c=writer.rawQuery("PRAGMA wal_autocheckpoint=0",null)){assertTrue(c.moveToFirst());}
            writer.execSQL("CREATE TABLE reminders(id INTEGER PRIMARY KEY,state TEXT NOT NULL)");
            writer.execSQL("INSERT INTO reminders VALUES(1,'PENDING'),(2,'PENDING')");
            // Flush initial schema/data; subsequent committed changes remain in WAL.
            try(Cursor c=writer.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)",null)){assertTrue(c.moveToFirst());assertEquals(0,c.getInt(0));}
            writer.execSQL("UPDATE reminders SET state='DONE' WHERE id=1");
            writer.execSQL("DELETE FROM reminders WHERE id=2");
            writer.execSQL("INSERT INTO reminders VALUES(3,'PENDING')");
            File wal=new File(source.getPath()+"-wal");
            assertTrue("real nonempty WAL required",wal.isFile()&&wal.length()>32);
            List<String> committed=Arrays.asList("1:DONE","3:PENDING");
            File first=new File(dir,"first.db");
            WalSnapshot.capture(source,first);
            assertEquals(committed,rows(first));
            writer.beginTransactionNonExclusive();
            try{
                writer.execSQL("UPDATE reminders SET state='PENDING' WHERE id=1");
                writer.execSQL("INSERT INTO reminders VALUES(4,'UNCOMMITTED')");
                File second=new File(dir,"second.db");
                WalSnapshot.capture(source,second);
                assertEquals("uncommitted state must be excluded",committed,rows(second));
                android.util.Log.i("RECOVERY_LAB","WAL snapshot excludes uncommitted, retains committed update/deletion/insertion");
            }finally{writer.endTransaction();}
            assertEquals(committed,rows(writer));
        }finally{writer.close();}
    }
    @Test public void snapshotNeverOverwritesExistingDestination()throws Exception{
        File dir=Files.createTempDirectory(ctx.getCacheDir().toPath(),"wal-existing-").toFile();
        File source=new File(dir,"source.db"), target=new File(dir,"target.db");
        SQLiteDatabase db=SQLiteDatabase.openOrCreateDatabase(source,null);
        try{db.execSQL("CREATE TABLE t(id INTEGER PRIMARY KEY)");}finally{db.close();}
        Files.write(target.toPath(),new byte[]{4,5,6});
        try{WalSnapshot.capture(source,target);fail("must refuse overwrite");}catch(IllegalArgumentException expected){}
        assertArrayEquals(new byte[]{4,5,6},Files.readAllBytes(target.toPath()));
    }
}
