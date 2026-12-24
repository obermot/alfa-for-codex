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
    @Test public void osRestartsKilledControllerWithoutResettingBudget()throws Exception{
        JobScheduler scheduler=ctx.getSystemService(JobScheduler.class);
        scheduler.cancel(DiagnosticWatchJob.CRASH_ID);
        File dir=new File(ctx.getFilesDir(),"watch-job-crash");
        if(dir.exists()){
            File[] old=dir.listFiles();assertNotNull(old);
            for(File f:old)assertTrue("stale test file",f.delete());
        }
        File marker=new File(dir,"crash-marker"),receipt=new File(dir,"receipt");
        assertEquals(JobScheduler.RESULT_SUCCESS,DiagnosticWatchJob.schedule(ctx,true));
        // Only one schedule call: Android itself must recover the abandoned job.
        long deadline=SystemClock.elapsedRealtime()+120000;
        try{
            while(!receipt.isFile()&&SystemClock.elapsedRealtime()<deadline)Thread.sleep(100);
            assertTrue("controller kill marker missing",marker.isFile());
            assertTrue("OS did not restart killed job within observation window",receipt.isFile());
            String[] killed=new String(Files.readAllBytes(marker.toPath()),StandardCharsets.US_ASCII).split(":");
            String[] resumed=new String(Files.readAllBytes(receipt.toPath()),StandardCharsets.US_ASCII).split(":");
            assertEquals("1",killed[1]);
            assertEquals("HEALTHY",resumed[0]);
            assertNotEquals("controller must have restarted",killed[0],resumed[1]);
            assertEquals("attempt budget must survive death","2",resumed[2]);
            android.util.Log.i("RECOVERY_LAB","WATCH_CONTROLLER_RESTART old="+killed[0]+" new="+resumed[1]+" charged="+resumed[2]);
        }finally{scheduler.cancel(DiagnosticWatchJob.CRASH_ID);}
    }
    @Test public void globalAdmissionBlocksDifferentStateRoots()throws Exception{
        File a=dir(),b=dir();
        try(RandomAccessFile f=new RandomAccessFile(new File(ctx.getFilesDir(),"diagnostic-supervisor.global.lock"),"rw");FileLock lock=f.getChannel().lock()){
            assertEquals(DiagnosticSupervisor.Outcome.BUSY,supervisor(a).run(0));
            assertEquals(DiagnosticSupervisor.Outcome.BUSY,supervisor(b).run(0));
            assertFalse(new File(a,"attempts").exists());
            assertFalse(new File(b,"attempts").exists());
        }
        assertEquals(DiagnosticSupervisor.Outcome.HEALTHY,supervisor(b).run(0));
    }
    @Test public void controllerDiesWhileDiagnosticWorkerBlocked()throws Exception{
        JobScheduler scheduler=ctx.getSystemService(JobScheduler.class);
        scheduler.cancel(DiagnosticWatchJob.ACTIVE_CRASH_ID);
        File dir=new File(ctx.getFilesDir(),"watch-job-active-crash");
        if(dir.exists()){
            File[] old=dir.listFiles();assertNotNull(old);
            for(File f:old)assertTrue("stale test file",f.delete());
        }
        File marker=new File(dir,"crash-marker"),receipt=new File(dir,"receipt");
        assertEquals(JobScheduler.RESULT_SUCCESS,DiagnosticWatchJob.scheduleActiveCrash(ctx));
        long deadline=SystemClock.elapsedRealtime()+120000;
        try{
            while(!receipt.isFile()&&SystemClock.elapsedRealtime()<deadline)Thread.sleep(100);
            assertTrue("active worker kill marker missing",marker.isFile());
            assertTrue("OS did not restart job",receipt.isFile());
            String[] killed=new String(Files.readAllBytes(marker.toPath()),StandardCharsets.US_ASCII).split(":");
            String[] resumed=new String(Files.readAllBytes(receipt.toPath()),StandardCharsets.US_ASCII).split(":");
            assertEquals(3,killed.length);assertEquals(4,resumed.length);
            assertEquals("1",killed[1]);assertEquals("HEALTHY",resumed[0]);
            assertNotEquals(killed[0],resumed[1]);assertEquals("2",resumed[2]);
            assertNotEquals("orphaned worker must be retired",killed[2],resumed[3]);
            assertTrue(Integer.parseInt(resumed[3])>0);
            android.util.Log.i("RECOVERY_LAB","WATCH_ACTIVE_RESTART old_controller="+killed[0]+" new_controller="+resumed[1]+" old_worker="+killed[2]+" new_worker="+resumed[3]+" charged="+resumed[2]);
        }finally{scheduler.cancel(DiagnosticWatchJob.ACTIVE_CRASH_ID);}
    }
    @Test public void workerLeaseBlocksOtherProcessBeforeWork()throws Exception{
        File d=dir();
        File workerLock=new File(ctx.getFilesDir(),"diagnostic-worker.global.lock");
        try(RandomAccessFile f=new RandomAccessFile(workerLock,"rw");FileLock lease=f.getChannel().lock()){
            assertEquals(DiagnosticSupervisor.Outcome.UNCONFIRMED,
                supervisor(d).runWithHooks(count->{},pid->{throw new AssertionError("work started despite foreign lease");},0));
        }
        assertEquals(DiagnosticSupervisor.Outcome.HEALTHY,supervisor(d).run(0));
    }
    @Test public void workerLeaseHeldDuringHangAndReleasedAfterConfirmedDeath()throws Exception{
        File d=dir();
        File workerLock=new File(ctx.getFilesDir(),"diagnostic-worker.global.lock");
        int[] starts={0};
        DiagnosticSupervisor.Outcome result=supervisor(d).runWithHooks(count->{},pid->{
            // Only assert while the first worker is hanging; a healthy fast worker can finish
            // before the controller receives STARTED.
            if(++starts[0]==1){
                try(RandomAccessFile f=new RandomAccessFile(workerLock,"rw")){
                    FileLock competing=f.getChannel().tryLock();
                    if(competing!=null){competing.release();throw new AssertionError("worker did not own lease");}
                }
            }
        },2,0);
        assertEquals(DiagnosticSupervisor.Outcome.HEALTHY,result);
        assertEquals(2,starts[0]);
        try(RandomAccessFile f=new RandomAccessFile(workerLock,"rw");FileLock lease=f.getChannel().tryLock()){
            assertNotNull("worker lease must be released after actual termination/healthy completion",lease);
        }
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
