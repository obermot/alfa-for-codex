package lab.recovery.engines;

import android.util.AtomicFile;
import java.io.*;
import java.nio.charset.StandardCharsets;

/** Lab protocol for independent semantic evidence. Caller holds an exclusive
 * maintenance lease across prepare, DB mutation and resolution. No cross-file
 * atomic transaction is assumed. A pending intent blocks automated repair.
 * Digests are trusted inputs, not generated from a recovered DB. */
public final class WitnessLedger {
    private final AtomicFile file;
    public WitnessLedger(File path){file=new AtomicFile(path);}
    private static boolean digest(String s){return s!=null&&s.matches("5:[a-f0-9]{64}");}
    private String[] read()throws IOException{
        try(InputStream in=file.openRead()){
            ByteArrayOutputStream buf=new ByteArrayOutputStream();
            for(int n;(n=in.read())!=-1;){if(buf.size()>=512)throw new IOException("witness too large");buf.write(n);}
            String[] s=buf.toString("US-ASCII").split("\\|",-1);
            if(s.length!=4||!(s[0].equals("C")||s[0].equals("P"))||!digest(s[2]))throw new IOException("witness invalid");
            try{if(Long.parseLong(s[1])<0)throw new IOException("epoch");}
            catch(NumberFormatException e){throw new IOException("epoch",e);}
            if(s[0].equals("C")&&!s[3].isEmpty()||s[0].equals("P")&&!digest(s[3]))throw new IOException("witness invalid");
            return s;
        }
    }
    private void write(String kind,long epoch,String before,String after)throws IOException{
        String record=kind+"|"+epoch+"|"+before+"|"+after;
        FileOutputStream out=file.startWrite();
        try{out.write(record.getBytes(StandardCharsets.US_ASCII));file.finishWrite(out);}
        catch(Exception e){file.failWrite(out);throw new IOException("witness write",e);}
        String[] actual=read();
        if(!record.equals(String.join("|",actual)))throw new IOException("witness verification");
    }
    public void initialize(String known)throws IOException{
        if(file.getBaseFile().exists()||new File(file.getBaseFile().getPath()+".bak").exists()||
            new File(file.getBaseFile().getPath()+".new").exists())throw new IOException("already initialized");
        if(!digest(known))throw new IOException("invalid digest");
        write("C",0,known,"");
    }
    public String committed()throws IOException{
        String[] s=read();
        if(!s[0].equals("C"))throw new IOException("pending mutation: recovery prohibited");
        return s[2];
    }
    public void prepare(String before,String after)throws IOException{
        String[] s=read();
        if(!s[0].equals("C")||!s[2].equals(before)||!digest(after))throw new IOException("prepare mismatch");
        long epoch=Long.parseLong(s[1]);if(epoch==Long.MAX_VALUE)throw new IOException("epoch overflow");
        write("P",epoch+1,before,after);
    }
    public void resolveHealthy(String independentlyValidatedLiveState)throws IOException{
        String[] s=read();
        if(!s[0].equals("P"))throw new IOException("no pending intent");
        if(!s[2].equals(independentlyValidatedLiveState)&&!s[3].equals(independentlyValidatedLiveState))
            throw new IOException("neither before nor after: keep pending");
        write("C",Long.parseLong(s[1]),independentlyValidatedLiveState,"");
    }
}
