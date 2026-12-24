package lab.recovery.engines;

import android.content.Context;
import android.database.Cursor;
import androidx.room.Room;
import androidx.room.RoomDatabase;
import androidx.sqlite.db.SupportSQLiteDatabase;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.File;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.security.MessageDigest;
import org.junit.Test;
import static org.junit.Assert.*;

public class PreservationTest {
    private final Context ctx=InstrumentationRegistry.getInstrumentation().getTargetContext();
    private LabRoom open(String name,boolean wal){
        return Room.databaseBuilder(ctx,LabRoom.class,name)
          .openHelperFactory(new PreservingFactory())
          .setJournalMode(wal?RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING:RoomDatabase.JournalMode.TRUNCATE).build();
    }
    private byte[] hash(File f)throws Exception{
        return MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(f.toPath()));
    }
    private int count(SupportSQLiteDatabase d){
        try(Cursor c=d.query("SELECT COUNT(*) FROM lab_entries")){assertTrue(c.moveToFirst());return c.getInt(0);}
    }
    private File fixture(String name,boolean wal)throws Exception{
        ctx.deleteDatabase(name);
        LabRoom room=open(name,wal);
        try{
            SupportSQLiteDatabase db=room.getOpenHelper().getWritableDatabase();
            for(int i=0;i<30;i++)db.execSQL("INSERT INTO lab_entries(body,state) VALUES(?,?)",new Object[]{"synthetic-"+i,"DONE"});
            assertEquals(30,count(db));
        }finally{room.close();}
        return ctx.getDatabasePath(name);
    }
    @Test public void healthyReopens()throws Exception{
        for(boolean wal:new boolean[]{false,true}){
            String name="guard-healthy-"+wal+".db";fixture(name,wal);
            LabRoom room=open(name,wal);
            try{assertEquals(30,count(room.getOpenHelper().getWritableDatabase()));}finally{room.close();}
        }
    }
    private void damaged(boolean wal,boolean header)throws Exception{
        String name="guard-"+wal+"-"+header+".db";
        File f=fixture(name,wal);
        long offset=0;
        if(!header){
            android.database.sqlite.SQLiteDatabase raw=android.database.sqlite.SQLiteDatabase.openDatabase(f.getPath(),null,android.database.sqlite.SQLiteDatabase.OPEN_READONLY,ignored->{});
            try{
                long page,size;
                try(Cursor c=raw.rawQuery("SELECT rootpage FROM sqlite_master WHERE name='lab_entries'",null)){assertTrue(c.moveToFirst());page=c.getLong(0);}
                try(Cursor c=raw.rawQuery("PRAGMA page_size",null)){assertTrue(c.moveToFirst());size=c.getLong(0);}
                offset=(page-1)*size;
            }finally{raw.close();}
        }
        try(RandomAccessFile rw=new RandomAccessFile(f,"rw")){rw.seek(offset);rw.write(new byte[16]);rw.getFD().sync();}
        byte[] expected=hash(f);
        for(int attempt=0;attempt<2;attempt++){
            LabRoom room=open(name,wal);
            boolean blocked=false;
            try{
                // Header cases retain the direct callback regression; table cases must pass the new pre-open gate.
                if(!header) ClosedDatabaseGate.requireHealthyClosed(f,ctx.getCacheDir());
                int rows=count(room.getOpenHelper().getWritableDatabase());
                android.util.Log.i("RECOVERY_LAB","GUARD unexpected open "+name+" rows="+rows);
            }
            catch(RuntimeException e){blocked=true;android.util.Log.i("RECOVERY_LAB","GUARD "+name+" attempt="+attempt+" blocked="+e.getClass().getSimpleName());}
            finally{room.close();}
            assertTrue("corrupt input must not open as empty",blocked);
            assertTrue("corrupt input must still exist",f.isFile());
            assertArrayEquals("damaged input must remain byte-identical",expected,hash(f));
        }
    }
    @Test public void headerTruncate()throws Exception{damaged(false,true);}
    @Test public void headerWal()throws Exception{damaged(true,true);}
    @Test public void tableTruncate()throws Exception{damaged(false,false);}
    @Test public void tableWal()throws Exception{damaged(true,false);}
}
