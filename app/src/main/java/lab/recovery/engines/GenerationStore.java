package lab.recovery.engines;

import android.system.Os;
import android.system.OsConstants;
import java.io.File;
import java.io.FileOutputStream;
import java.io.RandomAccessFile;
import java.io.IOException;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.io.FileDescriptor;
import java.util.UUID;

/** Lab publication of immutable verified generations, NOT replacement of a live Room DB.
 * The authoritative digest is supplied by a trusted caller; a hash of an arbitrary
 * recovered file is NOT sufficient. All readers must honor the generation pointer.
 * Retain previous generations; no garbage collection in this experiment.
 */
public final class GenerationStore {
    public enum Phase { COPY_SYNCED, GENERATION_PUBLISHED, POINTER_SYNCED, POINTER_PUBLISHED }
    public interface Fault {void after(Phase phase)throws IOException;}
    private final File root;
    public GenerationStore(File root)throws IOException{
        this.root=root;
        if(!root.isDirectory()&&!root.mkdirs())throw new IOException("cannot create store");
    }
    public static String hash(File f)throws Exception{
        MessageDigest md=MessageDigest.getInstance("SHA-256");
        try(java.io.InputStream in=Files.newInputStream(f.toPath())){
            byte[] buf=new byte[65536];int n;
            while((n=in.read(buf))!=-1)md.update(buf,0,n);
        }
        StringBuilder hex=new StringBuilder();
        for(byte b:md.digest())hex.append(String.format(java.util.Locale.ROOT,"%02x",b&255));
        return hex.toString();
    }
    private static void syncDir(File dir)throws Exception{
        FileDescriptor fd=Os.open(dir.getAbsolutePath(),OsConstants.O_RDONLY,0);
        try{if(!OsConstants.S_ISDIR(Os.fstat(fd).st_mode))throw new IOException("not directory");Os.fsync(fd);}finally{Os.close(fd);}
    }
    public File active()throws Exception{
        File p=new File(root,"active");
        String[] fields=new String(Files.readAllBytes(p.toPath()),StandardCharsets.US_ASCII).trim().split(" ");
        if(fields.length!=2||!fields[0].matches("gen-[a-f0-9-]{36}\\.db")||!fields[1].matches("[a-f0-9]{64}"))throw new IOException("invalid pointer");
        File g=new File(root,fields[0]);
        if(!g.isFile()||!hash(g).equals(fields[1]))throw new IOException("generation absent or invalid");
        return g;
    }
    public void publish(File candidate,String trustedDigest,Fault fault)throws Exception{
        if(!trustedDigest.matches("[a-f0-9]{64}"))throw new IOException("missing trusted digest");
        try(RandomAccessFile lockFile=new RandomAccessFile(new File(root,"maintenance.lock"),"rw")){
            FileLock lock;
            try{lock=lockFile.getChannel().tryLock();}catch(OverlappingFileLockException e){throw new IOException("maintenance busy",e);}
            if(lock==null)throw new IOException("maintenance busy");
            try{
                if(!hash(candidate).equals(trustedDigest))throw new IOException("candidate mismatch");
                String name="gen-"+UUID.randomUUID()+".db";
                File tmp=new File(root,name+".tmp"), generation=new File(root,name);
                File pointerTmp=new File(root,"pointer-"+UUID.randomUUID()+".tmp");
                try{
                    try(java.io.InputStream in=Files.newInputStream(candidate.toPath());FileOutputStream out=new FileOutputStream(tmp)){
                        byte[] buf=new byte[65536];int n;
                        while((n=in.read(buf))!=-1)out.write(buf,0,n);
                        out.getFD().sync();
                    }
                    if(!hash(tmp).equals(trustedDigest))throw new IOException("copy mismatch");
                    fault.after(Phase.COPY_SYNCED);
                    Files.move(tmp.toPath(),generation.toPath(),StandardCopyOption.ATOMIC_MOVE);
                    syncDir(root);fault.after(Phase.GENERATION_PUBLISHED);
                    try(FileOutputStream out=new FileOutputStream(pointerTmp)){
                        out.write((name+" "+trustedDigest+"\n").getBytes(StandardCharsets.US_ASCII));
                        out.getFD().sync();
                    }
                    fault.after(Phase.POINTER_SYNCED);
                    Files.move(pointerTmp.toPath(),new File(root,"active").toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
                    syncDir(root);fault.after(Phase.POINTER_PUBLISHED);
                }finally{tmp.delete();pointerTmp.delete();}
            }finally{lock.release();}
        }
    }
}
