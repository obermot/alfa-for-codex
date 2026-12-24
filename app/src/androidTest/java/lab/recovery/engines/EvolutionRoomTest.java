package lab.recovery.engines;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.os.Build;
import androidx.room.Room;
import androidx.room.RoomDatabase;
import androidx.sqlite.db.SupportSQLiteDatabase;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.File;
import java.io.RandomAccessFile;
import java.util.UUID;
import org.junit.Test;
import static org.junit.Assert.*;

public class EvolutionRoomTest {
    private final Context ctx=InstrumentationRegistry.getInstrumentation().getTargetContext();
    private String unique(){return "evolution-"+UUID.randomUUID()+".db";}
    private EvolutionRoom open(String name,boolean wal){
        return Room.databaseBuilder(ctx,EvolutionRoom.class,name)
            .openHelperFactory(new PreservingFactory())
            .addMigrations(EvolutionRoom.MIGRATIONS)
            .setJournalMode(wal?RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING:RoomDatabase.JournalMode.TRUNCATE)
            .build();
    }
    private File fixture(String name,int version)throws Exception{
        File f=ctx.getDatabasePath(name);
        assertTrue(f.getParentFile().isDirectory()||f.getParentFile().mkdirs());
        try(SQLiteDatabase db=SQLiteDatabase.openOrCreateDatabase(f,null)){
            db.execSQL("CREATE TABLE lab_items (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,payload TEXT NOT NULL"+
                (version>=2?",state TEXT NOT NULL DEFAULT 'PENDING'":"")+")");
            db.execSQL("INSERT INTO lab_items(id,payload) VALUES(7,'keep'),(9,'deleted')");
            db.execSQL("DELETE FROM lab_items WHERE id=9");
            if(version>=2)db.execSQL("UPDATE lab_items SET state='DONE' WHERE id=7");
            if(version>=3){
                db.execSQL("CREATE TABLE lab_tags (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,itemId INTEGER NOT NULL,tag TEXT NOT NULL)");
                db.execSQL("INSERT INTO lab_tags(id,itemId,tag) VALUES(11,7,'kept tag')");
            }
            if(version>=4){
                db.execSQL("CREATE TABLE lab_history (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,itemId INTEGER NOT NULL,action TEXT NOT NULL)");
                db.execSQL("INSERT INTO lab_history(id,itemId,action) VALUES(13,7,'kept history')");
            }
            db.setVersion(version);
        }
        return f;
    }
    private long number(SupportSQLiteDatabase db,String sql){
        try(Cursor c=db.query(sql)){assertTrue(c.moveToFirst());return c.getLong(0);}
    }
    private String text(SupportSQLiteDatabase db,String sql){
        try(Cursor c=db.query(sql)){assertTrue(c.moveToFirst());return c.getString(0);}
    }
    private void verify(SupportSQLiteDatabase db,int oldVersion){
        assertEquals(5,db.getVersion());
        assertEquals("ok",text(db,"PRAGMA integrity_check"));
        assertEquals(1,number(db,"SELECT COUNT(*) FROM lab_items"));
        assertEquals("keep",text(db,"SELECT payload FROM lab_items WHERE id=7"));
        assertEquals(oldVersion==1?"PENDING":"DONE",text(db,"SELECT state FROM lab_items WHERE id=7"));
        assertEquals(0,number(db,"SELECT COUNT(*) FROM lab_items WHERE id=9"));
        assertEquals(9,number(db,"SELECT seq FROM sqlite_sequence WHERE name='lab_items'"));
        assertEquals(oldVersion>=3?1:0,number(db,"SELECT COUNT(*) FROM lab_tags"));
        if(oldVersion>=3)assertEquals("kept tag",text(db,"SELECT tag FROM lab_tags WHERE id=11 AND itemId=7"));
        assertEquals(oldVersion>=4?1:0,number(db,"SELECT COUNT(*) FROM lab_history"));
        if(oldVersion>=4)assertEquals("kept history",text(db,"SELECT action FROM lab_history WHERE id=13 AND itemId=7"));
        assertEquals(1,number(db,"SELECT COUNT(*) FROM sqlite_master WHERE name='index_lab_items_state'"));
        assertEquals(1,number(db,"SELECT COUNT(*) FROM room_master_table WHERE id=42"));
    }
    @Test public void guardedMigrationEveryLegacyVersionAndMode()throws Exception{
        for(boolean wal:new boolean[]{false,true})for(int version=1;version<=4;version++){
            String name=unique();
            try{
                fixture(name,version);
                for(int attempt=0;attempt<2;attempt++){
                    EvolutionRoom db=open(name,wal);
                    try{verify(db.getOpenHelper().getWritableDatabase(),version);}finally{db.close();}
                }
                android.util.Log.i("RECOVERY_LAB","EVOLUTION api="+Build.VERSION.SDK_INT+" version="+version+" wal="+wal+" exact=true");
            }finally{ctx.deleteDatabase(name);}
        }
    }
    @Test public void guardedFreshAndValidEmptyDatabase()throws Exception{
        for(boolean wal:new boolean[]{false,true}){
            String name=unique();
            try{
                for(int i=0;i<2;i++){
                    EvolutionRoom db=open(name,wal);
                    try{
                        SupportSQLiteDatabase s=db.getOpenHelper().getWritableDatabase();
                        assertEquals(5,s.getVersion());assertEquals(0,number(s,"SELECT COUNT(*) FROM lab_items"));
                        assertEquals("ok",text(s,"PRAGMA integrity_check"));
                    }finally{db.close();}
                }
            }finally{ctx.deleteDatabase(name);}
        }
    }
    @Test public void unsupportedFutureVersionNeverRecreates()throws Exception{
        String name=unique();
        try{
            File f=fixture(name,4);
            try(SQLiteDatabase raw=SQLiteDatabase.openDatabase(f.getPath(),null,SQLiteDatabase.OPEN_READWRITE,ignored->{})){
                raw.setVersion(6);
            }
            EvolutionRoom db=open(name,false);
            try{
                try{db.getOpenHelper().getWritableDatabase();fail("unexpected downgrade");}
                catch(IllegalStateException expected){}
            }finally{db.close();}
            try(SQLiteDatabase raw=SQLiteDatabase.openDatabase(f.getPath(),null,SQLiteDatabase.OPEN_READONLY,ignored->{})){
                assertEquals(6,raw.getVersion());
                try(Cursor c=raw.rawQuery("SELECT id,payload FROM lab_items",null)){
                    assertTrue(c.moveToFirst());assertEquals(7,c.getLong(0));assertEquals("keep",c.getString(1));assertFalse(c.moveToNext());
                }
            }
        }finally{ctx.deleteDatabase(name);}
    }
    @Test public void headerDamageAfterMigrationPreserved()throws Exception{
        String name=unique();
        try{
            File f=fixture(name,1);
            EvolutionRoom first=open(name,false);
            try{verify(first.getOpenHelper().getWritableDatabase(),1);}finally{first.close();}
            try(RandomAccessFile rw=new RandomAccessFile(f,"rw")){rw.seek(0);rw.write(new byte[16]);rw.getFD().sync();}
            String hash=GenerationStore.hash(f);
            for(int i=0;i<2;i++){
                EvolutionRoom db=open(name,false);
                try{
                    try{db.getOpenHelper().getWritableDatabase();fail("damaged header opened");}
                    catch(PreservingFactory.CorruptionBlocked expected){}
                }finally{db.close();}
                assertTrue(f.isFile());assertEquals(hash,GenerationStore.hash(f));
            }
        }finally{ctx.deleteDatabase(name);}
    }
}
