package lab.recovery.engines;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import androidx.room.Room;
import androidx.room.RoomDatabase;
import androidx.sqlite.db.SupportSQLiteDatabase;
import androidx.test.platform.app.InstrumentationRegistry;
import com.tencent.wcdb.core.Database;
import java.io.File;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class RoomRecoveryTest {
    private final Context ctx=InstrumentationRegistry.getInstrumentation().getTargetContext();
    private byte[] hash(File f) throws Exception {return MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(f.toPath()));}
    private File fixture(String name) throws Exception {
        ctx.deleteDatabase(name);
        LabRoom room=Room.databaseBuilder(ctx,LabRoom.class,name)
            .setJournalMode(RoomDatabase.JournalMode.TRUNCATE).build();
        try {
            SupportSQLiteDatabase d=room.getOpenHelper().getWritableDatabase();
            d.beginTransaction();
            try {
                for(int i=1;i<=150;i++){
                    String body="ROWMARK-"+i+"-";
                    for(int j=0;j<30;j++)body+="abcdefghijklmnop";
                    d.execSQL("INSERT INTO lab_entries(id,body,state) VALUES(?,?,?)",new Object[]{i,body,i%3==0?"DONE":"PENDING"});
                }
                d.execSQL("DELETE FROM lab_entries WHERE id=7");
                d.setTransactionSuccessful();
            }finally{d.endTransaction();}
        }finally{room.close();}
        return ctx.getDatabasePath(name);
    }
    private SQLiteDatabase raw(File f,int flags){return SQLiteDatabase.openDatabase(f.getPath(),null,flags,ignored->{});}
    private List<String> snapshot(File f) {
        List<String> rows=new ArrayList<>();
        SQLiteDatabase db=raw(f,SQLiteDatabase.OPEN_READONLY);
        try {
            try(Cursor c=db.rawQuery("PRAGMA integrity_check",null)){
                assertTrue(c.moveToFirst());assertEquals("ok",c.getString(0));assertFalse(c.moveToNext());
            }
            try(Cursor c=db.rawQuery("PRAGMA foreign_key_check",null)){assertFalse(c.moveToFirst());}
            try(Cursor c=db.rawQuery("PRAGMA user_version",null)){assertTrue(c.moveToFirst());rows.add("version:"+c.getInt(0));}
            try(Cursor c=db.rawQuery("SELECT type,name,sql FROM sqlite_master WHERE sql IS NOT NULL ORDER BY type,name",null)){
                while(c.moveToNext())rows.add("schema:"+c.getString(0)+":"+c.getString(1)+":"+c.getString(2));
            }
            try(Cursor c=db.rawQuery("SELECT id,identity_hash FROM room_master_table ORDER BY id",null)){
                while(c.moveToNext())rows.add("room:"+c.getLong(0)+":"+c.getString(1));
            }
            try(Cursor c=db.rawQuery("SELECT name,seq FROM sqlite_sequence ORDER BY name",null)){
                while(c.moveToNext())rows.add("sequence:"+c.getString(0)+":"+c.getLong(1));
            }
            try(Cursor c=db.rawQuery("SELECT id,body,state FROM lab_entries ORDER BY id",null)){
                while(c.moveToNext())rows.add("entry:"+c.getLong(0)+":"+c.getString(1)+":"+c.getString(2));
            }
            return rows;
        }finally{db.close();}
    }
    private boolean roomOpen(File candidate,String name){
        ctx.deleteDatabase(name);
        LabRoom room=Room.databaseBuilder(ctx,LabRoom.class,name).createFromFile(candidate)
            .setJournalMode(RoomDatabase.JournalMode.TRUNCATE).build();
        try {
            SupportSQLiteDatabase db=room.getOpenHelper().getWritableDatabase();
            try(Cursor c=db.query("SELECT COUNT(*) FROM lab_entries")){return c.moveToFirst()&&c.getInt(0)>0;}
        }finally{room.close();}
    }
    private void damage(File f,long offset) throws Exception {
        try(RandomAccessFile rw=new RandomAccessFile(f,"rw")){rw.seek(offset);rw.write(new byte[16]);rw.getFD().sync();}
    }
    private long tableLeaf(File file) throws Exception {
        int pageSize;
        try(SQLiteDatabase db=raw(file,SQLiteDatabase.OPEN_READONLY);Cursor c=db.rawQuery("PRAGMA page_size",null)){
            assertTrue(c.moveToFirst());pageSize=c.getInt(0);
        }
        byte[] data=Files.readAllBytes(file.toPath());
        byte[] marker="ROWMARK-80-".getBytes(StandardCharsets.UTF_8);
        for(int p=pageSize;p+pageSize<=data.length;p+=pageSize){
            if((data[p]&255)!=13)continue;
            for(int i=p+8;i+marker.length<=p+pageSize;i++){
                int k=0;while(k<marker.length&&data[i+k]==marker[k])k++;
                if(k==marker.length)return p;
            }
        }
        throw new AssertionError("fixture marker not found in table leaf");
    }
    private void scenario(String name,boolean stale,boolean leaf) throws Exception {
        File original=fixture("fixture-"+name+".db");
        byte[] originalHash=hash(original);
        File dir=Files.createTempDirectory(ctx.getCacheDir().toPath(),"room-lab").toFile();
        File candidate=new File(dir,"candidate.db");
        Files.copy(original.toPath(),candidate.toPath());
        Database wc=new Database(candidate.getPath());
        assertTrue(wc.canOpen());wc.backup();wc.close();
        if(stale){
            SQLiteDatabase db=raw(candidate,SQLiteDatabase.OPEN_READWRITE);
            try{
                db.execSQL("DELETE FROM lab_entries WHERE id=8");
                db.execSQL("UPDATE lab_entries SET state='DONE' WHERE id=10");
                db.execSQL("INSERT INTO lab_entries(body,state) VALUES('AFTER-BACKUP','PENDING')");
            }finally{db.close();}
        }
        List<String> expected=snapshot(candidate);
        long offset=leaf?tableLeaf(candidate):0;
        damage(candidate,offset);
        // Keep the original damaged image AND all sibling recovery material files in a separate directory.
        File preserved=new File(dir,"preserved");assertTrue(preserved.mkdir());
        File[] siblings=dir.listFiles();assertNotNull(siblings);
        for(File f:siblings)if(f.isFile())Files.copy(f.toPath(),new File(preserved,f.getName()).toPath());
        File rawImage=new File(preserved,candidate.getName());byte[] damagedHash=hash(rawImage);
        Database repair=new Database(candidate.getPath());
        double score=-1;boolean exact=false,opens=false;String error="";
        try{score=repair.retrieve((p,i)->true);}
        catch(Exception e){error=e.getClass().getSimpleName();}
        finally{repair.close();}
        try{
            List<String> actual=snapshot(candidate);
            exact=expected.equals(actual);
            for(String prefix:new String[]{"version:","schema:","room:","sequence:","entry:"}){
                List<String> before=new ArrayList<>(), after=new ArrayList<>();
                for(String line:expected)if(line.startsWith(prefix))before.add(line);
                for(String line:actual)if(line.startsWith(prefix))after.add(line);
                android.util.Log.i("RECOVERY_LAB","DIFF "+name+" "+prefix+" expected="+before.size()+" actual="+after.size()+" equal="+before.equals(after));
                if(!prefix.equals("entry:")&&!before.equals(after)){
                    android.util.Log.i("RECOVERY_LAB","META "+name+" "+prefix+" expected="+before+" actual="+after);
                }
            }
        }
        catch(Exception|AssertionError e){error+=" "+e.getClass().getSimpleName();}
        // Version metadata can be repaired ONLY if an independent trusted fixture proves
        // all other fields exactly match. Never derive the expected version from a damaged header.
        boolean normalized=false;
        try{
            List<String> actual=snapshot(candidate);
            List<String> expectedRest=new ArrayList<>(expected), actualRest=new ArrayList<>(actual);
            expectedRest.removeIf(v->v.startsWith("version:"));
            actualRest.removeIf(v->v.startsWith("version:"));
            if(expectedRest.equals(actualRest)&&expected.contains("version:5")&&actual.contains("version:0")){
                SQLiteDatabase db=raw(candidate,SQLiteDatabase.OPEN_READWRITE);
                try{db.setVersion(5);}finally{db.close();}
                normalized=expected.equals(snapshot(candidate));
            }
        }catch(Exception|AssertionError e){error+=" normalization:"+e.getClass().getSimpleName();}
        android.util.Log.i("RECOVERY_LAB","NORMALIZE "+name+" exact_after="+normalized);
        if(name.equals("header-current"))assertTrue("trusted fixture metadata correction must restore exact match",normalized);
        if(name.equals("table-leaf")||name.equals("header-stale"))assertFalse("partial data must not be admitted",normalized);
        try{opens=roomOpen(candidate,"reopen-"+name+".db");}
        catch(Exception|AssertionError e){error+=" "+e.getClass().getSimpleName();}
        assertArrayEquals(originalHash,hash(original));
        assertArrayEquals(damagedHash,hash(rawImage));
        android.util.Log.i("RECOVERY_LAB","ROOM "+name+" score="+score+" exact_schema_and_rows="+exact+" room_open="+opens+" error="+error);
        // Measure compatibility rather than assume it. Never approve on score or Room open alone.
        if(exact)assertTrue("exact candidate must reopen in Room",opens);
    }
    @Test public void roomHeaderCurrentMaterial() throws Exception{scenario("header-current",false,false);}
    @Test public void roomHeaderStaleMaterial() throws Exception{scenario("header-stale",true,false);}
    @Test public void roomTableLeaf() throws Exception{scenario("table-leaf",false,true);}
    @Test public void defaultCorruptionHandling() throws Exception{
        String name="default-corrupt.db";
        File original=fixture(name);
        damage(original,0);
        File backup=File.createTempFile("damaged-room-",".db",ctx.getCacheDir());
        Files.copy(original.toPath(),backup.toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        byte[] saved=hash(backup);
        LabRoom room=Room.databaseBuilder(ctx,LabRoom.class,name).setJournalMode(RoomDatabase.JournalMode.TRUNCATE).build();
        String result="not-opened";
        try{
            SupportSQLiteDatabase db=room.getOpenHelper().getWritableDatabase();
            try(Cursor c=db.query("SELECT COUNT(*) FROM lab_entries")){if(c.moveToFirst())result="opened-rows-"+c.getInt(0);}
        }catch(Exception e){result=e.getClass().getSimpleName();}
        finally{room.close();}
        String image=!original.exists()?"deleted":MessageDigest.isEqual(saved,hash(original))?"unchanged":"changed";
        assertArrayEquals(saved,hash(backup));
        android.util.Log.i("RECOVERY_LAB","ROOM default-corruption result="+result+" input="+image);
    }
}
