package lab.recovery.engines;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import com.tencent.wcdb.core.Database;
import java.io.*;
import java.nio.file.Files;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.DigestOutputStream;
import java.util.*;
import java.nio.channels.FileLock;

/** Integrated lab for synthetic LabRoom v5 only. Independent test witness is
 * provided before damage, not inferred from a recovered candidate. Never edits
 * the damaged source or switches a live Room connection. */
public final class LabRepairPipeline {
    private static SQLiteDatabase raw(File file,int flags){
        return SQLiteDatabase.openDatabase(file.getPath(),null,flags,ignored->{});
    }
    private static void field(DataOutputStream out,String value)throws IOException{
        if(value==null){out.writeInt(-1);return;}
        byte[] bytes=value.getBytes(StandardCharsets.UTF_8);out.writeInt(bytes.length);out.write(bytes);
    }
    private static String hex(byte[] bytes){
        StringBuilder s=new StringBuilder();for(byte b:bytes)s.append(String.format(Locale.ROOT,"%02x",b&255));return s.toString();
    }
    static String witness(File file)throws Exception{
        MessageDigest md=MessageDigest.getInstance("SHA-256");
        SQLiteDatabase db=raw(file,SQLiteDatabase.OPEN_READONLY);
        try{
            try(Cursor c=db.rawQuery("PRAGMA integrity_check",null)){
                if(!c.moveToFirst()||!"ok".equals(c.getString(0))||c.moveToNext())throw new IOException("integrity");
            }
            try(Cursor c=db.rawQuery("PRAGMA foreign_key_check",null)){if(c.moveToFirst())throw new IOException("foreign keys");}
            int version=db.getVersion();
            try(DataOutputStream out=new DataOutputStream(new DigestOutputStream(new OutputStream(){public void write(int b){}public void write(byte[] b,int off,int len){}},md))){
                for(String sql:new String[]{
                    "SELECT type,name,tbl_name,sql FROM sqlite_master ORDER BY type,name",
                    "SELECT id,identity_hash FROM room_master_table ORDER BY id",
                    "SELECT name,seq FROM sqlite_sequence ORDER BY name",
                    "SELECT id,body,state FROM lab_entries ORDER BY id"}){
                    field(out,sql);
                    try(Cursor c=db.rawQuery(sql,null)){
                        out.writeInt(c.getColumnCount());
                        while(c.moveToNext()){
                            out.writeByte(1);
                            for(int i=0;i<c.getColumnCount();i++){out.writeInt(c.getType(i));field(out,c.getString(i));}
                        }
                        out.writeByte(0);
                    }
                }
                out.flush();
            }
            return version+":"+hex(md.digest());
        }finally{db.close();}
    }
    private static Map<String,String> inventory(File dir)throws Exception{
        Map<String,String> result=new TreeMap<>();
        File[] files=dir.listFiles();if(files==null)throw new IOException("source absent");
        for(File f:files){
            if(!f.isFile()||Files.isSymbolicLink(f.toPath()))throw new IOException("unsupported source member");
            if(f.getName().endsWith("-wal")||f.getName().endsWith("-shm")||
              (f.getName().endsWith("-journal")&&f.length()>0))throw new IOException("live or uncertain sidecar: "+f.getName()+" bytes="+f.length());
            result.put(f.getName(),GenerationStore.hash(f));
        }
        if(!result.containsKey("source.db"))throw new IOException("missing database");
        return result;
    }
    /** Closed healthy DB only. Checkpoint via SQLite; do not delete sidecars by hand.
     * The caller owns all connections to this disposable file. */
    static void sealHealthy(File file)throws Exception{
        SQLiteDatabase db=raw(file,SQLiteDatabase.OPEN_READWRITE);
        try{
            try(Cursor c=db.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)",null)){
                if(!c.moveToFirst()||c.getInt(0)!=0)throw new IOException("checkpoint busy");
            }
            db.disableWriteAheadLogging();
            try(Cursor c=db.rawQuery("PRAGMA journal_mode=DELETE",null)){
                if(!c.moveToFirst()||!"delete".equalsIgnoreCase(c.getString(0)))throw new IOException("journal mode not sealed");
            }
        }finally{db.close();}
        for(String suffix:new String[]{"-wal","-shm","-journal"}){
            File f=new File(file.getPath()+suffix);
            if(f.exists()&&(!suffix.equals("-journal")||f.length()>0))throw new IOException("unsealed "+suffix+" bytes="+f.length());
        }
    }
    private static void removeTree(File f){
        if(f.isDirectory()){File[] children=f.listFiles();if(children!=null)for(File c:children)removeTree(c);}
        f.delete();
    }
    static boolean run(Context ctx,String path){
        if(path==null)return false;
        File work=null;
        try{
            File root=new File(path).getCanonicalFile();
            if(!root.getParentFile().equals(ctx.getCacheDir().getCanonicalFile())||
                !root.getName().startsWith("integrated-lab-"))throw new IOException("invalid lab root");
            try(RandomAccessFile lockFile=new RandomAccessFile(new File(root,"repair.lock"),"rw");
                FileLock lock=lockFile.getChannel().tryLock()){
                if(lock==null)throw new IOException("repair already active");
                File source=new File(root,"preserved");
                File manifest=new File(root,"trusted.witness");
                String expected=new WitnessLedger(manifest).committed();
                if(!expected.matches("5:[a-f0-9]{64}"))throw new IOException("invalid independent witness");
                Map<String,String> before=inventory(source);
                work=Files.createTempDirectory(root.toPath(),"candidate-").toFile();
                for(String name:before.keySet())Files.copy(new File(source,name).toPath(),new File(work,name).toPath());
                if(!before.equals(inventory(work)))throw new IOException("copy mismatch");
                File candidate=new File(work,"source.db");
                String actual=null;
                try{actual=witness(candidate);}catch(Exception ignored){}
                if(!expected.equals(actual)){
                    Database wc=new Database(candidate.getPath());
                    double score;
                    try{score=wc.retrieve((p,i)->true);}finally{wc.close();}
                    actual=witness(candidate);
                    if(actual.startsWith("0:")&&expected.substring(2).equals(actual.substring(2))){
                        SQLiteDatabase db=raw(candidate,SQLiteDatabase.OPEN_READWRITE);
                        try{db.setVersion(5);}finally{db.close();}
                        actual=witness(candidate);
                    }
                    android.util.Log.i("RECOVERY_LAB","INTEGRATED candidate score="+score+" exact="+expected.equals(actual));
                }
                if(!expected.equals(actual))throw new IOException("semantic mismatch");
                sealHealthy(candidate);
                if(!expected.equals(witness(candidate)))throw new IOException("sealed candidate mismatch");
                if(!before.equals(inventory(source)))throw new IOException("source changed");
                if(new File(candidate.getPath()+"-wal").exists()||new File(candidate.getPath()+"-shm").exists()||
                    new File(candidate.getPath()+"-journal").length()>0)throw new IOException("candidate sidecar");
                // Byte digest is only the transport check after independent semantic validation.
                new GenerationStore(new File(root,"published")).publish(candidate,GenerationStore.hash(candidate),p->{});
                android.util.Log.i("RECOVERY_LAB","INTEGRATED published exact verified generation");
                return true;
            }
        }catch(Exception e){
            android.util.Log.i("RECOVERY_LAB","INTEGRATED rejected "+e.getClass().getSimpleName()+" "+e.getMessage());
            return false;
        }finally{if(work!=null)removeTree(work);}
    }
}
