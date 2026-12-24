package lab.recovery.engines;

import android.app.job.*;
import android.content.*;
import android.os.*;
import java.io.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Lab OS-owned entry point in an independent controller process.
 * A scheduled single probe; no guarantee of exact execution time on Android.
 */
public final class DiagnosticWatchJob extends JobService {
    public static final int ID=48172;
    private final ExecutorService executor=Executors.newSingleThreadExecutor();
    @Override public boolean onStartJob(JobParameters p){
        executor.execute(()->{
            boolean retry=false;
            try{
                File dir=new File(getFilesDir(),"watch-job");
                DiagnosticSupervisor supervisor=new DiagnosticSupervisor(this,dir,3,5000);
                DiagnosticSupervisor.Outcome result=supervisor.run(0);
                android.util.AtomicFile receipt=new android.util.AtomicFile(new File(dir,"receipt"));
                FileOutputStream f=receipt.startWrite();
                try{f.write((result.name()+":"+android.os.Process.myPid()).getBytes(java.nio.charset.StandardCharsets.US_ASCII));receipt.finishWrite(f);}
                catch(Exception e){receipt.failWrite(f);throw e;}
                retry=result==DiagnosticSupervisor.Outcome.BUSY||result==DiagnosticSupervisor.Outcome.UNCONFIRMED;
            }catch(InterruptedException e){Thread.currentThread().interrupt();return;}
            catch(Exception e){android.util.Log.e("RECOVERY_LAB","WATCH_JOB failed",e);}
            final boolean again=retry;
            new Handler(Looper.getMainLooper()).post(()->jobFinished(p,again));
        });
        return true;
    }
    @Override public boolean onStopJob(JobParameters p){executor.shutdownNow();return true;}
    @Override public void onDestroy(){executor.shutdownNow();super.onDestroy();}
    public static int schedule(Context ctx){
        JobInfo job=new JobInfo.Builder(ID,new ComponentName(ctx,DiagnosticWatchJob.class))
            .setMinimumLatency(0).setOverrideDeadline(5000)
            .setBackoffCriteria(30000,JobInfo.BACKOFF_POLICY_EXPONENTIAL).build();
        return ctx.getSystemService(JobScheduler.class).schedule(job);
    }
}
