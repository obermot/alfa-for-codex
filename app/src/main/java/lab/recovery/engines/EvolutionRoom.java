package lab.recovery.engines;

import androidx.annotation.NonNull;
import androidx.room.Database;
import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.ColumnInfo;
import androidx.room.PrimaryKey;
import androidx.room.RoomDatabase;
import androidx.room.migration.Migration;
import androidx.sqlite.db.SupportSQLiteDatabase;

/** Independently invented synthetic schema, NOT a copy of any application. */
@Database(entities={EvolutionRoom.Item.class,EvolutionRoom.Tag.class,EvolutionRoom.History.class},
    version=5,exportSchema=false)
public abstract class EvolutionRoom extends RoomDatabase {
    @Entity(tableName="lab_items",indices={@Index("state")})
    public static class Item {
        @PrimaryKey(autoGenerate=true) public long id;
        @NonNull public String payload="";
        @NonNull @ColumnInfo(defaultValue="'PENDING'") public String state="PENDING";
    }
    @Entity(tableName="lab_tags")
    public static class Tag {
        @PrimaryKey(autoGenerate=true) public long id;
        public long itemId;
        @NonNull public String tag="";
    }
    @Entity(tableName="lab_history")
    public static class History {
        @PrimaryKey(autoGenerate=true) public long id;
        public long itemId;
        @NonNull public String action="";
    }
    public static final Migration[] MIGRATIONS={
        new Migration(1,2){@Override public void migrate(@NonNull SupportSQLiteDatabase db){
            db.execSQL("ALTER TABLE lab_items ADD COLUMN state TEXT NOT NULL DEFAULT 'PENDING'");
        }},
        new Migration(2,3){@Override public void migrate(@NonNull SupportSQLiteDatabase db){
            db.execSQL("CREATE TABLE IF NOT EXISTS lab_tags (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,itemId INTEGER NOT NULL,tag TEXT NOT NULL)");
        }},
        new Migration(3,4){@Override public void migrate(@NonNull SupportSQLiteDatabase db){
            db.execSQL("CREATE TABLE IF NOT EXISTS lab_history (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,itemId INTEGER NOT NULL,action TEXT NOT NULL)");
        }},
        new Migration(4,5){@Override public void migrate(@NonNull SupportSQLiteDatabase db){
            db.execSQL("CREATE INDEX IF NOT EXISTS index_lab_items_state ON lab_items(state)");
        }}
    };
}
