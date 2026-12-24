package lab.recovery.engines;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.security.MessageDigest;

/** Lab-only gate. Caller MUST already own exclusive maintenance access and close
 * every SQLite connection in every process. No live WAL snapshot protocol here.
 * A missing expected database, journal sidecar or uncertain copy is never treated as a new DB.
 */
public final class ClosedDatabaseGate {
    private ClosedDatabaseGate(){}
    public static final class Blocked extends IllegalStateException{
        public Blocked(String code){super(code);}
        public Blocked(String code,Throwable cause){super(code,cause);}
    }
    private static byte[] hash(File f)throws Exception{
        MessageDigest d=MessageDigest.getInstance("SHA-256");
        try(java.io.InputStream in=Files.newInputStream(f.toPath())){
            byte[] buf=new byte[65536];int n;
            while((n=in.read(buf))!=-1)d.update(buf,0,n);
        }
        return d.digest();
    }
    private static void noSidecars(File f){
        for(String suffix:new String[]{"-wal","-shm","-journal"}){
            File s=new File(f.getPath()+suffix);
            // A zero-length rollback journal can remain after TRUNCATE close.
            if(s.exists() && (!suffix.equals("-journal")||s.length()!=0))throw new Blocked("SIDECAR_PRESENT");
        }
    }
    public static void requireHealthyClosed(File expected,File scratch){
        if(!expected.isFile()||expected.length()==0)throw new Blocked("EXPECTED_DB_MISSING_OR_EMPTY");
        noSidecars(expected);
        File dir=null;
        try{
            byte[] before=hash(expected);
            dir=Files.createTempDirectory(scratch.toPath(),"closed-gate-").toFile();
            File copy=new File(dir,"inspect.db");
            Files.copy(expected.toPath(),copy.toPath());
            if(!MessageDigest.isEqual(before,hash(copy)))throw new Blocked("COPY_MISMATCH");
            SQLiteDatabase db=SQLiteDatabase.openDatabase(copy.getPath(),null,SQLiteDatabase.OPEN_READONLY,ignored->{});
            try{
                try(Cursor c=db.rawQuery("PRAGMA integrity_check",null)){
                    if(!c.moveToFirst()||!"ok".equals(c.getString(0))||c.moveToNext())throw new Blocked("INTEGRITY_FAILED");
                }
                try(Cursor c=db.rawQuery("PRAGMA foreign_key_check",null)){
                    if(c.moveToFirst())throw new Blocked("FOREIGN_KEY_FAILED");
                }
            }finally{db.close();}
            noSidecars(expected);
            if(!MessageDigest.isEqual(before,hash(expected)))throw new Blocked("SOURCE_CHANGED");
        }catch(Blocked e){throw e;}
        catch(Exception e){throw new Blocked("UNABLE_TO_VALIDATE",e);}
        finally{if(dir!=null){File[] files=dir.listFiles();if(files!=null)for(File f:files)f.delete();dir.delete();}}
    }
}
