package lab.recovery.engines;

import androidx.annotation.NonNull;
import androidx.sqlite.db.SupportSQLiteDatabase;
import androidx.sqlite.db.SupportSQLiteOpenHelper;
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory;

/** Lab adapter. No default destructive callback, even on initial open.
 * Keep the damaged image in place, stop callers, and let a separate owner recover a copy. */
public final class PreservingFactory implements SupportSQLiteOpenHelper.Factory {
    @NonNull @Override public SupportSQLiteOpenHelper create(@NonNull SupportSQLiteOpenHelper.Configuration input) {
        SupportSQLiteOpenHelper.Callback original=input.callback;
        SupportSQLiteOpenHelper.Callback guarded=new SupportSQLiteOpenHelper.Callback(original.version) {
            @Override public void onConfigure(@NonNull SupportSQLiteDatabase db){original.onConfigure(db);}
            @Override public void onCreate(@NonNull SupportSQLiteDatabase db){original.onCreate(db);}
            @Override public void onUpgrade(@NonNull SupportSQLiteDatabase db,int from,int to){original.onUpgrade(db,from,to);}
            @Override public void onDowngrade(@NonNull SupportSQLiteDatabase db,int from,int to){original.onDowngrade(db,from,to);}
            @Override public void onOpen(@NonNull SupportSQLiteDatabase db){original.onOpen(db);}
            @Override public void onCorruption(@NonNull SupportSQLiteDatabase db){
                // Throw a non-SQLite exception to abort automatic open retry.
                // Do not read, delete, checkpoint, close or rename the damaged file here.
                throw new CorruptionBlocked();
            }
        };
        return new FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(input.context).name(input.name)
                .callback(guarded).noBackupDirectory(input.useNoBackupDirectory)
                .allowDataLossOnRecovery(false).build());
    }
    public static final class CorruptionBlocked extends IllegalStateException {
        public CorruptionBlocked(){super("Database corruption: preservation-first recovery required");}
    }
}
