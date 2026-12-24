package lab.recovery.engines;

import android.content.Context;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.channels.FileLock;
import java.nio.file.Files;
import org.junit.Test;
import static org.junit.Assert.*;

public class GenerationStoreTest {
    private final Context ctx=InstrumentationRegistry.getInstrumentation().getTargetContext();
    private File dir()throws Exception{return Files.createTempDirectory(ctx.getCacheDir().toPath(),"publish-").toFile();}
    private File file(File dir,String name,byte[] data)throws Exception{
        File f=new File(dir,name);Files.write(f.toPath(),data);return f;
    }
    @Test public void interruptionAtEveryPublicationPhase()throws Exception{
        for(GenerationStore.Phase phase:GenerationStore.Phase.values()){
            File root=dir(), source=dir();
            File old=file(source,"old.db",new byte[]{1,2}), next=file(source,"new.db",new byte[]{3,4});
            GenerationStore g=new GenerationStore(root);
            g.publish(old,GenerationStore.hash(old),p->{});
            File previous=g.active();
            try{g.publish(next,GenerationStore.hash(next),p->{if(p==phase)throw new IOException("injected interruption");});fail("fault not reached");}
            catch(IOException expected){assertEquals("injected interruption",expected.getMessage());}
            GenerationStore restarted=new GenerationStore(root);
            assertArrayEquals(phase==GenerationStore.Phase.POINTER_PUBLISHED?new byte[]{3,4}:new byte[]{1,2},Files.readAllBytes(restarted.active().toPath()));
            assertArrayEquals(new byte[]{1,2},Files.readAllBytes(previous.toPath()));
            android.util.Log.i("RECOVERY_LAB","PUBLISH "+phase+" valid generation retained");
        }
    }
    @Test public void unverifiedCandidateRejected()throws Exception{
        File root=dir(), source=dir();
        File old=file(source,"old.db",new byte[]{1}), other=file(source,"other.db",new byte[]{2});
        GenerationStore g=new GenerationStore(root);
        String trusted=GenerationStore.hash(old);g.publish(old,trusted,p->{});
        try{g.publish(other,trusted,p->{});fail("must reject");}catch(IOException expected){}
        assertArrayEquals(new byte[]{1},Files.readAllBytes(g.active().toPath()));
    }
    @Test public void secondWriterRejected()throws Exception{
        File root=dir(), old=file(dir(),"old.db",new byte[]{1});
        GenerationStore g=new GenerationStore(root);
        try(RandomAccessFile f=new RandomAccessFile(new File(root,"maintenance.lock"),"rw");FileLock held=f.getChannel().lock()){
            try{g.publish(old,GenerationStore.hash(old),p->{});fail("must reject");}catch(IOException expected){assertEquals("maintenance busy",expected.getMessage());}
        }
        assertFalse(new File(root,"active").exists());
    }
    @Test public void corruptedPointerFailsClosed()throws Exception{
        File root=dir(), old=file(dir(),"old.db",new byte[]{1});
        GenerationStore g=new GenerationStore(root);g.publish(old,GenerationStore.hash(old),p->{});
        File retained=g.active();Files.write(new File(root,"active").toPath(),"invalid".getBytes());
        try{g.active();fail("must reject");}catch(IOException expected){}
        assertArrayEquals(new byte[]{1},Files.readAllBytes(retained.toPath()));
    }
}
