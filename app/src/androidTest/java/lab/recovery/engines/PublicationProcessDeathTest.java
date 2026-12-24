package lab.recovery.engines;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Message;
import android.os.Messenger;
import android.os.Process;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.File;
import java.nio.file.Files;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import static org.junit.Assert.*;

public class PublicationProcessDeathTest {
    private final Context ctx=InstrumentationRegistry.getInstrumentation().getTargetContext();
    private void killAt(GenerationStore.Phase phase)throws Exception{
        File root=Files.createTempDirectory(ctx.getCacheDir().toPath(),"process-death-").toFile();
        File old=new File(root,"old-source.db"),next=new File(root,"next-source.db"),mark=new File(root,"fault-marker");
        Files.write(old.toPath(),new byte[]{1,2});Files.write(next.toPath(),new byte[]{3,4});
        GenerationStore store=new GenerationStore(root);
        store.publish(old,GenerationStore.hash(old),p->{});
        File previous=store.active();
        CountDownLatch ready=new CountDownLatch(1),dead=new CountDownLatch(1);
        AtomicReference<IBinder> binder=new AtomicReference<>();
        AtomicReference<Throwable> connectError=new AtomicReference<>();
        ServiceConnection connection=new ServiceConnection(){
            @Override public void onServiceConnected(ComponentName n,IBinder b){
                if(binder.compareAndSet(null,b)){
                    try{b.linkToDeath(dead::countDown,0);}
                    catch(Exception e){connectError.set(e);}
                    finally{ready.countDown();}
                }
            }
            @Override public void onServiceDisconnected(ComponentName n){}
        };
        Intent intent=new Intent(ctx,PublicationFaultService.class);
        assertTrue(ctx.bindService(intent,connection,Context.BIND_AUTO_CREATE));
        try{
            assertTrue("worker connect timeout",ready.await(20,TimeUnit.SECONDS));
            assertNull(connectError.get());
            Bundle data=new Bundle();data.putString("root",root.getAbsolutePath());
            data.putString("candidate",next.getAbsolutePath());data.putString("marker",mark.getAbsolutePath());
            data.putString("digest",GenerationStore.hash(next));data.putString("phase",phase.name());
            Message msg=Message.obtain(null,1);msg.setData(data);
            new Messenger(binder.get()).send(msg);
            assertTrue("actual binder death required",dead.await(20,TimeUnit.SECONDS));
        }finally{ctx.unbindService(connection);}
        String signal=new String(Files.readAllBytes(mark.toPath()),StandardCharsets.US_ASCII);
        assertTrue(signal,signal.startsWith("KILL:"+phase.name()+":"));
        int killedPid=Integer.parseInt(signal.substring(signal.lastIndexOf(':')+1));
        assertNotEquals("worker must be a separate process",Process.myPid(),killedPid);
        GenerationStore restarted=new GenerationStore(root);
        assertArrayEquals(phase==GenerationStore.Phase.POINTER_PUBLISHED?new byte[]{3,4}:new byte[]{1,2},Files.readAllBytes(restarted.active().toPath()));
        assertArrayEquals(new byte[]{1,2},Files.readAllBytes(previous.toPath()));
        // A fresh writer can acquire the lock abandoned by the killed process.
        restarted.publish(next,GenerationStore.hash(next),p->{});
        assertArrayEquals(new byte[]{3,4},Files.readAllBytes(restarted.active().toPath()));
        android.util.Log.i("RECOVERY_LAB","REAL_PROCESS_DEATH "+phase+" pid="+killedPid+" verified pointer and subsequent writer");
    }
    @Test public void killAfterCopy()throws Exception{killAt(GenerationStore.Phase.COPY_SYNCED);}
    @Test public void killAfterGeneration()throws Exception{killAt(GenerationStore.Phase.GENERATION_PUBLISHED);}
    @Test public void killAfterPointerSync()throws Exception{killAt(GenerationStore.Phase.POINTER_SYNCED);}
    @Test public void killAfterPointerPublish()throws Exception{killAt(GenerationStore.Phase.POINTER_PUBLISHED);}
}
