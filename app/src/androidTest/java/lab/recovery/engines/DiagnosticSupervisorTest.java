package lab.recovery.engines;

import android.content.Context;
import android.app.job.JobScheduler;
import android.os.SystemClock;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.*;
import java.nio.file.Files;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import org.junit.Test;
import static org.junit.Assert.*;

public class DiagnosticSupervisorTest {
    private final Context ctx=InstrumentationRegistry.getInstrumentation().getTargetContext();
    private File dir()throws Exception{return Files.createTempDirectory(ctx.getCacheDir().toPath(),"watchdog-").toFile();}
    private DiagnosticSupervisor supervisor(File d)throws Exception{return new DiagnosticSupervisor(ctx,d,3,3500);}
    @Test public void healthy()throws Exception{
        File d=dir();assertEquals(DiagnosticSupervisor.Outcome.HEALTHY,supervisor(d).run(0));
        assertEquals(DiagnosticSupervisor.Outcome.HEALTHY,supervisor(d).run(0));
    }
    @Test public void actualWorkerCrash()throws Exception{
        assertEquals(DiagnosticSupervisor.Outcome.HEALTHY,supervisor(dir()).run(1,0));
    }
    @Test public void actualWorkerHang()throws Exception{
        assertEquals(DiagnosticSupervisor.Outcome.HEALTHY,supervisor(dir()).run(2,0));
    }
    @Test public void persistentRetryBudget()throws Exception{
        File d=dir();
        assertEquals(DiagnosticSupervisor.Outcome.EXHAUSTED,supervisor(d).run(1,1,1));
        assertEquals(DiagnosticSupervisor.Outcome.EXHAUSTED,supervisor(d).run(0));
    }
    @Test public void corruptJournalFailsClosed()throws Exception{
        File d=dir();
        assertEquals(DiagnosticSupervisor.Outcome.HEALTHY,supervisor(d).run(0));
        Files.write(new File(d,"attempts").toPath(),new byte[]{1,2,3});
        assertEquals(DiagnosticSupervisor.Outcome.STATE_UNAVAILABLE,supervisor(d).run(0));
    }
    @Test public void duplicateControllerBlocked()throws Exception{
        File d=dir();
        try(RandomAccessFile f=new RandomAccessFile(new File(d,"supervisor.lock"),"rw");FileLock lock=f.getChannel().lock()){
            assertEquals(DiagnosticSupervisor.Outcome.BUSY,supervisor(d).run(0));
        }
        assertEquals(DiagnosticSupervisor.Outcome.HEALTHY,supervisor(d).run(0));
    }
    @Test public void osScheduledIndependentController()throws Exception{
        File dir=new File(ctx.getFilesDir(),"watch-job"), receipt=new File(dir,"receipt");
        ctx.getSystemService(JobScheduler.class).cancel(DiagnosticWatchJob.ID);
        if(receipt.exists())assertTrue(receipt.delete());
        assertEquals(JobScheduler.RESULT_SUCCESS,DiagnosticWatchJob.schedule(ctx));
        long deadline=SystemClock.elapsedRealtime()+40000;
        try{
            while(!receipt.isFile()&&SystemClock.elapsedRealtime()<deadline)Thread.sleep(100);
            assertTrue("OS-owned job receipt missing",receipt.isFile());
            String data=new String(Files.readAllBytes(receipt.toPath()),StandardCharsets.US_ASCII);
            assertTrue(data,data.startsWith("HEALTHY:"));
            assertNotEquals(android.os.Process.myPid(),Integer.parseInt(data.split(":")[1]));
            android.util.Log.i("RECOVERY_LAB","WATCH_JOB independent controller "+data);
        }finally{ctx.getSystemService(JobScheduler.class).cancel(DiagnosticWatchJob.ID);}
    }
}
