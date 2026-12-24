package lab.recovery.engines;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import java.io.File;

/** Experiment: consistent logical snapshot via SQLite's own transaction machinery.
 * Only use on a healthy source; never as a raw corruption salvage tool.
 * The caller coordinates app-level semantic snapshots and publication separately.
 */
public final class WalSnapshot {
    private WalSnapshot(){}
    public static void capture(File source,File dest){
        if(!source.isFile()||dest.exists())throw new IllegalArgumentException("source absent or destination exists");
        SQLiteDatabase db=SQLiteDatabase.openDatabase(source.getPath(),null,SQLiteDatabase.OPEN_READWRITE,ignored->{});
        try{
            db.execSQL("VACUUM INTO ?",new Object[]{dest.getAbsolutePath()});
        }finally{db.close();}
        SQLiteDatabase copy=SQLiteDatabase.openDatabase(dest.getPath(),null,SQLiteDatabase.OPEN_READONLY,ignored->{});
        try{
            try(Cursor c=copy.rawQuery("PRAGMA integrity_check",null)){
                if(!c.moveToFirst()||!"ok".equals(c.getString(0))||c.moveToNext())throw new IllegalStateException("integrity");
            }
            try(Cursor c=copy.rawQuery("PRAGMA foreign_key_check",null)){
                if(c.moveToFirst())throw new IllegalStateException("foreign keys");
            }
        }finally{copy.close();}
    }
}
