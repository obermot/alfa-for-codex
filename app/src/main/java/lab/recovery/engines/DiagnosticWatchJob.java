package lab.recovery.engines;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.PersistableBundle;
import android.os.Process;
import android.util.AtomicFile;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.*;

/** Laboratory only: system-owned job and a fault-injection mode for controller process death.
 * No guaranteed execution time. No production data. */
public final class DiagnosticWatchJob extends JobService {
    public static final int ID=48172, CRASH_ID=48173, ACTIVE_CRASH_ID=48174;
    private final ExecutorService executor=Executors.newSingleThreadExecutor();
    private final Handler main=new Handler(Looper.getMainLooper());
    private JobParameters active;
    private Future<?> work;
    private static void write(File path,String value)throws IOException{
        AtomicFile file=new AtomicFile(path);
        FileOutputStream stream=file.startWrite();
        try{stream.write(value.getBytes(StandardCharsets.US_ASCII));file.finishWrite(stream);}
        catch(Exception e){file.failWrite(stream);throw new IOException("receipt write failed",e);}
        try(InputStream in=file.openRead()){
            byte[] actual=new byte[value.length()];
            new DataInputStream(in).readFully(actual);
            if(in.read()!=-1||!value.equals(new String(actual,StandardCharsets.US_ASCII)))throw new IOException("receipt verification failed");
        }
    }
    @Override public boolean onStartJob(JobParameters p){
        if(active!=null)return false;
        active=p;
        android.util.Log.i("RECOVERY_LAB","WATCH_JOB_START id="+p.getJobId()+" pid="+Process.myPid());
        work=executor.submit(()->{
            boolean retry=false;
            try{
                int crashMode=p.getExtras().getInt("crash_mode",0);
                boolean crash=crashMode!=0;
                File dir=new File(getFilesDir(),crashMode==2?"watch-job-active-crash":crash?"watch-job-crash":"watch-job");
                DiagnosticSupervisor supervisor=new DiagnosticSupervisor(this,dir,3,5000);
                File marker=new File(dir,"crash-marker");
                int[] charged={0},workerPid={0};
                boolean inject=crash&&!marker.exists();
                DiagnosticSupervisor.Outcome result=supervisor.runWithHooks(count->{
                    charged[0]=count;
                    if(inject&&crashMode==1){
                        write(marker,Process.myPid()+":"+count);
                        android.util.Log.i("RECOVERY_LAB","WATCH_CONTROLLER_KILL pid="+Process.myPid()+" charged="+count);
                        Process.killProcess(Process.myPid());
                        throw new IOException("kill returned unexpectedly");
                    }
                },pid->{
                    workerPid[0]=pid;
                    if(inject&&crashMode==2){
                        write(marker,Process.myPid()+":"+charged[0]+":"+pid);
                        android.util.Log.i("RECOVERY_LAB","WATCH_ACTIVE_CONTROLLER_KILL controller="+Process.myPid()+" worker="+pid);
                        Process.killProcess(Process.myPid());
                        throw new IOException("kill returned unexpectedly");
                    }
                },inject&&crashMode==2?2:0);
                write(new File(dir,"receipt"),result.name()+":"+Process.myPid()+":"+charged[0]+":"+workerPid[0]);
                android.util.Log.i("RECOVERY_LAB","WATCH_JOB_RESULT "+result+" pid="+Process.myPid()+" charged="+charged[0]+" crash="+crash);
                retry=result==DiagnosticSupervisor.Outcome.BUSY||result==DiagnosticSupervisor.Outcome.UNCONFIRMED;
            }catch(InterruptedException e){Thread.currentThread().interrupt();return;}
            catch(Exception e){android.util.Log.e("RECOVERY_LAB","WATCH_JOB failed",e);}
            final boolean again=retry;
            main.post(()->{
                if(active!=p)return;
                active=null;work=null;
                jobFinished(p,again);
            });
        });
        return true;
    }
    @Override public boolean onStopJob(JobParameters p){
        android.util.Log.i("RECOVERY_LAB","WATCH_JOB_STOP id="+p.getJobId()+" pid="+Process.myPid());
        if(active==p){active=null;if(work!=null)work.cancel(true);work=null;}
        return true;
    }
    @Override public void onDestroy(){active=null;executor.shutdownNow();super.onDestroy();}
    public static int schedule(Context ctx){return schedule(ctx,false);}
    static int schedule(Context ctx,boolean crashOnce){return scheduleMode(ctx,crashOnce?1:0);}
    static int scheduleActiveCrash(Context ctx){return scheduleMode(ctx,2);}
    private static int scheduleMode(Context ctx,int mode){
        PersistableBundle extras=new PersistableBundle();extras.putInt("crash_mode",mode);
        JobInfo job=new JobInfo.Builder(mode==2?ACTIVE_CRASH_ID:mode==1?CRASH_ID:ID,new ComponentName(ctx,DiagnosticWatchJob.class))
            .setExtras(extras).setMinimumLatency(0).setOverrideDeadline(5000)
            .setBackoffCriteria(10000,JobInfo.BACKOFF_POLICY_LINEAR).build();
        return ctx.getSystemService(JobScheduler.class).schedule(job);
    }
}
