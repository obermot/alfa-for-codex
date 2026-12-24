package lab.recovery.engines;
import android.content.Context;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.*;
import java.nio.file.Files;
import java.util.Collections;
import org.junit.Test;
import static org.junit.Assert.*;

public class WitnessLedgerTest {
    private final Context ctx=InstrumentationRegistry.getInstrumentation().getTargetContext();
    private String d(String c){return "5:"+String.join("",Collections.nCopies(64,c));}
    private File path()throws Exception{return new File(Files.createTempDirectory(ctx.getCacheDir().toPath(),"witness-").toFile(),"trusted");}
    private void blocked(WitnessLedger ledger)throws Exception{
        try{ledger.committed();fail("pending or missing evidence must block");}catch(IOException expected){}
    }
    @Test public void crashBeforeDbCommit()throws Exception{
        File p=path();WitnessLedger l=new WitnessLedger(p);l.initialize(d("a"));l.prepare(d("a"),d("b"));
        WitnessLedger restarted=new WitnessLedger(p);blocked(restarted);restarted.resolveHealthy(d("a"));assertEquals(d("a"),restarted.committed());
    }
    @Test public void crashAfterDbCommit()throws Exception{
        File p=path();WitnessLedger l=new WitnessLedger(p);l.initialize(d("a"));l.prepare(d("a"),d("b"));
        WitnessLedger restarted=new WitnessLedger(p);blocked(restarted);restarted.resolveHealthy(d("b"));assertEquals(d("b"),restarted.committed());
    }
    @Test public void thirdStateRemainsBlocked()throws Exception{
        File p=path();WitnessLedger l=new WitnessLedger(p);l.initialize(d("a"));l.prepare(d("a"),d("b"));
        try{l.resolveHealthy(d("c"));fail("unknown state");}catch(IOException expected){}
        blocked(new WitnessLedger(p));
    }
    @Test public void staleIntentCannotReplaceCurrent()throws Exception{
        File p=path();WitnessLedger l=new WitnessLedger(p);l.initialize(d("a"));l.prepare(d("a"),d("b"));l.resolveHealthy(d("b"));
        try{l.prepare(d("a"),d("c"));fail("stale before digest");}catch(IOException expected){}
        assertEquals(d("b"),l.committed());
    }
    @Test public void damagedOrMissingLedgerBlocks()throws Exception{
        File p=path();WitnessLedger l=new WitnessLedger(p);blocked(l);l.initialize(d("a"));
        Files.write(p.toPath(),new byte[]{1,2,3});blocked(new WitnessLedger(p));
    }
}
