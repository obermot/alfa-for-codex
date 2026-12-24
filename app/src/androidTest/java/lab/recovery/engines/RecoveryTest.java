package lab.recovery.engines;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import androidx.test.platform.app.InstrumentationRegistry;
import com.tencent.wcdb.core.Database;
import java.io.File;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class RecoveryTest {
    private byte[] digest(File f) throws Exception {
        return MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(f.toPath()));
    }
    private List<String> snapshot(File f) {
        List<String> rows = new ArrayList<>();
        // No default corruption handler: never delete the test candidate on error.
        SQLiteDatabase db = SQLiteDatabase.openDatabase(f.getPath(), null, SQLiteDatabase.OPEN_READONLY, ignored -> {});
        try {
            try (Cursor c = db.rawQuery("PRAGMA integrity_check", null)) {
                assertTrue(c.moveToFirst()); assertEquals("ok", c.getString(0)); assertFalse(c.moveToNext());
            }
            try (Cursor c = db.rawQuery("PRAGMA foreign_key_check", null)) { assertFalse(c.moveToFirst()); }
            try (Cursor c = db.rawQuery("SELECT id,body,status FROM reminders ORDER BY id", null)) {
                while (c.moveToNext()) rows.add("R:"+c.getLong(0)+":"+c.getString(1)+":"+c.getString(2));
            }
            try (Cursor c = db.rawQuery("SELECT id,reminder_id FROM events ORDER BY id", null)) {
                while (c.moveToNext()) rows.add("E:"+c.getLong(0)+":"+c.getLong(1));
            }
            return rows;
        } finally { db.close(); }
    }
    private void scenario(String name, boolean material, boolean header) throws Exception {
        Context ctx=InstrumentationRegistry.getInstrumentation().getTargetContext();
        File dir=Files.createTempDirectory(ctx.getCacheDir().toPath(),"lab-"+name).toFile();
        File original=new File(dir,"original.db");
        SQLiteDatabase s=SQLiteDatabase.openOrCreateDatabase(original,null);
        try (Cursor c=s.rawQuery("PRAGMA secure_delete=OFF",null)) { assertTrue(c.moveToFirst()); assertEquals(0,c.getInt(0)); }
        s.execSQL("CREATE TABLE reminders(id INTEGER PRIMARY KEY, body TEXT NOT NULL,status TEXT NOT NULL)");
        s.execSQL("CREATE INDEX idx_status ON reminders(status)");
        s.execSQL("CREATE TABLE events(id INTEGER PRIMARY KEY, reminder_id INTEGER NOT NULL REFERENCES reminders(id))");
        for(int i=1;i<=150;i++){
            s.execSQL("INSERT INTO reminders VALUES(?,?,?)",new Object[]{i,"synthetic-"+i,i%3==0?"DONE":"PENDING"});
            if(i%3!=0&&i!=7)s.execSQL("INSERT INTO events VALUES(?,?)",new Object[]{i,i});
        }
        s.execSQL("DELETE FROM reminders WHERE id=7");
        long page, pageSize;
        try(Cursor c=s.rawQuery("SELECT rootpage FROM sqlite_master WHERE name='idx_status'",null)){assertTrue(c.moveToFirst());page=c.getLong(0);}
        try(Cursor c=s.rawQuery("PRAGMA page_size",null)){assertTrue(c.moveToFirst());pageSize=c.getLong(0);}
        s.close();
        List<String> expected=snapshot(original);
        byte[] originalHash=digest(original);
        File candidate=new File(dir,"candidate.db");
        Files.copy(original.toPath(),candidate.toPath());
        Database wc=new Database(candidate.getPath());
        if(material){assertTrue(wc.canOpen());wc.backup();}
        wc.close();
        try(RandomAccessFile f=new RandomAccessFile(candidate,"rw")){
            f.seek(header?0:(page-1)*pageSize);f.write(new byte[16]);f.getFD().sync();
        }
        // Retain the damaged input and its recovery metadata before retrieve modifies the candidate.
        File preserved=new File(dir,"damaged-preserved.db");
        Files.copy(candidate.toPath(),preserved.toPath());
        byte[] damagedHash=digest(preserved);
        Database repair=new Database(candidate.getPath());
        double score=-1;
        boolean exact=false;
        String error="";
        try {
            score=repair.retrieve((percentage,increment)->true);
            repair.close();
            exact=expected.equals(snapshot(candidate));
        } catch(Exception|AssertionError e){error=e.getClass().getSimpleName();}
        finally {repair.close();}
        assertArrayEquals(originalHash,digest(original));
        assertArrayEquals(damagedHash,digest(preserved));
        android.util.Log.i("RECOVERY_LAB",name+" score="+score+" exact="+exact+" error="+error);
        System.out.println("RECOVERY_LAB "+name+" score="+score+" exact="+exact+" error="+error);
        if(material&&!header) assertTrue("index+metadata must recover all exact rows",exact);
        // Header and no-metadata cases are measured, not assumed successful.
    }
    @Test public void indexWithMaterial() throws Exception {scenario("index-material",true,false);}
    @Test public void headerWithMaterial() throws Exception {scenario("header-material",true,true);}
    @Test public void headerWithoutMaterial() throws Exception {scenario("header-no-material",false,true);}
    @Test public void indexWithoutMaterial() throws Exception {scenario("index-no-material",false,false);}
}
