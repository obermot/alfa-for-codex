package lab.recovery.engines;
import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.database.Cursor;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.File;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import org.junit.Test;
import static org.junit.Assert.*;

public class ClosedGateTest {
    private final Context ctx=InstrumentationRegistry.getInstrumentation().getTargetContext();
    private File fixture()throws Exception{
        File dir=Files.createTempDirectory(ctx.getCacheDir().toPath(),"gate-fixture-").toFile();
        File f=new File(dir,"sample.db");
        SQLiteDatabase db=SQLiteDatabase.openOrCreateDatabase(f,null);
        try{
            db.execSQL("CREATE TABLE entries(id INTEGER PRIMARY KEY, state TEXT NOT NULL)");
            db.execSQL("CREATE INDEX idx_state ON entries(state)");
            db.execSQL("INSERT INTO entries VALUES(1,'DONE')");
        }finally{db.close();}
        return f;
    }
    private void rejected(File f,String reason){
        try{ClosedDatabaseGate.requireHealthyClosed(f,ctx.getCacheDir());fail("must reject "+reason);}
        catch(ClosedDatabaseGate.Blocked e){android.util.Log.i("RECOVERY_LAB","CLOSED_GATE "+reason+" "+e.getMessage());}
    }
    @Test public void healthy()throws Exception{
        File f=fixture();byte[] before=Files.readAllBytes(f.toPath());
        ClosedDatabaseGate.requireHealthyClosed(f,ctx.getCacheDir());
        assertArrayEquals(before,Files.readAllBytes(f.toPath()));
    }
    @Test public void missing()throws Exception{
        File f=new File(fixture().getParentFile(),"missing.db");rejected(f,"missing");assertFalse(f.exists());
    }
    @Test public void nonEmptyWalRejected()throws Exception{
        File f=fixture(), wal=new File(f.getPath()+"-wal");Files.write(wal.toPath(),new byte[]{1,2,3});
        byte[] before=Files.readAllBytes(f.toPath());rejected(f,"wal");
        assertArrayEquals(before,Files.readAllBytes(f.toPath()));assertArrayEquals(new byte[]{1,2,3},Files.readAllBytes(wal.toPath()));
    }
    @Test public void indexDamage()throws Exception{
        File f=fixture();long root,size;
        SQLiteDatabase db=SQLiteDatabase.openDatabase(f.getPath(),null,SQLiteDatabase.OPEN_READONLY,ignored->{});
        try{
            try(Cursor c=db.rawQuery("SELECT rootpage FROM sqlite_master WHERE name='idx_state'",null)){assertTrue(c.moveToFirst());root=c.getLong(0);}
            try(Cursor c=db.rawQuery("PRAGMA page_size",null)){assertTrue(c.moveToFirst());size=c.getLong(0);}
        }finally{db.close();}
        try(RandomAccessFile rw=new RandomAccessFile(f,"rw")){rw.seek((root-1)*size);rw.write(new byte[16]);}
        byte[] before=Files.readAllBytes(f.toPath());rejected(f,"index");assertArrayEquals(before,Files.readAllBytes(f.toPath()));
    }
}
