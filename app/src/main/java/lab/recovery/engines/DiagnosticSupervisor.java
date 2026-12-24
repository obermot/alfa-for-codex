package lab.recovery.engines;

import android.content.*;
import android.os.*;
import android.util.AtomicFile;
import java.io.*;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicInteger;

/** Isolated, bounded, process-aware diagnostic watchdog. The probe is synthetic.
 * One maintenance lease, persistent attempt budget, no replacement until binder death.
 * Full-process freeze that prevents STOP remains fail-closed. No live database writes.
 */
public final class DiagnosticSupervisor {
    static final int HELLO=11,PROBE=12,STOP=13,STARTED=14,BUSY=15,REJECTED=16;
    public enum Outcome { HEALTHY, EXHAUSTED, BUSY, UNCONFIRMED, STATE_UNAVAILABLE, REPAIR_REJECTED }
    private final Context ctx;
    private final File root;
    private final int limit;
    private final long timeout;
    private final long connectTimeout;
    private final AtomicFile state;
    private final AtomicInteger nonces=new AtomicInteger();
    public DiagnosticSupervisor(Context ctx,File root,int limit,long timeout)throws IOException{
        this(ctx,root,limit,timeout,timeout);
    }
    /** Connection admission can be delayed by Android service restart/backoff, independently
     * of actual work. Never extend the execution/STOP budget to wait for a new connection. */
    DiagnosticSupervisor(Context ctx,File root,int limit,long timeout,long connectTimeout)throws IOException{
        this.ctx=ctx.getApplicationContext();this.root=root;this.limit=limit;this.timeout=timeout;this.connectTimeout=connectTimeout;
        if(limit<1||timeout<100||connectTimeout<100)throw new IllegalArgumentException("bounds");
        if(!root.isDirectory()&&!root.mkdirs())throw new IOException("state dir");
        state=new AtomicFile(new File(root,"attempts"));
    }
    private int read()throws IOException{
        // Missing state is allowed only before first use; a surviving marker forbids silent reset.
        try(DataInputStream in=new DataInputStream(state.openRead())){
            if(in.readInt()!=0x44534731)throw new IOException("bad state");
            int n=in.readInt();
            if(n<0||n>limit||in.read()!=-1)throw new IOException("bad count");return n;
        }catch(FileNotFoundException e){
            if(new File(root,"initialized").exists())throw new IOException("lost state",e);
            return 0;
        }
    }
    private void persist(int n)throws IOException{
        FileOutputStream f=state.startWrite();
        try{
            DataOutputStream out=new DataOutputStream(f);
            out.writeInt(0x44534731);out.writeInt(n);out.flush();
            state.finishWrite(f);
        }catch(Exception e){state.failWrite(f);throw new IOException("state write",e);}
        if(read()!=n)throw new IOException("state verification");
        File marker=new File(root,"initialized");
        if(!marker.exists())try(FileOutputStream out=new FileOutputStream(marker)){out.write(1);out.getFD().sync();}
    }
    interface ChargedHook { void afterCharge(int count)throws IOException; }
    interface StartedHook { void afterStarted(int pid)throws IOException; }
    public Outcome run(int... modes)throws InterruptedException{
        return runWithHooks(count->{},pid->{},modes);
    }
    Outcome runWithHook(ChargedHook hook,int... modes)throws InterruptedException{
        return runWithHooks(hook,pid->{},modes);
    }
    Outcome runWithHooks(ChargedHook hook,StartedHook started,int... modes)throws InterruptedException{
        return runInternal(hook,started,null,modes);
    }
    public Outcome runRepair(File repairRoot)throws InterruptedException{
        return runInternal(count->{},pid->{},repairRoot,3);
    }
    private Outcome runInternal(ChargedHook hook,StartedHook started,File repairRoot,int... modes)throws InterruptedException{
        // One global admission lock for all roots / JobScheduler entry points.
        if(Looper.myLooper()==Looper.getMainLooper())throw new IllegalStateException("off main only");
        try(RandomAccessFile f=new RandomAccessFile(new File(ctx.getFilesDir(),"diagnostic-supervisor.global.lock"),"rw")){
            FileLock global;
            try{global=f.getChannel().tryLock();}catch(OverlappingFileLockException e){return Outcome.BUSY;}
            if(global==null)return Outcome.BUSY;
            try{return runLocked(hook,started,repairRoot,modes);}finally{global.release();}
        }catch(IOException|RuntimeException e){return Outcome.STATE_UNAVAILABLE;}
    }
    private Outcome runLocked(ChargedHook hook,StartedHook started,File repairRoot,int... modes)throws InterruptedException{
        if(Looper.myLooper()==Looper.getMainLooper())throw new IllegalStateException("off main only");
        try(RandomAccessFile f=new RandomAccessFile(new File(root,"supervisor.lock"),"rw")){
            FileLock lease;
            try{lease=f.getChannel().tryLock();}catch(OverlappingFileLockException e){return Outcome.BUSY;}
            if(lease==null)return Outcome.BUSY;
            try{
                int count=read();
                for(int mode:modes){
                    if(count>=limit)return Outcome.EXHAUSTED;
                    // Charge before starting; process death cannot erase a failed attempt.
                    persist(++count);
                    hook.afterCharge(count);
                    Attempt result=attempt(mode,started,repairRoot);
                    if(result==Attempt.HEALTHY){persist(0);return Outcome.HEALTHY;}
                    if(result==Attempt.UNCONFIRMED)return Outcome.UNCONFIRMED;
                    if(result==Attempt.REJECTED)return Outcome.REPAIR_REJECTED;
                }
                return count>=limit?Outcome.EXHAUSTED:Outcome.UNCONFIRMED;
            }finally{lease.release();}
        }catch(IOException|RuntimeException e){return Outcome.STATE_UNAVAILABLE;}
    }
    private enum Attempt {HEALTHY,DEAD,UNCONFIRMED,REJECTED}
    private Attempt attempt(int mode,StartedHook started,File repairRoot)throws InterruptedException,IOException{
        CountDownLatch connected=new CountDownLatch(1),dead=new CountDownLatch(1);
        AtomicReference<IBinder> peer=new AtomicReference<>();
        AtomicReference<Exception> bindError=new AtomicReference<>();
        IBinder.DeathRecipient deathRecipient=dead::countDown;
        HandlerThread replies=new HandlerThread("supervisor-replies");replies.start();
        LinkedBlockingQueue<int[]> messages=new LinkedBlockingQueue<>();
        Messenger inbox=new Messenger(new Handler(replies.getLooper(),m->{messages.offer(new int[]{m.what,m.arg1,m.arg2});return true;}));
        Object connectionGuard=new Object();
        boolean[] retired={false};
        ServiceConnection conn=new ServiceConnection(){
            public void onServiceConnected(ComponentName n,IBinder b){
                synchronized(connectionGuard){
                    if(retired[0]||!peer.compareAndSet(null,b))return;
                    try{b.linkToDeath(deathRecipient,0);}catch(RemoteException e){dead.countDown();bindError.set(e);}
                    finally{connected.countDown();}
                }
            }
            public void onServiceDisconnected(ComponentName n){
                android.util.Log.i("RECOVERY_LAB","WATCH_BIND_DISCONNECTED");
            }
            public void onBindingDied(ComponentName n){
                // Not proof of the worker's actual death. Require Binder death or new admission.
                android.util.Log.i("RECOVERY_LAB","WATCH_BINDING_DIED");
                connected.countDown();
            }
            public void onNullBinding(ComponentName n){connected.countDown();}
        };
        boolean bound=false;
        try{
            bound=ctx.bindService(new Intent(ctx,DiagnosticProbeService.class),conn,Context.BIND_AUTO_CREATE);
            if(!bound){
                android.util.Log.i("RECOVERY_LAB","WATCH_UNCONFIRMED bind_refused");return Attempt.UNCONFIRMED;
            }
            if(!connected.await(connectTimeout,TimeUnit.MILLISECONDS)||peer.get()==null){
                android.util.Log.i("RECOVERY_LAB","WATCH_UNCONFIRMED connect_missing budget="+connectTimeout);return Attempt.UNCONFIRMED;
            }
            if(bindError.get()!=null)return dead.getCount()==0?Attempt.DEAD:Attempt.UNCONFIRMED;
            Messenger remote=new Messenger(peer.get());
            int nonce=nonces.incrementAndGet();
            Message hello=Message.obtain(null,HELLO,nonce,0);hello.replyTo=inbox;
            try{remote.send(hello);}catch(RemoteException e){return dead.await(timeout,TimeUnit.MILLISECONDS)?Attempt.DEAD:Attempt.UNCONFIRMED;}
            int[] greeting=waitMessage(messages,HELLO,nonce,dead);
            if(greeting==null){
                android.util.Log.i("RECOVERY_LAB","WATCH_UNCONFIRMED greeting_missing dead="+(dead.getCount()==0));
                return dead.getCount()==0?Attempt.DEAD:Attempt.UNCONFIRMED;
            }
            int pid=greeting[1];
            if(pid<=0||pid==android.os.Process.myPid()){
                android.util.Log.i("RECOVERY_LAB","WATCH_UNCONFIRMED greeting_identity");return Attempt.UNCONFIRMED;
            }
            int token=nonces.incrementAndGet();
            Message p=Message.obtain(null,PROBE,mode,token);p.replyTo=inbox;
            if(repairRoot!=null){Bundle data=new Bundle();data.putString("repair_root",repairRoot.getAbsolutePath());p.setData(data);}
            try{remote.send(p);}catch(RemoteException e){return dead.await(timeout,TimeUnit.MILLISECONDS)?Attempt.DEAD:Attempt.UNCONFIRMED;}
            int[] entry=waitMessage(messages,STARTED,token,dead);
            if(entry!=null&&entry[0]==BUSY&&entry[1]==pid){
                android.util.Log.i("RECOVERY_LAB","WATCH_WORKER_LEASE_BUSY pid="+pid);
                return Attempt.UNCONFIRMED;
            }
            if(entry!=null&&entry[1]==pid)started.afterStarted(pid);
            // STARTED is required evidence of actual work before accepting a successful result.
            int[] answer=entry==null||entry[1]!=pid?null:waitMessage(messages,PROBE,token,dead);
            if(answer!=null&&answer[1]==pid&&peer.get().isBinderAlive()){
                if(answer[0]==REJECTED)return Attempt.REJECTED;
                android.util.Log.i("RECOVERY_LAB","WATCHDOG healthy pid="+pid+" mode="+mode);
                return Attempt.HEALTHY;
            }
            if(dead.getCount()!=0){
                // Never kill a guessed PID or start an overlapping replacement.
                // A stopped/unresponsive control plane is not proof of worker death.
                try{Message stop=Message.obtain(null,STOP);stop.replyTo=inbox;remote.send(stop);}catch(RemoteException ignored){}
                if(!dead.await(timeout,TimeUnit.MILLISECONDS)){
                    android.util.Log.i("RECOVERY_LAB","WATCH_UNCONFIRMED stop_death_missing");return Attempt.UNCONFIRMED;
                }
            }
            android.util.Log.i("RECOVERY_LAB","WATCHDOG confirmed worker death pid="+pid+" mode="+mode);
            return Attempt.DEAD;
        }finally{
            synchronized(connectionGuard){
                retired[0]=true;
                IBinder previous=peer.get();
                if(previous!=null)try{previous.unlinkToDeath(deathRecipient,0);}catch(java.util.NoSuchElementException ignored){}
            }
            try{if(bound)ctx.unbindService(conn);}finally{replies.quitSafely();}
        }
    }
    private int[] waitMessage(LinkedBlockingQueue<int[]> q,int what,int nonce,CountDownLatch dead)throws InterruptedException{
        long end=SystemClock.elapsedRealtime()+timeout;
        while(dead.getCount()!=0&&SystemClock.elapsedRealtime()<end){
            int[] r=q.poll(Math.min(50,Math.max(1,end-SystemClock.elapsedRealtime())),TimeUnit.MILLISECONDS);
            if(r!=null&&(r[0]==what||(what==PROBE&&r[0]==REJECTED)||(what==STARTED&&r[0]==BUSY))&&r[2]==nonce)return r;
        }
        return null;
    }
}
